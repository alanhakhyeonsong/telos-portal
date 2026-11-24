package io.telos.portal.provisioner.application.service.step

import io.telos.portal.provisioner.ProvisionerEnabled
import io.telos.portal.provisioner.application.port.outbound.cluster.ClusterOutPort
import io.telos.portal.provisioner.application.port.outbound.cluster.ResourceRef
import io.telos.portal.provisioner.application.port.outbound.scm.ScmRepository
import io.telos.portal.provisioner.application.service.support.Manifests
import io.telos.portal.provisioner.application.service.support.ProvisionerSettings
import io.telos.portal.provisioner.domain.exception.ProvisionerErrorCode
import io.telos.portal.provisioner.domain.exception.ReconcileStepException
import io.telos.portal.provisioner.domain.model.AppSpec
import io.telos.portal.provisioner.domain.model.ReconcileOutcome
import io.telos.portal.provisioner.domain.model.ReconcileStep
import io.telos.portal.provisioner.domain.model.StepResult
import org.springframework.stereotype.Component

/**
 * 앱 빌드 Job (5-4 P7 결정: 프로비저너가 앱마다 JCasC 조각 ConfigMap). Jenkins config-reload sidecar 가 읽어 JCasC 를 다시 불러온다.
 * - multibranch Job <t>/<a>. 소스 저장소 읽기 키는 Job DSL 이 Controller 신원(OpenBao 역할 jenkins-scm)으로 KV 에서 읽어
 *   그 Job 범위 자격 증명으로 둔다. 다른 폴더·Job 은 볼 수 없다. 키는 조각·로그에 남지 않는다
 * - 테넌트 폴더와 cloud 는 build-namespace 차트의 조각이 만든다(D4). 폴더가 없으면 이 단계는 실패한다
 * - Job DSL 은 SYSTEM 권한으로 돈다. 테넌트가 쓴 값(source.repo)은 형식을 검사한 뒤 owner/name 만 넣는다
 */
@Component
@ProvisionerEnabled
class CiPipelineStep(
    private val cluster: ClusterOutPort,
    private val settings: ProvisionerSettings,
) {
    fun run(
        app: AppSpec,
        dryRun: Boolean,
    ): StepResult {
        val url =
            app.sourceRepo
                ?: return StepResult(ReconcileStep.CI_PIPELINE, ReconcileOutcome.SKIPPED, "app.yaml 에 source.repo 가 없다 (D2)")
        val repo = safeRepository(url)
        val jenkinsfile = safeJenkinsfile(app.jenkinsfile)
        val t = app.tenant.value
        val a = app.name.value
        val tenantFragment = ResourceRef("v1", "ConfigMap", tenantConfigMapName(t), settings.ciNamespace)
        if (cluster.get(settings.managementCluster, tenantFragment) == null) {
            throw ReconcileStepException(
                ProvisionerErrorCode.CI_ENGINE_NOT_READY,
                "${settings.ciNamespace}/${tenantConfigMapName(t)} 이 없다 (build-namespace 차트가 테넌트 폴더·cloud 를 만든 뒤 다시 실행)",
            )
        }
        val changes = StepChanges(ReconcileStep.CI_PIPELINE)
        val manifest = configMap(t, a, repo, jenkinsfile)
        changes.record(
            "ConfigMap ${settings.ciNamespace}/${appConfigMapName(t, a)}",
            cluster.apply(settings.managementCluster, manifest, dryRun),
        )
        return changes.result()
    }

    fun configMap(
        t: String,
        a: String,
        repo: ScmRepository,
        jenkinsfile: String = AppSpec.DEFAULT_JENKINSFILE,
    ): Map<String, Any?> =
        mapOf(
            "apiVersion" to "v1",
            "kind" to "ConfigMap",
            "metadata" to
                Manifests.meta(
                    appConfigMapName(t, a),
                    settings.ciNamespace,
                    mapOf(
                        settings.ciConfigLabel to "true",
                        Manifests.TENANT to t,
                        "telos.io/app" to a,
                        Manifests.MANAGED_BY to Manifests.MANAGER,
                    ),
                ),
            "data" to mapOf(dataKey(t, a) to fragment(t, a, repo, jenkinsfile)),
        )

    /**
     * JCasC 조각. JCasC 는 ${...} 를 변수로 바꾸므로 스크립트에 $ 를 쓰지 않는다.
     * 키를 못 읽으면 이 Job 을 다시 만들지 않는다(이미 있는 Job 과 자격 증명은 남는다). 메시지에 값은 넣지 않는다
     */
    fun fragment(
        t: String,
        a: String,
        repo: ScmRepository,
        jenkinsfile: String = AppSpec.DEFAULT_JENKINSFILE,
    ): String {
        val remote = "git@github.com:${repo.owner}/${repo.name}.git"
        val script =
            """
            import groovy.json.JsonOutput
            import groovy.json.JsonSlurper
            // telos-provisioner: $t/$a (design.md §3.14.1). 사람이 고치지 않는다
            if (jenkins.model.Jenkins.get().getItemByFullName('$t') == null) {
              println('telos: 폴더 $t 가 없어 $t/$a 를 만들지 않는다')
              return
            }
            def telosReadKey = { String kvPath ->
              String addr = System.getenv('TELOS_OPENBAO_ADDR')
              String jwt = new File('$OPENBAO_TOKEN_FILE').text.trim()
              def login = new URL(addr + '/v1/auth/jwt-telos-${settings.managementCluster}/login').openConnection()
              login.setRequestMethod('POST')
              login.setDoOutput(true)
              login.setRequestProperty('Content-Type', 'application/json')
              login.getOutputStream().withWriter { it.write(JsonOutput.toJson([role: '$OPENBAO_ROLE', jwt: jwt])) }
              if (login.getResponseCode() != 200) { throw new IllegalStateException('OpenBao 로그인 HTTP ' + login.getResponseCode()) }
              String token = new JsonSlurper().parse(login.getInputStream()).auth.client_token
              try {
                def read = new URL(addr + '/v1/kv/data/' + kvPath).openConnection()
                read.setRequestProperty('X-Vault-Token', token)
                if (read.getResponseCode() != 200) { throw new IllegalStateException('KV 읽기 HTTP ' + read.getResponseCode()) }
                String key = new JsonSlurper().parse(read.getInputStream()).data.data['ssh-privatekey']
                return key.endsWith('\n') ? key : key + '\n'
              } finally {
                def revoke = new URL(addr + '/v1/auth/token/revoke-self').openConnection()
                revoke.setRequestMethod('POST')
                revoke.setRequestProperty('X-Vault-Token', token)
                revoke.getResponseCode()
              }
            }
            String key = null
            try {
              key = telosReadKey('tenants/$t/source-control/$a')
            } catch (Exception e) {
              println('telos: $t/$a 소스 저장소 키를 읽지 못해 Job 을 다시 만들지 않는다 (' + e.getClass().getSimpleName() + ')')
              return
            }
            // 브랜치 발견 시 자동 빌드는 하지 않는다(실행은 포털·수동). multibranch 라야 게시 판정이 SCM head 를 읽는다 (ADR 0016)
            multibranchPipelineJob('$t/$a') {
              properties {
                folderCredentialsProperty {
                  domainCredentials {
                    domainCredentials {
                      domain { name(''); description('') }
                      credentials {
                        basicSSHUserPrivateKey {
                          scope('GLOBAL')
                          id('scm-$t-$a')
                          username('git')
                          description('$t/$a read-only deploy key (telos-provisioner)')
                          usernameSecret(false)
                          passphrase('')
                          privateKeySource { directEntryPrivateKeySource { privateKey(hudson.util.Secret.fromString(key)) } }
                        }
                      }
                    }
                  }
                }
              }
              branchSources {
                branchSource {
                  source {
                    git {
                      id('$t-$a')
                      remote('$remote')
                      credentialsId('scm-$t-$a')
                      traits { gitBranchDiscovery() }
                    }
                  }
                  strategy { allBranchesSame { props { suppressAutomaticTriggering() } } }
                }
              }
              factory { workflowBranchProjectFactory { scriptPath('$jenkinsfile') } }
              orphanedItemStrategy { discardOldItems { numToKeep(5) } }
            }
            """.trimIndent()
        check('$' !in script) { "JCasC 조각에 달러 기호를 쓰지 않는다 (JCasC 변수 치환)" }
        return "jobs:\n  - script: |\n" + script.lines().joinToString("\n") { if (it.isEmpty()) "" else "      $it" } + "\n"
    }

    companion object {
        const val OPENBAO_ROLE = "jenkins-scm"
        const val OPENBAO_TOKEN_FILE = "/var/run/secrets/telos/openbao/token"
        private val SAFE = Regex("^[A-Za-z0-9][A-Za-z0-9_.-]{0,99}$")

        /** 테넌트 폴더·cloud 조각 (build-namespace 차트) */
        fun tenantConfigMapName(t: String) = "jenkins-casc-$t"

        fun appConfigMapName(
            t: String,
            a: String,
        ) = "jenkins-casc-$t-app-$a"

        /** 파일 이름 순서로 불러오므로 테넌트 조각(…-00-tenant) 뒤에 온다 */
        fun dataKey(
            t: String,
            a: String,
        ) = "telos-$t-10-app-$a.yaml"

        /** 저장소 안 상대 경로, 세그먼트는 영숫자와 _.- 만, .. 금지 (스크립트에 들어가는 값) */
        private val JENKINSFILE = Regex("^[A-Za-z0-9_-][A-Za-z0-9_.-]*(/[A-Za-z0-9_-][A-Za-z0-9_.-]*)*$")
        private const val JENKINSFILE_MAX = 200

        fun safeJenkinsfile(path: String): String {
            if (path.length > JENKINSFILE_MAX || !JENKINSFILE.matches(path) || path.split('/').any { it == ".." }) {
                throw ReconcileStepException(ProvisionerErrorCode.SOURCE_REPOSITORY_INVALID, "source.jenkinsfile 형식이 아니다")
            }
            return path
        }

        /** GitHub 저장소만, owner·name 은 영숫자와 _.- 만 (스크립트에 들어가는 값) */
        fun safeRepository(url: String): ScmRepository {
            val repo =
                runCatching { ScmRepository.fromUrl(url) }.getOrNull()
                    ?: throw ReconcileStepException(ProvisionerErrorCode.SOURCE_REPOSITORY_INVALID, "source.repo 형식이 아니다")
            val host =
                url
                    .removePrefix("git@")
                    .removePrefix("https://")
                    .substringBefore(':')
                    .substringBefore('/')
            if (host != "github.com" || !SAFE.matches(repo.owner) || !SAFE.matches(repo.name)) {
                throw ReconcileStepException(
                    ProvisionerErrorCode.SOURCE_REPOSITORY_INVALID,
                    "source.repo 는 git@github.com:<owner>/<repo>.git 이고 owner·repo 는 영숫자와 _.- 만 쓴다",
                )
            }
            return repo
        }
    }
}

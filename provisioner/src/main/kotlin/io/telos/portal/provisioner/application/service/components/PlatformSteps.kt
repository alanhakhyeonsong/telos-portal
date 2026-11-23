package io.telos.portal.provisioner.application.service.components

import io.telos.portal.provisioner.application.port.outbound.ClusterOutPort
import io.telos.portal.provisioner.application.port.outbound.ResourceRef
import io.telos.portal.provisioner.application.port.outbound.ScmRepository
import io.telos.portal.provisioner.application.port.outbound.SecretsOutPort
import io.telos.portal.provisioner.domain.exception.ProvisionerErrorCode
import io.telos.portal.provisioner.domain.exception.ReconcileStepException
import io.telos.portal.provisioner.domain.model.AppSpec
import io.telos.portal.provisioner.domain.model.ReconcileOutcome
import io.telos.portal.provisioner.domain.model.ReconcileStep
import io.telos.portal.provisioner.domain.model.StepResult
import io.telos.portal.provisioner.domain.model.TenantSpec

/**
 * 대상 클러스터의 테넌트 오브젝트 (5-4 P7 결정 A안, design.md §3.14.1). 값은 Ansible target_platform_addons 와 같다.
 * - ClusterSecretStore openbao-<t>: 그 테넌트 앱 네임스페이스만, ESO 역할 eso-<t>
 * - Kyverno 레지스트리 자격 증명 telos-kyverno/registry-pull-<t>
 * - 서명 검증 ImageValidatingPolicy telos-verify-<t>, SBOM attestation ClusterPolicy telos-sbom-<t> (공개키는 Transit cosign-<t>)
 * - Gateway 리스너 tenant-<t> 와 인증서 (GitOps 저장소가 있는 테넌트만)
 * 정책 본문은 고정 템플릿이다. 대상 클러스터 승인 정책이 이름·모양을 다시 제한한다.
 */
class TargetClusterStep(
    private val cluster: ClusterOutPort,
    private val secrets: SecretsOutPort,
    private val settings: ProvisionerSettings,
) {
    fun run(
        tenant: TenantSpec,
        dryRun: Boolean,
    ): StepResult {
        val changes = StepChanges(ReconcileStep.TARGET_CLUSTER)
        val t = tenant.id.value
        val publicKey = secrets.signingPublicKey("cosign-$t")
        settings.targetClusters.forEach { target ->
            fun apply(
                manifest: Map<String, Any?>,
                owner: String? = null,
            ) {
                @Suppress("UNCHECKED_CAST")
                val meta = manifest["metadata"] as Map<String, Any?>
                val where = (meta["namespace"] as String?)?.let { "$it/" } ?: ""
                changes.record("$target ${manifest["kind"]} $where${meta["name"]}", cluster.apply(target, manifest, dryRun, owner))
            }
            apply(secretStore(t, target))
            apply(kyvernoPullSecret(t))
            if (publicKey != null) {
                apply(signaturePolicy(t, publicKey))
                apply(sbomPolicy(t, publicKey))
            } else {
                // 서명 키는 앞 단계(SECRETS)가 만든다. 드라이런에서는 아직 없다
                changes.created("$target 검증 정책 telos-verify-$t·telos-sbom-$t (서명 키 생성 뒤)")
            }
            if (tenant.gitopsRepo != null) {
                apply(certificate(t))
                // 리스너는 테넌트마다 필드 관리자를 나눈다 (telos-provisioner-tenant-<t>). 같은 관리자면 다른 테넌트 리스너를 지운다
                apply(gatewayListener(t), owner = "tenant-$t")
            }
        }
        return changes.result()
    }

    private fun tenantLabels(t: String) = mapOf(Manifests.TENANT to t, Manifests.MANAGED_BY to Manifests.MANAGER)

    private fun appNamespaces(t: String) = mapOf("matchLabels" to mapOf(Manifests.TENANT to t, "telos.io/purpose" to "app"))

    private fun esoServiceAccountToken() =
        mapOf(
            "serviceAccountRef" to mapOf("name" to "external-secrets", "namespace" to "telos-external-secrets"),
            "audiences" to listOf(settings.esoAudience),
            "expirationSeconds" to settings.esoTokenTtlSeconds,
        )

    fun secretStore(
        t: String,
        target: String,
    ): Map<String, Any?> =
        mapOf(
            "apiVersion" to "external-secrets.io/v1",
            "kind" to "ClusterSecretStore",
            "metadata" to Manifests.meta("openbao-$t", null, tenantLabels(t)),
            "spec" to
                mapOf(
                    "conditions" to listOf(mapOf("namespaceSelector" to appNamespaces(t))),
                    "provider" to
                        mapOf(
                            "vault" to
                                mapOf(
                                    "server" to settings.openbaoServer,
                                    "path" to "kv",
                                    "version" to "v2",
                                    "caProvider" to
                                        mapOf(
                                            "type" to "ConfigMap",
                                            "name" to "telos-ca-bundle",
                                            "namespace" to "telos-external-secrets",
                                            "key" to "ca.crt",
                                        ),
                                    "auth" to
                                        mapOf(
                                            "jwt" to
                                                mapOf(
                                                    "path" to "jwt-telos-$target",
                                                    "role" to "eso-$t",
                                                    "kubernetesServiceAccountToken" to esoServiceAccountToken(),
                                                ),
                                        ),
                                ),
                        ),
                ),
        )

    fun kyvernoPullSecret(t: String): Map<String, Any?> =
        mapOf(
            "apiVersion" to "external-secrets.io/v1",
            "kind" to "ExternalSecret",
            "metadata" to Manifests.meta("registry-pull-$t", KYVERNO_NAMESPACE, tenantLabels(t)),
            "spec" to
                mapOf(
                    "refreshInterval" to settings.esRefreshInterval,
                    "secretStoreRef" to mapOf("kind" to "ClusterSecretStore", "name" to "openbao-kyverno"),
                    "target" to
                        mapOf(
                            "name" to "registry-pull-$t",
                            "creationPolicy" to "Owner",
                            "template" to mapOf("type" to "kubernetes.io/dockerconfigjson"),
                        ),
                    "dataFrom" to listOf(mapOf("extract" to mapOf("key" to "tenants/$t/container-registry/pull"))),
                ),
        )

    fun signaturePolicy(
        t: String,
        publicKey: String,
    ): Map<String, Any?> =
        mapOf(
            "apiVersion" to "policies.kyverno.io/v1",
            "kind" to "ImageValidatingPolicy",
            "metadata" to Manifests.meta("telos-verify-$t", null, tenantLabels(t)),
            "spec" to
                mapOf(
                    "validationActions" to listOf(settings.imageVerifyAction),
                    "failurePolicy" to "Fail",
                    "webhookConfiguration" to mapOf("timeoutSeconds" to 15),
                    "matchConstraints" to
                        mapOf(
                            "namespaceSelector" to appNamespaces(t),
                            "resourceRules" to listOf(podRule()),
                        ),
                    "matchImageReferences" to listOf(mapOf("glob" to "${settings.registryHost}/$t/*")),
                    "credentials" to mapOf("secrets" to listOf("registry-pull-$t")),
                    "attestors" to
                        listOf(
                            mapOf(
                                "name" to "cosign",
                                "cosign" to
                                    mapOf(
                                        "key" to mapOf("data" to publicKey),
                                        // 키 기반 서명이고 투명성 로그(Rekor)를 쓰지 않는다 (design.md §3.8)
                                        "ctlog" to mapOf("insecureIgnoreTlog" to true),
                                    ),
                            ),
                        ),
                    "validationConfigurations" to mapOf("mutateDigest" to false, "verifyDigest" to true, "required" to true),
                    "validations" to
                        listOf(
                            mapOf(
                                "expression" to
                                    "images.containers.map(image, verifyImageSignatures(image, [attestors.cosign])).all(e, e > 0)",
                                "message" to "테넌트 서명 키로 서명된 이미지가 아니다 (OpenBao Transit cosign-$t)",
                            ),
                        ),
                ),
        )

    /** SBOM attestation (design.md §3.8). Kyverno 1.19~1.20 의 ImageValidatingPolicy 결함(kyverno#17109) 때문에 레거시 ClusterPolicy 로 둔다 */
    fun sbomPolicy(
        t: String,
        publicKey: String,
    ): Map<String, Any?> =
        mapOf(
            "apiVersion" to "kyverno.io/v1",
            "kind" to "ClusterPolicy",
            "metadata" to Manifests.meta("telos-sbom-$t", null, tenantLabels(t)),
            "spec" to
                mapOf(
                    "validationFailureAction" to if (settings.sbomVerifyAction == "Deny") "Enforce" else "Audit",
                    "failurePolicy" to "Fail",
                    "webhookTimeoutSeconds" to 20,
                    "background" to false,
                    "rules" to
                        listOf(
                            mapOf(
                                "name" to "sbom",
                                "match" to
                                    mapOf(
                                        "any" to
                                            listOf(
                                                mapOf(
                                                    "resources" to
                                                        mapOf(
                                                            "kinds" to listOf("Pod"),
                                                            "operations" to listOf("CREATE", "UPDATE"),
                                                            "namespaceSelector" to appNamespaces(t),
                                                        ),
                                                ),
                                            ),
                                    ),
                                "verifyImages" to
                                    listOf(
                                        mapOf(
                                            "imageReferences" to listOf("${settings.registryHost}/$t/*"),
                                            "imageRegistryCredentials" to mapOf("secrets" to listOf("registry-pull-$t")),
                                            "mutateDigest" to false,
                                            "verifyDigest" to true,
                                            // 서명 검증 주석 요구가 아니다. 서명은 telos-verify-<t> 가 맡는다
                                            "required" to false,
                                            "attestations" to
                                                listOf(
                                                    mapOf(
                                                        "type" to "https://cyclonedx.org/bom",
                                                        "attestors" to
                                                            listOf(
                                                                mapOf(
                                                                    "entries" to
                                                                        listOf(
                                                                            mapOf(
                                                                                "keys" to
                                                                                    mapOf(
                                                                                        "publicKeys" to publicKey,
                                                                                        "rekor" to mapOf("ignoreTlog" to true),
                                                                                        "ctlog" to mapOf("ignoreSCT" to true),
                                                                                    ),
                                                                            ),
                                                                        ),
                                                                ),
                                                            ),
                                                        "conditions" to
                                                            listOf(
                                                                mapOf(
                                                                    "all" to
                                                                        listOf(
                                                                            mapOf(
                                                                                "key" to "{{ bomFormat }}",
                                                                                "operator" to "Equals",
                                                                                "value" to "CycloneDX",
                                                                            ),
                                                                        ),
                                                                ),
                                                            ),
                                                    ),
                                                ),
                                        ),
                                    ),
                            ),
                        ),
                ),
        )

    fun certificate(t: String): Map<String, Any?> =
        mapOf(
            "apiVersion" to "cert-manager.io/v1",
            "kind" to "Certificate",
            "metadata" to Manifests.meta(tlsSecret(t), settings.gatewayNamespace, tenantLabels(t)),
            "spec" to
                mapOf(
                    "secretName" to tlsSecret(t),
                    "issuerRef" to mapOf("kind" to "ClusterIssuer", "name" to "telos-ca"),
                    "dnsNames" to listOf(tenantHost(t)),
                ),
        )

    /**
     * 공유 Gateway 에 테넌트 리스너 하나만 server-side apply 한다(listeners 는 name 키 목록이라 리스너마다 소유자가 따로다).
     * metadata 라벨은 붙이지 않는다(여러 테넌트가 함께 쓰는 오브젝트)
     */
    fun gatewayListener(t: String): Map<String, Any?> =
        mapOf(
            "apiVersion" to "gateway.networking.k8s.io/v1",
            "kind" to "Gateway",
            "metadata" to Manifests.meta(settings.gatewayName, settings.gatewayNamespace),
            "spec" to
                mapOf(
                    "gatewayClassName" to settings.gatewayClassName,
                    "listeners" to
                        listOf(
                            mapOf(
                                "name" to "tenant-$t",
                                "protocol" to "HTTPS",
                                "port" to settings.gatewayPort,
                                "hostname" to tenantHost(t),
                                "tls" to mapOf("mode" to "Terminate", "certificateRefs" to listOf(mapOf("name" to tlsSecret(t)))),
                                "allowedRoutes" to
                                    mapOf(
                                        "kinds" to listOf(mapOf("kind" to "HTTPRoute")),
                                        "namespaces" to mapOf("from" to "Selector", "selector" to appNamespaces(t)),
                                    ),
                            ),
                        ),
                ),
        )

    private fun podRule() =
        mapOf(
            "apiGroups" to listOf(""),
            "apiVersions" to listOf("v1"),
            "operations" to listOf("CREATE", "UPDATE"),
            "resources" to listOf("pods"),
        )

    private fun tenantHost(t: String) = "*.$t.${settings.appsDomain}"

    private fun tlsSecret(t: String) = "${settings.gatewayName}-$t-tls"

    companion object {
        const val KYVERNO_NAMESPACE = "telos-kyverno"
    }
}

/**
 * 앱 빌드 Job (5-4 P7 결정: 프로비저너가 앱마다 JCasC 조각 ConfigMap). Jenkins config-reload sidecar 가 읽어 JCasC 를 다시 불러온다.
 * - multibranch Job <t>/<a>. 소스 저장소 읽기 키는 Job DSL 이 Controller 신원(OpenBao 역할 jenkins-scm)으로 KV 에서 읽어
 *   그 Job 범위 자격 증명으로 둔다. 다른 폴더·Job 은 볼 수 없다. 키는 조각·로그에 남지 않는다
 * - 테넌트 폴더와 cloud 는 build-namespace 차트의 조각이 만든다(D4). 폴더가 없으면 이 단계는 실패한다
 * - Job DSL 은 SYSTEM 권한으로 돈다. 테넌트가 쓴 값(source.repo)은 형식을 검사한 뒤 owner/name 만 넣는다
 */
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
        val manifest = configMap(t, a, repo)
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
            "data" to mapOf(dataKey(t, a) to fragment(t, a, repo)),
        )

    /**
     * JCasC 조각. JCasC 는 ${...} 를 변수로 바꾸므로 스크립트에 $ 를 쓰지 않는다.
     * 키를 못 읽으면 이 Job 을 다시 만들지 않는다(이미 있는 Job 과 자격 증명은 남는다). 메시지에 값은 넣지 않는다
     */
    fun fragment(
        t: String,
        a: String,
        repo: ScmRepository,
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
              factory { workflowBranchProjectFactory { scriptPath('Jenkinsfile') } }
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

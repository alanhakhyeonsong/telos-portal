package io.telos.portal.provisioner.application.service.components

import io.telos.portal.provisioner.application.port.outbound.ClusterOutPort
import io.telos.portal.provisioner.application.port.outbound.NewDeployKey
import io.telos.portal.provisioner.application.port.outbound.ScmRepository
import io.telos.portal.provisioner.application.port.outbound.ScmVendorOutPort
import io.telos.portal.provisioner.application.port.outbound.SecretsOutPort
import io.telos.portal.provisioner.application.port.outbound.SshKeyOutPort
import io.telos.portal.provisioner.domain.exception.ProvisionerErrorCode
import io.telos.portal.provisioner.domain.exception.ReconcileStepException
import io.telos.portal.provisioner.domain.model.AppSpec
import io.telos.portal.provisioner.domain.model.ReconcileOutcome
import io.telos.portal.provisioner.domain.model.ReconcileStep
import io.telos.portal.provisioner.domain.model.StepResult
import io.telos.portal.provisioner.domain.model.TenantSpec
import io.telos.portal.provisioner.domain.model.appNamespace

/**
 * 저장소 연결 공통 (ADR 0022): App 설치 확인, main 보호 확인, deploy key 등록과 개인키 KV.
 * 넘겨받기: KV 에 개인키가 있으면 그 공개키가 등록됐는지만 본다(같은 저장소에 키가 둘 생기지 않게).
 */
class RepositoryConnector(
    private val scm: ScmVendorOutPort,
    private val secrets: SecretsOutPort,
    private val keys: SshKeyOutPort,
    private val settings: ProvisionerSettings,
) {
    /** 설치·보호 확인. 보호가 없고 예외 프로필이면 설명을 돌려준다 */
    fun check(url: String): Pair<ScmRepository, String?> {
        val repo = ScmRepository.fromUrl(url)
        scm.findInstallation(repo)
            ?: throw ReconcileStepException(ProvisionerErrorCode.SCM_APP_NOT_INSTALLED, "${repo.owner}/${repo.name} 에 프로비저너 App 이 없다")
        if (scm.isBranchProtected(repo, settings.gitopsBranch)) return repo to null
        if (settings.branchProtectionRequired) {
            throw ReconcileStepException(
                ProvisionerErrorCode.BRANCH_NOT_PROTECTED,
                "${repo.owner}/${repo.name} ${settings.gitopsBranch} 보호 없음",
            )
        }
        return repo to "${repo.name} ${settings.gitopsBranch} 보호 없음 (프로필 예외, design.md §3.13.10 E2)"
    }

    /**
     * deploy key 하나. keyField 는 KV 안 개인키 키 이름, trailingNewline 은 기존 소비자 계약(Ansible 임시 역할과 같은 바이트).
     * extra 는 개인키와 함께 KV 에 두는 값(Argo CD 저장소 type·url).
     */
    fun ensureDeployKey(
        repo: ScmRepository,
        kvPath: String,
        keyField: String,
        trailingNewline: Boolean,
        title: String,
        comment: String,
        readOnly: Boolean,
        extra: Map<String, String>,
        dryRun: Boolean,
        changes: StepChanges,
    ) {
        val kv = secrets.read(kvPath)
        val stored = kv?.get(keyField)
        if (stored == null) {
            if (!dryRun) {
                val pair = keys.generate(comment)
                val private = if (trailingNewline) pair.privateKey else pair.privateKey.trimEnd('\n')
                secrets.write(kvPath, extra + (keyField to private))
                scm.addDeployKey(repo, NewDeployKey(title, pair.publicKey, readOnly))
            }
            changes.created("deploy key $title, KV $kvPath")
            return
        }
        val public = keys.publicKeyOf(stored)
        if (scm.listDeployKeys(repo).none { it.publicKey.startsWith(public) }) {
            if (!dryRun) scm.addDeployKey(repo, NewDeployKey(title, public, readOnly))
            changes.created("deploy key $title 등록")
        }
        if (extra.any { (k, v) -> kv[k] != v }) {
            if (!dryRun) secrets.write(kvPath, kv + extra)
            changes.updated("KV $kvPath")
        }
    }
}

/** 테넌트 GitOps 저장소 연결: Argo CD 읽기 key, CI 게시 key, Argo CD 저장소 ExternalSecret */
class GitOpsRepositoryStep(
    private val connector: RepositoryConnector,
    private val cluster: ClusterOutPort,
    private val settings: ProvisionerSettings,
) {
    fun run(
        tenant: TenantSpec,
        dryRun: Boolean,
    ): StepResult {
        val changes = StepChanges(ReconcileStep.GITOPS_REPOSITORY)
        val url =
            tenant.gitopsRepo ?: return StepResult(
                ReconcileStep.GITOPS_REPOSITORY,
                ReconcileOutcome.SKIPPED,
                "tenants 파일에 gitopsRepo 가 없다",
            )
        val t = tenant.id.value
        val (repo, note) = connector.check(url)
        val readTitle = "telos-${settings.profile}-argocd (read-only)"
        connector.ensureDeployKey(
            repo,
            "tenants/$t/gitops-repository/argocd-read",
            "sshPrivateKey",
            trailingNewline = false,
            title = readTitle,
            comment = readTitle,
            readOnly = true,
            extra = mapOf("type" to "git", "url" to url),
            dryRun = dryRun,
            changes = changes,
        )
        val ciTitle = "telos-${settings.profile}-ci-publish (write)"
        connector.ensureDeployKey(
            repo,
            "tenants/$t/gitops-repository/ci",
            "ssh-privatekey",
            trailingNewline = true,
            title = ciTitle,
            comment = ciTitle,
            readOnly = false,
            extra = emptyMap(),
            dryRun = dryRun,
            changes = changes,
        )
        val es =
            Manifests.externalSecret(
                name = "repo-gitops-$t",
                namespace = "telos-argocd",
                store = "openbao-platform",
                kvPath = "tenants/$t/gitops-repository/argocd-read",
                secretType = "Opaque",
                targetLabels = mapOf("argocd.argoproj.io/secret-type" to "repository", Manifests.TENANT to t),
                refreshInterval = settings.esRefreshInterval,
            )
        changes.record("ExternalSecret telos-argocd/repo-gitops-$t", cluster.apply(settings.managementCluster, es, dryRun))
        return changes.result(note)
    }
}

/** 앱 소스 저장소 연결 (D2 source.repo): Jenkins 읽기 key 와 ExternalSecret scm-<tenant>-<app> */
class SourceRepositoryStep(
    private val connector: RepositoryConnector,
    private val cluster: ClusterOutPort,
    private val settings: ProvisionerSettings,
) {
    fun run(
        app: AppSpec,
        dryRun: Boolean,
    ): StepResult {
        val url =
            app.sourceRepo
                ?: return StepResult(ReconcileStep.SOURCE_REPOSITORY, ReconcileOutcome.SKIPPED, "app.yaml 에 source.repo 가 없다 (D2)")
        val changes = StepChanges(ReconcileStep.SOURCE_REPOSITORY)
        val (repo, note) = connector.check(url)
        val t = app.tenant.value
        val a = app.name.value
        connector.ensureDeployKey(
            repo,
            "tenants/$t/source-control/$a",
            "ssh-privatekey",
            trailingNewline = false,
            title = "telos-${settings.profile}-jenkins (read-only)",
            comment = "telos-${settings.profile}-jenkins-$t-$a (read-only)",
            readOnly = true,
            extra = emptyMap(),
            dryRun = dryRun,
            changes = changes,
        )
        val es =
            Manifests.externalSecret(
                name = "scm-$t-$a",
                namespace = "telos-jenkins",
                store = "openbao-platform",
                kvPath = "tenants/$t/source-control/$a",
                secretType = "Opaque",
                targetLabels = mapOf(Manifests.TENANT to t),
                refreshInterval = settings.esRefreshInterval,
            )
        changes.record("ExternalSecret telos-jenkins/scm-$t-$a", cluster.apply(settings.managementCluster, es, dryRun))
        return changes.result(note)
    }
}

/**
 * 대상 클러스터 앱 네임스페이스와 그 안의 기본 리소스 (design.md §3.15.2, 값은 임시 역할과 같다).
 * Argo CD 감시 네임스페이스 목록(KV clusters/<id>/argocd-namespaces)에 앱 네임스페이스를 더한다.
 * 목록은 여러 테넌트가 함께 쓰므로 더하기만 한다(5-4 는 지우지 않는다). 토큰이 있는 clusters/<id>/argocd 는 읽지 않는다.
 */
class AppNamespaceStep(
    private val cluster: ClusterOutPort,
    private val secrets: SecretsOutPort,
    private val settings: ProvisionerSettings,
) {
    fun run(
        app: AppSpec,
        dryRun: Boolean,
    ): StepResult {
        val changes = StepChanges(ReconcileStep.APP_NAMESPACE)
        val t = app.tenant.value
        val ns = appNamespace(app.tenant, app.name)
        app.clusters.forEach { target ->
            manifests(t, app.name.value, ns).forEach { m ->
                @Suppress("UNCHECKED_CAST")
                val what = "$target ${m["kind"]} ${(m["metadata"] as Map<String, Any?>)["name"]}"
                changes.record(what, cluster.apply(target, m, dryRun))
            }
            addWatchedNamespace(target, ns, dryRun, changes)
        }
        return changes.result()
    }

    private fun addWatchedNamespace(
        target: String,
        ns: String,
        dryRun: Boolean,
        changes: StepChanges,
    ) {
        val path = argoNamespacesPath(target)
        val current = secrets.read(path)?.get(ARGO_NAMESPACES_KEY)
        val listed =
            current
                ?.split(',')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                .orEmpty()
        if (ns in listed) return
        val next = (listed - ARGO_PLACEHOLDER_NAMESPACE + ns).distinct().sorted()
        if (!dryRun) secrets.write(path, mapOf(ARGO_NAMESPACES_KEY to next.joinToString(",")))
        val what = "$target Argo CD 감시 네임스페이스 $ns"
        if (current == null) changes.created(what) else changes.updated(what)
    }

    companion object {
        const val ARGO_NAMESPACES_KEY = "namespaces"

        /** 목록이 비면 Argo CD 가 클러스터 전체를 감시하므로 Ansible 이 넣어 두는 자리표시 (target_cluster_registration) */
        const val ARGO_PLACEHOLDER_NAMESPACE = "telos-argocd"

        fun argoNamespacesPath(cluster: String) = "clusters/$cluster/argocd-namespaces"
    }

    private fun manifests(
        t: String,
        a: String,
        ns: String,
    ): List<Map<String, Any?>> =
        listOf(
            mapOf(
                "apiVersion" to "v1",
                "kind" to "Namespace",
                "metadata" to
                    Manifests.meta(
                        ns,
                        null,
                        mapOf(
                            Manifests.TENANT to t,
                            "telos.io/purpose" to "app",
                            "telos.io/app" to a,
                            Manifests.MANAGED_BY to Manifests.MANAGER,
                            "pod-security.kubernetes.io/enforce" to "restricted",
                            "pod-security.kubernetes.io/warn" to "restricted",
                        ),
                    ),
            ),
            mapOf(
                "apiVersion" to "rbac.authorization.k8s.io/v1",
                "kind" to "RoleBinding",
                "metadata" to Manifests.meta("telos-argocd-deployer", ns),
                "roleRef" to
                    mapOf("apiGroup" to "rbac.authorization.k8s.io", "kind" to "ClusterRole", "name" to "telos-argocd-app-deployer"),
                "subjects" to listOf(mapOf("kind" to "ServiceAccount", "name" to "argocd-deployer", "namespace" to "telos-argocd")),
            ),
            mapOf(
                "apiVersion" to "v1",
                "kind" to "ResourceQuota",
                "metadata" to Manifests.meta("app-quota", ns),
                "spec" to mapOf("hard" to settings.appQuota),
            ),
            mapOf(
                "apiVersion" to "v1",
                "kind" to "LimitRange",
                "metadata" to Manifests.meta("app-defaults", ns),
                "spec" to
                    mapOf(
                        "limits" to
                            listOf(
                                mapOf(
                                    "type" to "Container",
                                    "default" to mapOf("memory" to "512Mi"),
                                    "defaultRequest" to mapOf("cpu" to "100m", "memory" to "256Mi"),
                                ),
                            ),
                    ),
            ),
            mapOf(
                "apiVersion" to "networking.k8s.io/v1",
                "kind" to "NetworkPolicy",
                "metadata" to Manifests.meta("default-deny-ingress", ns),
                "spec" to
                    mapOf(
                        "podSelector" to emptyMap<String, Any>(),
                        "policyTypes" to listOf("Ingress"),
                        "ingress" to
                            listOf(
                                mapOf("from" to listOf(mapOf("podSelector" to emptyMap<String, Any>()))),
                                mapOf(
                                    "from" to
                                        listOf(
                                            mapOf(
                                                "namespaceSelector" to
                                                    mapOf("matchLabels" to mapOf("kubernetes.io/metadata.name" to "telos-envoy-gateway")),
                                            ),
                                        ),
                                ),
                            ),
                    ),
            ),
            Manifests.externalSecret(
                name = "telos-registry-pull",
                namespace = ns,
                store = "openbao-$t",
                kvPath = "tenants/$t/container-registry/pull",
                secretType = "kubernetes.io/dockerconfigjson",
                targetLabels = mapOf(Manifests.TENANT to t),
                refreshInterval = settings.esRefreshInterval,
            ),
        )
}

package io.telos.portal.provisioner.application.service.step

import io.telos.portal.provisioner.ProvisionerEnabled
import io.telos.portal.provisioner.application.port.outbound.cluster.ClusterOutPort
import io.telos.portal.provisioner.application.port.outbound.secrets.SecretsOutPort
import io.telos.portal.provisioner.application.service.support.Manifests
import io.telos.portal.provisioner.application.service.support.ProvisionerSettings
import io.telos.portal.provisioner.domain.model.AppSpec
import io.telos.portal.provisioner.domain.model.ReconcileStep
import io.telos.portal.provisioner.domain.model.StepResult
import io.telos.portal.provisioner.domain.model.appNamespace
import org.springframework.stereotype.Component

/**
 * 대상 클러스터 앱 네임스페이스와 그 안의 기본 리소스 (design.md §3.15.2, 값은 임시 역할과 같다).
 * Argo CD 감시 네임스페이스 목록(KV clusters/<id>/argocd-namespaces)에 앱 네임스페이스를 더한다.
 * 목록은 여러 테넌트가 함께 쓰므로 더하기만 한다(5-4 는 지우지 않는다). 토큰이 있는 clusters/<id>/argocd 는 읽지 않는다.
 */
@Component
@ProvisionerEnabled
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
        // 이 프로필이 아는 클러스터만 (N6 계약 D1, 다른 프로필 id 는 무시). Management(플랫폼 테넌트 포털)의 앱 네임스페이스는
        // telos-gitops 가 만든다 (5-5 P7, 프로비저너 Management 권한을 넓히지 않는다)
        settings.appNamespaceTargetsOf(app).forEach { target ->
            // 새 네임스페이스는 서버 dry-run 이 그 안의 리소스를 거부한다(네임스페이스 없음). 드라이런이면 생성 예정으로만 보고한다
            val newNamespace = dryRun && !cluster.namespaceExists(target, ns)
            manifests(t, app.name.value, ns).forEach { m ->
                @Suppress("UNCHECKED_CAST")
                val what = "$target ${m["kind"]} ${(m["metadata"] as Map<String, Any?>)["name"]}"
                if (newNamespace && m["kind"] != "Namespace") {
                    changes.created(what)
                } else {
                    changes.record(what, cluster.apply(target, m, dryRun))
                }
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
                "apiVersion" to "rbac.authorization.k8s.io/v1",
                "kind" to "RoleBinding",
                "metadata" to Manifests.meta(settings.portalRuntimeRole, ns),
                "roleRef" to
                    mapOf("apiGroup" to "rbac.authorization.k8s.io", "kind" to "ClusterRole", "name" to settings.portalRuntimeRole),
                "subjects" to
                    listOf(
                        mapOf(
                            "kind" to "ServiceAccount",
                            "name" to settings.portalRuntimeServiceAccount,
                            "namespace" to settings.portalNamespace,
                        ),
                    ),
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

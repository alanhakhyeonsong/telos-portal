package io.telos.portal.common.kubernetes

import io.fabric8.kubernetes.api.model.GenericKubernetesResource
import io.fabric8.kubernetes.client.Config
import io.fabric8.kubernetes.client.KubernetesClient
import io.fabric8.kubernetes.client.KubernetesClientBuilder
import java.io.File

/**
 * 클러스터 하나의 클라이언트 (프로비저너 SA 토큰 kubeconfig, ADR 0022). 컨텍스트를 명시해서만 만든다.
 * 쓰기는 server-side apply, 필드 관리자 telos-provisioner. 임시 역할이 만든 필드를 넘겨받으려고 force 를 쓴다.
 */
class ClusterClient(
    private val client: KubernetesClient,
) : AutoCloseable {
    private val serialization = client.kubernetesSerialization

    fun namespaceExists(name: String): Boolean = client.namespaces().withName(name).get() != null

    fun get(
        apiVersion: String,
        kind: String,
        name: String,
        namespace: String?,
    ): Map<String, Any?>? {
        val op = client.genericKubernetesResources(apiVersion, kind)
        val found = (if (namespace != null) op.inNamespace(namespace).withName(name) else op.withName(name)).get()
        return found?.let(::toMap)
    }

    /**
     * fieldManager 는 기본 telos-provisioner. 여러 테넌트가 함께 쓰는 오브젝트(공유 Gateway 의 리스너)는 테넌트마다 관리자를 나눈다.
     * 같은 관리자로 다른 목록 항목을 번갈아 보내면 server-side apply 가 앞서 보낸 항목을 지운다 (2026-11-23 실측)
     */
    fun apply(
        manifest: Map<String, Any?>,
        dryRun: Boolean,
        fieldManager: String = FIELD_MANAGER,
    ): ApplyResult {
        val desired = serialization.convertValue(manifest, GenericKubernetesResource::class.java)
        val before = get(desired.apiVersion, desired.kind, desired.metadata.name, desired.metadata.namespace)
        val resource = client.resource(desired)
        val applied =
            (if (dryRun) resource.dryRun() else resource)
                .fieldManager(fieldManager)
                .forceConflicts()
                .serverSideApply()
        val after = toMap(applied)
        if (before == null) return ApplyResult.CREATED
        val changed = diffPaths(normalize(before), normalize(after))
        if (changed.isEmpty()) return ApplyResult.UNCHANGED
        // 경로만 남긴다. 값은 남기지 않는다 (Secret 이 아니어도 같은 규칙)
        log.info(
            "apply {} {}/{} dryRun={} changed={}",
            desired.kind,
            desired.metadata.namespace ?: "-",
            desired.metadata.name,
            dryRun,
            changed,
        )
        return ApplyResult.UPDATED
    }

    @Suppress("UNCHECKED_CAST")
    private fun toMap(resource: Any): Map<String, Any?> = serialization.convertValue(resource, Map::class.java) as Map<String, Any?>

    override fun close() = client.close()

    companion object {
        const val FIELD_MANAGER = "telos-provisioner"
        private val VOLATILE_METADATA = setOf("managedFields", "resourceVersion", "generation", "creationTimestamp", "uid", "selfLink")

        fun fromKubeconfig(
            path: String,
            context: String,
        ): ClusterClient {
            val config = Config.fromKubeconfig(context, File(path))
            return ClusterClient(KubernetesClientBuilder().withConfig(config).build())
        }

        /** 서버가 바꾸는 값(status, 버전, 관리 필드)을 빼고 비교한다 */
        private val log = org.slf4j.LoggerFactory.getLogger(ClusterClient::class.java)

        /** 두 객체에서 값이 다른 경로 (map 은 키별로 내려가고, 그 밖은 통째로 비교) */
        @Suppress("UNCHECKED_CAST")
        fun diffPaths(
            a: Any?,
            b: Any?,
            prefix: String = "",
        ): List<String> {
            if (a is Map<*, *> && b is Map<*, *>) {
                return (a.keys + b.keys).map { it.toString() }.sorted().flatMap { k ->
                    diffPaths((a as Map<String, Any?>)[k], (b as Map<String, Any?>)[k], if (prefix.isEmpty()) k else "$prefix.$k")
                }
            }
            return if (a == b) emptyList() else listOf(prefix)
        }

        @Suppress("UNCHECKED_CAST")
        fun normalize(obj: Map<String, Any?>): Map<String, Any?> {
            val metadata = (obj["metadata"] as? Map<String, Any?>).orEmpty() - VOLATILE_METADATA
            return obj - "status" + ("metadata" to metadata)
        }
    }
}

enum class ApplyResult { CREATED, UPDATED, UNCHANGED }

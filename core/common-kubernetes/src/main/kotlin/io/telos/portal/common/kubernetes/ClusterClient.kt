package io.telos.portal.common.kubernetes

import io.fabric8.kubernetes.api.model.GenericKubernetesResource
import io.fabric8.kubernetes.api.model.coordination.v1.Lease
import io.fabric8.kubernetes.api.model.coordination.v1.LeaseBuilder
import io.fabric8.kubernetes.api.model.coordination.v1.LeaseSpec
import io.fabric8.kubernetes.client.Config
import io.fabric8.kubernetes.client.KubernetesClient
import io.fabric8.kubernetes.client.KubernetesClientBuilder
import io.fabric8.kubernetes.client.KubernetesClientException
import io.fabric8.kubernetes.client.internal.KubeConfigUtils
import io.fabric8.kubernetes.client.utils.KubernetesSerialization
import java.io.File
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZonedDateTime

/**
 * 클러스터 하나의 클라이언트 (프로비저너 신원, ADR 0022). 로컬 실행은 프로비저너 SA 토큰 kubeconfig 파일, 클러스터 안 실행은
 * Management 를 Pod SA(in-cluster), 대상 클러스터를 OpenBao KV 의 kubeconfig 문자열로 만든다. kubeconfig 는 컨텍스트를 명시해서만 쓴다.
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

    /**
     * 적용 잠금 Lease(coordination.k8s.io/v1)를 잡는다. 잡았으면 null, 다른 보유자가 있으면 그 보유자를 돌려준다.
     * 보유자가 비었거나 만료(renewTime + leaseDurationSeconds 가 지남)됐을 때만 잡는다. 같은 보유자 이름이어도 다시 잡지 않는다
     * (같은 사용자의 로컬 실행 두 개를 막는다). 다른 실행과 동시에 쓰면 resourceVersion 충돌(409)이고, 그때는 다시 읽은 보유자를 준다
     */
    fun acquireLease(
        namespace: String,
        name: String,
        holder: String,
        duration: Duration,
        now: Instant,
    ): String? {
        val leases = client.leases().inNamespace(namespace)
        val current = leases.withName(name).get()
        val spec =
            LeaseSpec().apply {
                holderIdentity = holder
                leaseDurationSeconds = duration.seconds.toInt()
                acquireTime = microTime(now)
                renewTime = microTime(now)
            }
        try {
            if (current == null) {
                leases
                    .resource(
                        LeaseBuilder()
                            .withNewMetadata()
                            .withName(name)
                            .withNamespace(namespace)
                            .endMetadata()
                            .withSpec(spec)
                            .build(),
                    ).create()
                return null
            }
            val held = current.spec?.holderIdentity
            if (!held.isNullOrBlank() && !expired(current, now)) return held
            spec.leaseTransitions = (current.spec?.leaseTransitions ?: 0) + 1
            current.spec = spec
            leases.resource(current).update()
            return null
        } catch (e: KubernetesClientException) {
            if (e.code != CONFLICT) throw e
            return leases
                .withName(name)
                .get()
                ?.spec
                ?.holderIdentity
                ?.takeIf { it.isNotBlank() } ?: UNKNOWN_HOLDER
        }
    }

    /** 자기가 잡은 Lease 의 renewTime 을 지금으로. 보유자가 바뀌었거나(만료 뒤 다른 실행이 잡음) 충돌하면 false */
    fun renewLease(
        namespace: String,
        name: String,
        holder: String,
        now: Instant,
    ): Boolean {
        val leases = client.leases().inNamespace(namespace)
        val current = leases.withName(name).get() ?: return false
        if (current.spec?.holderIdentity != holder) return false
        current.spec.renewTime = microTime(now)
        return try {
            leases.resource(current).update()
            true
        } catch (e: KubernetesClientException) {
            if (e.code != CONFLICT) throw e
            false
        }
    }

    /** 자기가 잡은 Lease 를 놓는다(보유자를 비운다. 지우지 않는다: 권한은 get·create·update 뿐이다). 이미 다른 보유자면 그대로 둔다 */
    fun releaseLease(
        namespace: String,
        name: String,
        holder: String,
    ) {
        val leases = client.leases().inNamespace(namespace)
        val current = leases.withName(name).get() ?: return
        if (current.spec?.holderIdentity != holder) return
        current.spec.holderIdentity = null
        try {
            leases.resource(current).update()
        } catch (e: KubernetesClientException) {
            if (e.code != CONFLICT) throw e
        }
    }

    private fun expired(
        lease: Lease,
        now: Instant,
    ): Boolean {
        val spec = lease.spec ?: return true
        val since = (spec.renewTime ?: spec.acquireTime)?.toInstant() ?: return true
        return since.plusSeconds((spec.leaseDurationSeconds ?: 0).toLong()).isBefore(now)
    }

    @Suppress("UNCHECKED_CAST")
    private fun toMap(resource: Any): Map<String, Any?> = serialization.convertValue(resource, Map::class.java) as Map<String, Any?>

    override fun close() = client.close()

    companion object {
        const val FIELD_MANAGER = "telos-provisioner"
        private val VOLATILE_METADATA = setOf("managedFields", "resourceVersion", "generation", "creationTimestamp", "uid", "selfLink")

        /** Lease 충돌 뒤 다시 읽어도 보유자가 없을 때 쓰는 이름 */
        const val UNKNOWN_HOLDER = "unknown"
        private const val CONFLICT = 409

        /** Lease 시각(MicroTime)은 fabric8 모델에서 ZonedDateTime 이다 */
        private fun microTime(at: Instant): ZonedDateTime = at.atZone(ZoneOffset.UTC)

        fun fromKubeconfig(
            path: String,
            context: String,
        ): ClusterClient {
            val config = Config.fromKubeconfig(context, File(path))
            return ClusterClient(KubernetesClientBuilder().withConfig(config).build())
        }

        /**
         * kubeconfig 본문(OpenBao KV platform/provisioner/clusters/<CLUSTER_ID> 의 kubeconfig, 계획 provisioner-in-cluster PI-D3)으로 만든다.
         * 파일로 쓰지 않는다(루트 파일시스템 읽기 전용, 비밀값을 디스크에 남기지 않는다). 컨텍스트가 없으면 IllegalArgumentException
         */
        fun fromKubeconfigText(
            kubeconfig: String,
            context: String,
        ): ClusterClient {
            val parsed = KubeConfigUtils.parseConfigFromString(kubeconfig)
            require(parsed.contexts.orEmpty().any { it.name == context }) { "kubeconfig 에 컨텍스트가 없다: $context" }
            // KV 의 kubeconfig 는 current-context 가 비어 있다(로컬 kubeconfig 규칙과 같다). 고른 컨텍스트를 current 로 두고 읽는다
            parsed.currentContext = context
            val config = Config.fromKubeconfig(KubernetesSerialization().asYaml(parsed))
            return ClusterClient(KubernetesClientBuilder().withConfig(config).build())
        }

        /** Management 를 Pod 의 서비스 계정으로 (클러스터 안 프로비저너). Pod 밖이면 IllegalStateException (InClusterConfig) */
        fun inCluster(
            env: Map<String, String> = System.getenv(),
            serviceAccountDir: Path = InClusterConfig.defaultDir,
        ): ClusterClient = ClusterClient(KubernetesClientBuilder().withConfig(InClusterConfig.build(env, serviceAccountDir)).build())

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

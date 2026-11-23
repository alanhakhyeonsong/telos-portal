package io.telos.portal.provisioner.application.port.outbound

/**
 * 클러스터 리소스 (Management, 대상). 쓰기는 server-side apply, 필드 관리자 telos-provisioner.
 * 쓰기 범위는 클러스터의 승인 정책이 이름·네임스페이스·키로 제한한다 (ADR 0022).
 */
interface ClusterOutPort {
    fun namespaceExists(
        cluster: String,
        name: String,
    ): Boolean

    /** 리소스 하나. 없으면 null */
    fun get(
        cluster: String,
        ref: ResourceRef,
    ): Map<String, Any?>?

    /**
     * dryRun 이면 서버 dry-run 으로 승인 정책까지 거치고 저장하지 않는다.
     * owner 가 있으면 필드 관리자를 telos-provisioner-<owner> 로 나눈다 (여러 테넌트가 목록 항목을 나눠 갖는 공유 오브젝트)
     */
    fun apply(
        cluster: String,
        manifest: Map<String, Any?>,
        dryRun: Boolean,
        owner: String? = null,
    ): ApplyOutcome
}

data class ResourceRef(
    val apiVersion: String,
    val kind: String,
    val name: String,
    val namespace: String? = null,
)

enum class ApplyOutcome { CREATED, UPDATED, UNCHANGED }

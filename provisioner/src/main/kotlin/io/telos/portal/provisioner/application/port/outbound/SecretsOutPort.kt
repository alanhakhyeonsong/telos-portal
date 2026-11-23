package io.telos.portal.provisioner.application.port.outbound

/** 비밀 저장소 (design.md §3.13.7). 1차 구현은 OpenBao. 경로는 역할 이름을 쓴다(kv/tenants/<tenant>/<역할>/...). */
interface SecretsOutPort {
    /** KV 값. 없으면 null. 값은 로그·예외에 넣지 않는다 */
    fun read(path: String): Map<String, String>?

    fun write(
        path: String,
        data: Map<String, String>,
    )

    /** 테넌트 서명 키 (D3). 내보내기 불가로 만든다 */
    fun signingKeyExists(name: String): Boolean

    fun createSigningKey(name: String)

    /** 서명 키 최신 버전 공개키(PEM). 키가 없으면 null. 대상 클러스터 이미지 검증 정책에 넣는다 */
    fun signingPublicKey(name: String): String?

    /** 접근 정책 본문. 없으면 null */
    fun readPolicy(name: String): String?

    fun writePolicy(
        name: String,
        body: String,
    )

    /** 클러스터별 머신 인증 역할 (ESO). 없으면 null */
    fun readMachineRole(
        cluster: String,
        role: String,
    ): MachineRole?

    fun writeMachineRole(
        cluster: String,
        role: String,
        spec: MachineRole,
    )
}

/** 클러스터 SA 에 묶는 머신 인증 역할 (OpenBao JWT 역할). 비교하는 필드만 둔다 */
data class MachineRole(
    val boundSubject: String,
    val boundAudiences: List<String>,
    val policies: List<String>,
    val tokenTtlSeconds: Long,
)

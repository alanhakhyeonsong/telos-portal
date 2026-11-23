package io.telos.portal.provisioner.application.port.outbound

/** 비밀 저장소 (design.md §3.13.7). 1차 구현은 OpenBao. 경로는 역할 이름을 쓴다(kv/tenants/<tenant>/<역할>/...). */
interface SecretsOutPort {
    /** KV 값. 없으면 null. 값은 로그·예외에 넣지 않는다 */
    fun read(path: String): Map<String, String>?

    fun write(
        path: String,
        data: Map<String, String>,
    )
}

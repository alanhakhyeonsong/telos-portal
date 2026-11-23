package io.telos.portal.common.openbao

import io.telos.portal.common.http.JsonHttp
import java.util.concurrent.atomic.AtomicReference

/**
 * OpenBao 클라이언트 (AppRole 머신 신원, ADR 0020·0022). 토큰은 메모리에만 둔다.
 * KV v2 마운트 kv 를 쓴다 (design.md §3.13.7).
 */
class OpenBaoClient(
    private val baseUrl: String,
    private val kvMount: String = "kv",
) {
    private val token = AtomicReference<String?>(null)
    private val http = JsonHttp(baseUrl, { token.get()?.let { mapOf(TOKEN_HEADER to it) } ?: emptyMap() })

    /** 운영자가 래핑해 넘긴 secret_id(1회용)를 풀어 AppRole 로그인한다 */
    fun loginWithWrappedSecretId(
        roleId: String,
        wrappingToken: String,
    ) {
        val secretId =
            JsonHttp(baseUrl, { mapOf(TOKEN_HEADER to wrappingToken) })
                .send("POST", "/v1/sys/wrapping/unwrap")
                .json()["data"]["secret_id"]
                .asString()
        val login = JsonHttp(baseUrl).send("POST", "/v1/auth/approle/login", mapOf("role_id" to roleId, "secret_id" to secretId))
        token.set(login.json()["auth"]["client_token"].asString())
    }

    val loggedIn: Boolean
        get() = token.get() != null

    /** KV 값. 없으면 null */
    fun kvRead(path: String): Map<String, String>? {
        val result = http.send("GET", "/v1/$kvMount/data/$path", accept = setOf(NOT_FOUND))
        if (result.status == NOT_FOUND) return null
        return result
            .json()["data"]["data"]
            .properties()
            .associate { (k, v) -> k to v.asString() }
    }

    fun kvWrite(
        path: String,
        data: Map<String, String>,
    ) {
        http.send("POST", "/v1/$kvMount/data/$path", mapOf("data" to data))
    }

    /** 실행 끝에 자기 토큰을 폐기한다 */
    fun revokeSelf() {
        if (token.get() == null) return
        http.send("POST", "/v1/auth/token/revoke-self")
        token.set(null)
    }

    private companion object {
        const val TOKEN_HEADER = "X-Vault-Token"
        const val NOT_FOUND = 404
    }
}

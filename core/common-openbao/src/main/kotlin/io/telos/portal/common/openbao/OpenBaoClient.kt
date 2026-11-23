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

    /** Transit 키가 있는지 (D3 테넌트 서명 키 cosign-<tenant>) */
    fun transitKeyExists(name: String): Boolean = http.send("GET", "/v1/transit/keys/$name", accept = setOf(NOT_FOUND)).status != NOT_FOUND

    /** Transit 키의 최신 버전 공개키(PEM). 키가 없으면 null. 공개 정보다 */
    fun transitLatestPublicKey(name: String): String? {
        val r = http.send("GET", "/v1/transit/keys/$name", accept = setOf(NOT_FOUND))
        if (r.status == NOT_FOUND) return null
        val data = r.json()["data"]
        val latest = data["latest_version"].asInt().toString()
        return data["keys"][latest]["public_key"].asString()
    }

    /** 서명 키 생성. 내보내기·평문 백업은 끈다 (secrets_openbao_baseline 과 같은 값) */
    fun createTransitKey(
        name: String,
        type: String,
    ) {
        http.send("POST", "/v1/transit/keys/$name", mapOf("type" to type, "exportable" to false, "allow_plaintext_backup" to false))
    }

    /** ACL 정책 본문. 없으면 null */
    fun readPolicy(name: String): String? {
        val r = http.send("GET", "/v1/sys/policies/acl/$name", accept = setOf(NOT_FOUND))
        return if (r.status == NOT_FOUND) null else r.json()["data"]["policy"].asString()
    }

    fun writePolicy(
        name: String,
        policy: String,
    ) {
        http.send("PUT", "/v1/sys/policies/acl/$name", mapOf("policy" to policy))
    }

    /** JWT 역할 설정. 없으면 null. 값은 문자열·숫자·문자열 목록만 쓴다 */
    fun readJwtRole(
        mount: String,
        role: String,
    ): Map<String, Any?>? {
        val r = http.send("GET", "/v1/auth/$mount/role/$role", accept = setOf(NOT_FOUND))
        if (r.status == NOT_FOUND) return null
        return r.json()["data"].properties().associate { (k, v) ->
            k to
                when {
                    v.isArray -> v.values().map { it.asString() }
                    v.isNumber -> v.asLong()
                    v.isNull -> null
                    else -> v.asString()
                }
        }
    }

    fun writeJwtRole(
        mount: String,
        role: String,
        spec: Map<String, Any?>,
    ) {
        http.send("POST", "/v1/auth/$mount/role/$role", spec)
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

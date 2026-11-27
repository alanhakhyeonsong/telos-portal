package io.telos.portal.common.openbao

import io.telos.portal.common.http.JsonHttp
import io.telos.portal.common.http.ToolApiException
import org.slf4j.LoggerFactory
import tools.jackson.databind.JsonNode
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference

/**
 * OpenBao 클라이언트 (머신 신원, ADR 0020·0022). 토큰은 메모리에만 둔다.
 * 로그인은 둘이다: 로컬 실행은 운영자가 래핑해 넘긴 AppRole secret_id, 클러스터 안 실행은 Pod 의 projected SA 토큰으로 JWT auth(설계서 §2.3).
 * 토큰은 요청 때 TTL 의 2/3 이 지났으면 갱신하고, 갱신이 처음 TTL 을 채우지 못하면(최대 TTL) JWT 로 다시 로그인한다.
 * AppRole 은 secret_id 가 1회용이라 다시 로그인하지 못한다(최대 TTL 까지 갱신만 한다).
 * KV v2 마운트 kv 를 쓴다 (design.md §3.13.7).
 */
class OpenBaoClient(
    private val baseUrl: String,
    private val kvMount: String = "kv",
    private val clock: Clock = Clock.systemUTC(),
) {
    private val session = AtomicReference<Session?>(null)

    @Volatile
    private var relogin: (() -> Session)? = null
    private val http = JsonHttp(baseUrl, { freshToken()?.let { mapOf(TOKEN_HEADER to it) } ?: emptyMap() })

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
        session.set(sessionOf(login.json()["auth"]))
    }

    /**
     * Pod 의 projected SA 토큰(audience openbao)으로 JWT auth 로그인한다 (auth/<mount>/login, 역할 role).
     * 토큰 파일은 로그인할 때마다 다시 읽는다(kubelet 이 회전한다). 다시 로그인할 때도 같은 파일을 쓴다
     */
    fun loginWithJwt(
        mount: String,
        role: String,
        tokenFile: Path,
    ) {
        require(MOUNT.matches(mount)) { "JWT auth 마운트 이름 형식이 아니다: $mount" }
        require(MOUNT.matches(role)) { "JWT 역할 이름 형식이 아니다: $role" }
        val login = {
            val jwt = Files.readString(tokenFile).trim()
            check(jwt.isNotEmpty()) { "projected 토큰 파일이 비었다: $tokenFile" }
            sessionOf(JsonHttp(baseUrl).send("POST", "/v1/auth/$mount/login", mapOf("role" to role, "jwt" to jwt)).json()["auth"])
        }
        session.set(login())
        relogin = login
    }

    val loggedIn: Boolean
        get() = session.get() != null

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
        if (session.get() == null) return
        http.send("POST", "/v1/auth/token/revoke-self")
        session.set(null)
        relogin = null
    }

    /**
     * 요청마다 부른다. TTL 의 2/3 이 지났으면 갱신(renew-self)하고, 갱신이 처음 TTL 보다 짧거나(최대 TTL) 실패하면 다시 로그인한다.
     * 다시 로그인할 수 없는 AppRole 은 갱신 결과를 그대로 쓰고, 갱신도 실패하면 지금 토큰을 둔다(만료되면 요청이 403 으로 실패한다)
     */
    @Synchronized
    private fun freshToken(): String? {
        val current = session.get() ?: return null
        if (current.ttl.isZero || clock.instant().isBefore(current.renewAt)) return current.token
        val renewed = if (current.renewable) renew(current) else null
        val login = relogin
        val next =
            when {
                renewed != null && renewed.ttl >= current.loginTtl -> renewed
                login != null -> login()
                else -> renewed ?: current
            }
        session.set(next)
        return next.token
    }

    private fun renew(current: Session): Session? =
        try {
            val auth = JsonHttp(baseUrl, { mapOf(TOKEN_HEADER to current.token) }).send("POST", "/v1/auth/token/renew-self").json()["auth"]
            sessionOf(auth, current.loginTtl)
        } catch (e: ToolApiException) {
            log.warn("OpenBao 토큰 갱신 실패 status={}", e.status)
            null
        } catch (e: IOException) {
            log.warn("OpenBao 토큰 갱신 실패 error={}", e.javaClass.simpleName)
            null
        }

    /** 로그인·갱신 응답의 auth. loginTtl 은 로그인 때 받은 TTL 이다(갱신이 이보다 짧으면 최대 TTL 에 닿은 것) */
    private fun sessionOf(
        auth: JsonNode,
        loginTtl: Duration? = null,
    ): Session {
        val ttl = Duration.ofSeconds(auth["lease_duration"]?.asLong() ?: 0L)
        val now = clock.instant()
        return Session(
            token = auth["client_token"].asString(),
            ttl = ttl,
            loginTtl = loginTtl ?: ttl,
            renewAt = now.plus(ttl.multipliedBy(2).dividedBy(3)),
            renewable = auth["renewable"]?.asBoolean() ?: false,
        )
    }

    /** 토큰과 수명. 비밀값을 담으므로 data class 로 만들지 않는다(toString 에 값이 나오면 안 된다) */
    private class Session(
        val token: String,
        val ttl: Duration,
        val loginTtl: Duration,
        val renewAt: Instant,
        val renewable: Boolean,
    )

    private companion object {
        const val TOKEN_HEADER = "X-Vault-Token"
        const val NOT_FOUND = 404
        val MOUNT = Regex("^[a-z0-9][a-z0-9-]{0,62}$")
        val log = LoggerFactory.getLogger(OpenBaoClient::class.java)
    }
}

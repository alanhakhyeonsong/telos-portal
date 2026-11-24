package io.telos.portal.common.keycloak

import io.telos.portal.common.http.JsonHttp
import java.time.Clock
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference

/**
 * Keycloak 서비스 계정 토큰 (client_credentials). 포털 도구 계정(Jenkins JWT Auth Filter, Argo CD OIDC)이 쓴다 (5-5 P1).
 * 만료 30초 전까지 메모리에 둔다. 2026-11-24 실측: expires_in 600초. 토큰·비밀값은 로그·예외·toString 에 넣지 않는다
 */
class ClientCredentialsTokens(
    private val baseUrl: String,
    private val realm: String,
    private val clientId: String,
    private val clientSecret: String,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val cached = AtomicReference<Pair<String, Instant>?>(null)

    fun token(): String {
        val now = clock.instant()
        cached.get()?.let { (value, expiresAt) -> if (expiresAt.isAfter(now.plusSeconds(REFRESH_BEFORE_SECONDS))) return value }
        val r =
            JsonHttp(baseUrl)
                .send(
                    "POST",
                    "/realms/${JsonHttp.encode(realm)}/protocol/openid-connect/token",
                    JsonHttp.form(mapOf("grant_type" to "client_credentials", "client_id" to clientId, "client_secret" to clientSecret)),
                    contentType = JsonHttp.FORM,
                ).json()
        val value = r["access_token"].asString()
        cached.set(value to now.plusSeconds(r["expires_in"].asLong()))
        return value
    }

    override fun toString(): String = "ClientCredentialsTokens(realm=$realm, clientId=$clientId, secret=<REDACTED>)"

    private companion object {
        const val REFRESH_BEFORE_SECONDS = 30L
    }
}

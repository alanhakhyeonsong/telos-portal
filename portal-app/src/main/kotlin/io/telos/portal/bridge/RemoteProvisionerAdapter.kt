package io.telos.portal.bridge

import io.telos.portal.authz.adapter.common.web.AccessGuard
import io.telos.portal.common.http.HttpResult
import io.telos.portal.common.http.JsonHttp
import io.telos.portal.common.http.ToolApiException
import io.telos.portal.common.web.TraceIds
import io.telos.portal.provisioner.adapter.reconcile.restIn.ReconcileController
import io.telos.portal.provisioner.application.port.inbound.reconcile.ReconcileAllInPort
import io.telos.portal.provisioner.application.port.inbound.reconcile.ReconcileAppCommand
import io.telos.portal.provisioner.application.port.inbound.reconcile.ReconcileAppInPort
import io.telos.portal.provisioner.application.port.inbound.reconcile.ReconcileTenantInPort
import io.telos.portal.provisioner.domain.exception.CatalogInvalidException
import io.telos.portal.provisioner.domain.exception.InvalidIdentifierException
import io.telos.portal.provisioner.domain.exception.ProvisionerErrorCode
import io.telos.portal.provisioner.domain.exception.ProvisionerUnavailableException
import io.telos.portal.provisioner.domain.exception.ReconcileInProgressException
import io.telos.portal.provisioner.domain.exception.ReconcileStepException
import io.telos.portal.provisioner.domain.model.AppName
import io.telos.portal.provisioner.domain.model.ReconcileAllReport
import io.telos.portal.provisioner.domain.model.ReconcileFailure
import io.telos.portal.provisioner.domain.model.ReconcileOutcome
import io.telos.portal.provisioner.domain.model.ReconcileReport
import io.telos.portal.provisioner.domain.model.ReconcileStep
import io.telos.portal.provisioner.domain.model.ReconcileTarget
import io.telos.portal.provisioner.domain.model.StepResult
import io.telos.portal.provisioner.domain.model.TenantId
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.oauth2.core.oidc.user.OidcUser
import org.springframework.stereotype.Component
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import java.io.IOException
import java.net.http.HttpClient
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration

/**
 * BFF(portal-api) → 클러스터 안 프로비저너(portal-provisioner) 원격 어댑터 (계획 provisioner-in-cluster PI-D1·D4).
 * provisioner 모듈의 대조 InPort 를 HTTP 로 구현한다. 운영 대조·앱 대조 컨트롤러와 팀 등록 드라이런 브리지(ProvisionerReconcilePreviewAdapter)는
 * 같은 InPort 를 ObjectProvider 로 찾으므로 바뀌지 않는다. telos.portal.provisioner.remote-url 이 있을 때만 생긴다(없으면 지금처럼 503 PROVISIONER_DISABLED).
 * 같은 실행에 프로비저너를 함께 켜면(openbao-url) InPort 가 둘이 되므로 기동에서 멈춘다.
 *
 * - 인증: 이 Pod 의 projected SA 토큰(audience telos-provisioner) 파일을 요청마다 읽어 Authorization: Bearer 로 싣는다. 프로비저너가 TokenReview 로 확인한다.
 * - 요청자: 사용자 이름과 BFF 요청 ID 를 헤더로 싣는다(감사 로그는 양쪽). 사용자 인가는 BFF 가 이미 했다.
 * - 응답: 200·422 는 대조 보고서, 409 는 그대로(RECONCILE_IN_PROGRESS 는 보유자 포함), 400·500 은 같은 오류 코드,
 *   그 밖(연결 실패, 시간 초과, 401·403·404·5xx, 모르는 본문)은 503 PROVISIONER_UNAVAILABLE 이다. 원격 응답 본문 원문은 로그에 넣지 않는다
 */
@Component
@ConditionalOnExpression("'\${telos.portal.provisioner.remote-url:}' != ''")
class RemoteProvisionerAdapter(
    @Value("\${telos.portal.provisioner.remote-url}") remoteUrl: String,
    @param:Value("\${telos.portal.provisioner.token-file:$DEFAULT_TOKEN_FILE}") private val tokenFile: String,
    @Value("\${telos.portal.provisioner.timeout:PT30M}") timeout: Duration,
    @Value("\${telos.provisioner.openbao-url:}") localProvisioner: String,
    private val guards: ObjectProvider<AccessGuard>,
) : ReconcileTenantInPort,
    ReconcileAppInPort,
    ReconcileAllInPort {
    init {
        require(localProvisioner.isBlank()) {
            "telos.portal.provisioner.remote-url 과 같은 실행의 프로비저너(telos.provisioner.openbao-url)를 함께 켤 수 없다"
        }
        require(REMOTE_URL.matches(remoteUrl)) { "telos.portal.provisioner.remote-url 은 http(s)://<호스트>[:포트] 다" }
    }

    // 전체 적용은 10분을 넘을 수 있다. 연결은 짧게, 응답은 길게 기다린다
    private val http =
        JsonHttp(
            remoteUrl,
            { headers() },
            timeout,
            HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build(),
        )

    override fun reconcile(
        tenant: TenantId,
        dryRun: Boolean,
    ): ReconcileReport = report(call("/internal/provisioner/tenants/${JsonHttp.encode(tenant.value)}", dryRun))

    override fun reconcile(command: ReconcileAppCommand): ReconcileReport =
        report(
            call(
                "/internal/provisioner/tenants/${JsonHttp.encode(command.tenant.value)}/apps/${JsonHttp.encode(command.app.value)}",
                command.dryRun,
            ),
        )

    override fun reconcileAll(dryRun: Boolean): ReconcileAllReport {
        val body = call("/internal/provisioner/all", dryRun)
        return parse { ReconcileAllReport(body["dryRun"].asBoolean(), body["reports"].values().map(::report)) }
    }

    private fun call(
        path: String,
        dryRun: Boolean,
    ): JsonNode {
        val result =
            try {
                http.send("POST", "$path?dryRun=$dryRun", accept = ACCEPTED)
            } catch (e: ToolApiException) {
                log.warn("원격 프로비저너 호출 실패 path={} status={}", e.path, e.status)
                throw ProvisionerUnavailableException()
            } catch (e: IOException) {
                log.warn("원격 프로비저너 호출 실패 path={} error={}", path, e.javaClass.simpleName)
                throw ProvisionerUnavailableException()
            }
        return when (result.status) {
            OK, UNPROCESSABLE -> parse { result.json() }
            else -> throw problem(path, result)
        }
    }

    /** 원격 오류(problem+json)를 같은 의미의 도메인 예외로. 모르는 것은 닿지 않음(503) */
    private fun problem(
        path: String,
        result: HttpResult,
    ): RuntimeException {
        val body = runCatching { result.json() }.getOrNull()
        val code = body?.get("code")?.takeIf { it.isString }?.asString()
        val detail = body?.get("detail")?.takeIf { it.isString }?.asString() ?: ""
        log.warn("원격 프로비저너 거절 path={} status={} code={}", path, result.status, code ?: "-")
        val known = ProvisionerErrorCode.entries.firstOrNull { it.name == code }
        return when {
            known == ProvisionerErrorCode.RECONCILE_IN_PROGRESS ->
                ReconcileInProgressException(body?.get("holder")?.takeIf { it.isString }?.asString())
            result.status == CONFLICT && known != null -> ReconcileStepException(known, detail)
            result.status == BAD_REQUEST && known == ProvisionerErrorCode.INVALID_IDENTIFIER -> InvalidIdentifierException(detail)
            result.status == SERVER_ERROR && known == ProvisionerErrorCode.CATALOG_INVALID -> CatalogInvalidException("원격 프로비저너 카탈로그 오류")
            else -> ProvisionerUnavailableException()
        }
    }

    private fun report(node: JsonNode): ReconcileReport =
        parse {
            val target = node["target"].asString().split('/')
            ReconcileReport(
                target =
                    when (target.size) {
                        1 -> ReconcileTarget.Tenant(TenantId(target[0]))
                        else -> ReconcileTarget.App(TenantId(target[0]), AppName(target[1]))
                    },
                dryRun = node["dryRun"].asBoolean(),
                steps =
                    node["steps"].values().map {
                        StepResult(
                            ReconcileStep.valueOf(it["step"].asString()),
                            ReconcileOutcome.valueOf(it["outcome"].asString()),
                            it["detail"]?.takeIf { d -> d.isString }?.asString(),
                        )
                    },
                failure =
                    node["failure"]?.takeIf { it.isObject }?.let {
                        ReconcileFailure(
                            ReconcileStep.valueOf(it["step"].asString()),
                            ProvisionerErrorCode.valueOf(it["code"].asString()),
                            it["message"].asString(),
                        )
                    },
            )
        }

    /** 보고서 모양이 다르면(버전 어긋남) 닿지 않음으로 본다. 본문은 로그에 넣지 않는다 */
    private fun <T> parse(block: () -> T): T =
        try {
            block()
        } catch (e: RuntimeException) {
            if (e is JacksonException || e is IllegalArgumentException || e is NullPointerException || e is IllegalStateException) {
                log.warn("원격 프로비저너 응답을 읽지 못했다 error={}", e.javaClass.simpleName)
                throw ProvisionerUnavailableException()
            }
            throw e
        }

    private fun headers(): Map<String, String> {
        val token =
            try {
                Files.readString(Path.of(tokenFile)).trim()
            } catch (e: IOException) {
                log.warn("프로비저너 호출 토큰을 읽지 못했다 file={} error={}", tokenFile, e.javaClass.simpleName)
                throw ProvisionerUnavailableException()
            }
        return buildMap {
            put(AUTHORIZATION, "Bearer $token")
            requester()?.let { put(ReconcileController.REQUESTED_BY, it) }
            TraceIds.current()?.let { put(ReconcileController.REQUEST_ID, it) }
        }
    }

    /** 요청자 사용자 이름 (인가 모듈이 해석한 이름. 세션이 없는 호출이면 null) */
    private fun requester(): String? {
        val user = SecurityContextHolder.getContext().authentication?.principal as? OidcUser ?: return null
        return runCatching { guards.ifAvailable?.principal(user)?.username }.getOrNull()
    }

    private companion object {
        const val DEFAULT_TOKEN_FILE = "/var/run/secrets/telos/provisioner/token"
        const val AUTHORIZATION = "Authorization"

        const val OK = 200
        const val UNPROCESSABLE = 422
        const val CONFLICT = 409
        const val BAD_REQUEST = 400
        const val SERVER_ERROR = 500
        val ACCEPTED = setOf(400, 401, 403, 404, 409, 422, 500, 502, 503)
        val CONNECT_TIMEOUT: Duration = Duration.ofSeconds(5)
        val REMOTE_URL = Regex("^https?://[A-Za-z0-9.-]+(:[0-9]{1,5})?/?$")
        val log = LoggerFactory.getLogger(RemoteProvisionerAdapter::class.java)
    }
}

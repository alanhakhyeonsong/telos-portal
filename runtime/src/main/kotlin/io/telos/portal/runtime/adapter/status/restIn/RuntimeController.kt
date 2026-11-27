package io.telos.portal.runtime.adapter.status.restIn

import io.telos.portal.authz.AuthzPolicyEnabled
import io.telos.portal.authz.adapter.common.web.AccessGuard
import io.telos.portal.authz.adapter.common.web.ResourceNames
import io.telos.portal.runtime.application.port.inbound.logs.PodLogInPort
import io.telos.portal.runtime.application.port.inbound.logs.PodLogQuery
import io.telos.portal.runtime.application.port.inbound.status.RuntimeStatusInPort
import io.telos.portal.runtime.domain.exception.InvalidIdentifierException
import io.telos.portal.runtime.domain.exception.ToolsDisabledException
import io.telos.portal.runtime.domain.model.AppName
import io.telos.portal.runtime.domain.model.ContainerName
import io.telos.portal.runtime.domain.model.EnvironmentId
import io.telos.portal.runtime.domain.model.PodName
import io.telos.portal.runtime.domain.model.RuntimeScope
import io.telos.portal.runtime.domain.model.TenantId
import org.springframework.beans.factory.ObjectProvider
import org.springframework.http.MediaType
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.core.oidc.user.OidcUser
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter

/**
 * 앱 상세 > 런타임 (design.md §3.13.5). 리소스는 trn:telos:<env>:<team>:app/<app> 이다.
 * 상태는 runtime:Read, 로그는 runtime:ReadLogs(요청마다 감사 기록, 로그는 저장하지 않는다). 다른 팀 404, 권한 없음 403.
 * 대상 클러스터 연결이 없으면 503 TOOLS_DISABLED, 연결이 없는 환경이면 404 ENVIRONMENT_NOT_FOUND
 */
@RestController
@RequestMapping("/api/teams/{team}/apps/{app}/environments/{environment}/runtime")
@AuthzPolicyEnabled
class RuntimeController(
    private val guard: AccessGuard,
    private val names: ResourceNames,
    private val status: ObjectProvider<RuntimeStatusInPort>,
    private val logs: ObjectProvider<PodLogInPort>,
    private val streamer: PodLogStreamer,
) {
    /** 앱 네임스페이스의 Deployment·ReplicaSet·Pod·이벤트(최근 것부터) */
    @GetMapping
    fun status(
        @AuthenticationPrincipal user: OidcUser,
        @PathVariable("team") team: String,
        @PathVariable("app") app: String,
        @PathVariable("environment") environment: String,
    ): RuntimeResponse {
        val scope = RuntimeScope(TenantId(team), AppName(app), EnvironmentId(environment))
        guard.require(user, RUNTIME_READ, trn(scope))
        val port = status.ifAvailable ?: throw ToolsDisabledException()
        return RuntimeResponse.from(port.status(scope))
    }

    /** Pod 로그 SSE. tail 기본 200·최대 2000줄, follow 기본 true. 상한은 PodLogStreamer */
    @GetMapping("/pods/{pod}/log", produces = [MediaType.TEXT_EVENT_STREAM_VALUE])
    fun log(
        @AuthenticationPrincipal user: OidcUser,
        @PathVariable("team") team: String,
        @PathVariable("app") app: String,
        @PathVariable("environment") environment: String,
        @PathVariable("pod") pod: String,
        @RequestParam(name = "container", required = false) container: String?,
        @RequestParam(name = "tail", required = false) tail: Int?,
        @RequestParam(name = "follow", required = false) follow: Boolean?,
    ): SseEmitter {
        val scope = RuntimeScope(TenantId(team), AppName(app), EnvironmentId(environment))
        guard.require(user, RUNTIME_READ_LOGS, trn(scope))
        val port = logs.ifAvailable ?: throw ToolsDisabledException()
        val lines = tail ?: PodLogQuery.DEFAULT_TAIL_LINES
        if (lines !in 1..PodLogQuery.MAX_TAIL_LINES) throw InvalidIdentifierException("tail 은 1 이상 ${PodLogQuery.MAX_TAIL_LINES} 이하여야 합니다")
        val query = PodLogQuery(scope, PodName(pod), container?.let(::ContainerName), lines, follow ?: true)
        return streamer.stream { port.open(query) }
    }

    private fun trn(scope: RuntimeScope): String = names.app(scope.environment.toString(), scope.tenant.toString(), scope.app.toString())

    private companion object {
        const val RUNTIME_READ = "runtime:Read"
        const val RUNTIME_READ_LOGS = "runtime:ReadLogs"
    }
}

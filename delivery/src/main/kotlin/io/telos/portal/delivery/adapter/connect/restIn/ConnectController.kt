package io.telos.portal.delivery.adapter.connect.restIn

import io.telos.portal.authz.adapter.common.web.AccessGuard
import io.telos.portal.common.web.TraceIds
import io.telos.portal.delivery.DeliveryEnabled
import io.telos.portal.delivery.application.port.inbound.connect.ConnectAppInPort
import io.telos.portal.delivery.application.port.inbound.connect.ConnectCommand
import io.telos.portal.delivery.domain.exception.ToolsDisabledException
import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.GitRepository
import io.telos.portal.delivery.domain.model.TenantId
import io.telos.portal.delivery.domain.model.WorkloadType
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.core.oidc.user.OidcUser
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.servlet.support.ServletUriComponentsBuilder

/**
 * 저장소 연결 (design.md §3.13.5 팀 메뉴 > 저장소 연결). repo:Connect(team-admin) 를 trn:telos:mgmt:<team>:app/<app> 에 판정한다.
 * 결과는 GitOps PR 이라 202 이고 Location 은 연결 상태(repo:Read)다
 */
@RestController
@RequestMapping("/api/teams/{team}/apps")
@DeliveryEnabled
class ConnectController(
    private val guard: AccessGuard,
    private val connect: ObjectProvider<ConnectAppInPort>,
    @param:Value("\${telos.portal.delivery.management-cluster:mgmt}") private val managementCluster: String,
) {
    @PostMapping
    fun connect(
        @AuthenticationPrincipal user: OidcUser,
        @PathVariable("team") team: String,
        @RequestBody body: ConnectRequest,
    ): ResponseEntity<ConnectResponse> {
        val tenant = TenantId(team)
        val app = AppName(body.app)
        guard.require(user, REPO_CONNECT, trn(tenant, app))
        val command =
            ConnectCommand(
                tenant = tenant,
                app = app,
                source = GitRepository.parse(body.sourceRepository),
                environments = body.environments.map(::EnvironmentId),
                workload = WorkloadType.parse(body.workloadType),
                containerPort = body.containerPort ?: DEFAULT_PORT,
                autoDeploy = body.autoDeploy ?: true,
                requestedBy = guard.principal(user).username,
                requestId = TraceIds.current() ?: TraceIds.newId(),
            )
        val result = port().connect(command)
        val location =
            ServletUriComponentsBuilder
                .fromCurrentContextPath()
                .path("/api/teams/{team}/apps/{app}/connection")
                .buildAndExpand(tenant.value, app.value)
                .toUri()
        return ResponseEntity.accepted().location(location).body(ConnectResponse.from(result))
    }

    @GetMapping("/{app}/connection")
    fun connection(
        @AuthenticationPrincipal user: OidcUser,
        @PathVariable("team") team: String,
        @PathVariable("app") app: String,
    ): ConnectionResponse {
        val tenant = TenantId(team)
        val name = AppName(app)
        guard.require(user, REPO_READ, trn(tenant, name))
        return ConnectionResponse.from(port().connection(tenant, name))
    }

    private fun port() = connect.ifAvailable ?: throw ToolsDisabledException()

    private fun trn(
        tenant: TenantId,
        app: AppName,
    ) = "trn:telos:$managementCluster:$tenant:app/$app"

    private companion object {
        const val REPO_CONNECT = "repo:Connect"
        const val REPO_READ = "repo:Read"
        const val DEFAULT_PORT = 8080
    }
}

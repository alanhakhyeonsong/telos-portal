package io.telos.portal.provisioner.adapter.reconcile.restIn

import io.telos.portal.authz.AuthzPolicyEnabled
import io.telos.portal.authz.adapter.common.web.AccessGuard
import io.telos.portal.common.web.TraceIds
import io.telos.portal.provisioner.application.port.inbound.reconcile.ReconcileAppCommand
import io.telos.portal.provisioner.application.port.inbound.reconcile.ReconcileAppInPort
import io.telos.portal.provisioner.domain.exception.ProvisionerDisabledException
import io.telos.portal.provisioner.domain.exception.ReconcileStepException
import io.telos.portal.provisioner.domain.model.AppName
import io.telos.portal.provisioner.domain.model.TenantId
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Value
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.core.oidc.user.OidcUser
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RestController

/**
 * 저장소 연결의 마지막 단계 (5-5 P5f): 연결 PR 이 병합된 뒤 팀 관리자가 자기 앱의 대조를 적용한다(소스 저장소 키, CI Job, 앱 네임스페이스).
 * repo:Connect 를 trn:telos:mgmt:<team>:app/<app> 에 판정한다. 원하는 상태는 Git(검토한 PR)이라 요청 값으로 바꿀 수 있는 것이 없다.
 * 대조 실패는 실패 단계의 오류 코드로 problem+json 을 준다(예: 소스 저장소에 프로비저너 App 미설치 SCM_APP_NOT_INSTALLED 409).
 * 프로비저너가 꺼진 실행(머신 신원 없음)에서는 503 PROVISIONER_DISABLED, 다른 대조 적용이 진행 중이면 409 RECONCILE_IN_PROGRESS 다
 */
@RestController
@AuthzPolicyEnabled
class AppReconcileController(
    private val guard: AccessGuard,
    private val gate: ReconcileGate,
    private val apps: ObjectProvider<ReconcileAppInPort>,
    // 포털 BFF 값이 없으면(프로비저너만 켠 실행) 프로비저너 프로필 값, 둘 다 없으면 로컬 Management (N6 계약 D1)
    @param:Value("\${telos.portal.delivery.management-cluster:\${telos.provisioner.settings.management-cluster:mgmt}}")
    private val managementCluster: String,
) {
    @PostMapping("/api/teams/{team}/apps/{app}/reconcile")
    fun reconcile(
        @AuthenticationPrincipal user: OidcUser,
        @PathVariable("team") team: String,
        @PathVariable("app") app: String,
    ): ReconcileResponse {
        val tenant = TenantId(team)
        val name = AppName(app)
        guard.require(user, REPO_CONNECT, "trn:telos:$managementCluster:$tenant:app/$name")
        val port = apps.ifAvailable ?: throw ProvisionerDisabledException()
        val report = gate.apply(dryRun = false) { port.reconcile(ReconcileAppCommand(tenant, name, dryRun = false)) }
        log.info(
            "앱 대조 요청 tenant={} app={} changed={} failure={} requestId={}",
            tenant,
            name,
            report.changed,
            report.failure?.code,
            TraceIds.current(),
        )
        report.failure?.let { throw ReconcileStepException(it.code, it.message) }
        return ReconcileResponse.from(report)
    }

    private companion object {
        val log = LoggerFactory.getLogger(AppReconcileController::class.java)
        const val REPO_CONNECT = "repo:Connect"
    }
}

package io.telos.portal.provisioner.adapter.reconcile.restIn

import io.telos.portal.authz.AuthzPolicyEnabled
import io.telos.portal.authz.adapter.common.web.AccessGuard
import io.telos.portal.common.web.TraceIds
import io.telos.portal.provisioner.application.port.inbound.reconcile.ReconcileAllInPort
import io.telos.portal.provisioner.application.port.inbound.reconcile.ReconcileAppCommand
import io.telos.portal.provisioner.application.port.inbound.reconcile.ReconcileAppInPort
import io.telos.portal.provisioner.application.port.inbound.reconcile.ReconcileTenantInPort
import io.telos.portal.provisioner.domain.exception.ProvisionerDisabledException
import io.telos.portal.provisioner.domain.model.AppName
import io.telos.portal.provisioner.domain.model.ReconcileReport
import io.telos.portal.provisioner.domain.model.TenantId
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.core.oidc.user.OidcUser
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/**
 * 운영 > 대조 실행 (5-5 P5g, D2: 관리 API 와 같은 유스케이스를 인가 뒤 부른다). platform:Reconcile 을 trn:telos:<mgmt>:*:platform/tenants 에 판정한다.
 * 기본은 드라이런이고 dryRun=false 일 때만 적용한다(적용은 한 번에 하나, ReconcileGate).
 * 응답은 관리 API 와 같은 대조 보고서다. 대조 실패가 있으면 422 와 보고서 본문이다(작업 보고서라 problem+json 이 아니다, CLAUDE.md §5-1).
 * 요청 오류·권한·프로비저너 꺼짐(503 PROVISIONER_DISABLED)은 problem+json 이다
 */
@RestController
@RequestMapping("/api/platform")
@AuthzPolicyEnabled
class PlatformReconcileController(
    private val guard: AccessGuard,
    private val gate: ReconcileGate,
    private val tenants: ObjectProvider<ReconcileTenantInPort>,
    private val apps: ObjectProvider<ReconcileAppInPort>,
    private val all: ObjectProvider<ReconcileAllInPort>,
    // 포털 BFF 값이 없으면(프로비저너만 켠 실행) 프로비저너 프로필 값, 둘 다 없으면 로컬 Management (N6 계약 D1)
    @param:Value("\${telos.portal.delivery.management-cluster:\${telos.provisioner.settings.management-cluster:mgmt}}")
    private val managementCluster: String,
) {
    @PostMapping("/tenants/{tenant}/reconcile")
    fun tenant(
        @AuthenticationPrincipal user: OidcUser,
        @PathVariable("tenant") tenant: String,
        @RequestParam(name = "dryRun", defaultValue = "true") dryRun: Boolean,
    ): ResponseEntity<ReconcileResponse> {
        val id = TenantId(tenant)
        val who = authorize(user)
        val port = tenants.ifAvailable ?: throw ProvisionerDisabledException()
        val report = gate.apply(dryRun) { port.reconcile(id, dryRun) }
        audit(who, id.value, report.dryRun, report.changed, report.failure?.code?.name)
        return respond(report)
    }

    @PostMapping("/tenants/{tenant}/apps/{app}/reconcile")
    fun app(
        @AuthenticationPrincipal user: OidcUser,
        @PathVariable("tenant") tenant: String,
        @PathVariable("app") app: String,
        @RequestParam(name = "dryRun", defaultValue = "true") dryRun: Boolean,
    ): ResponseEntity<ReconcileResponse> {
        val command = ReconcileAppCommand(TenantId(tenant), AppName(app), dryRun)
        val who = authorize(user)
        val port = apps.ifAvailable ?: throw ProvisionerDisabledException()
        val report = gate.apply(dryRun) { port.reconcile(command) }
        audit(who, "${command.tenant}/${command.app}", report.dryRun, report.changed, report.failure?.code?.name)
        return respond(report)
    }

    @PostMapping("/reconcile")
    fun reconcileAll(
        @AuthenticationPrincipal user: OidcUser,
        @RequestParam(name = "dryRun", defaultValue = "true") dryRun: Boolean,
    ): ResponseEntity<ReconcileAllResponse> {
        val who = authorize(user)
        val port = all.ifAvailable ?: throw ProvisionerDisabledException()
        val report = gate.apply(dryRun) { port.reconcileAll(dryRun) }
        audit(
            who,
            "all",
            dryRun,
            report.reports.any { it.changed },
            if (report.failures.isEmpty()) null else "failures=${report.failures.size}",
        )
        return ResponseEntity
            .status(if (report.failures.isEmpty()) HttpStatus.OK else HttpStatus.UNPROCESSABLE_ENTITY)
            .body(ReconcileAllResponse.from(dryRun, report))
    }

    private fun authorize(user: OidcUser): String {
        guard.require(user, PLATFORM_RECONCILE, "trn:telos:$managementCluster:*:platform/tenants")
        return guard.principal(user).username
    }

    private fun audit(
        who: String,
        target: String,
        dryRun: Boolean,
        changed: Boolean,
        failure: String?,
    ) = log.info(
        "운영 대조 target={} dryRun={} changed={} failure={} user={} requestId={}",
        target,
        dryRun,
        changed,
        failure,
        who,
        TraceIds.current(),
    )

    private fun respond(report: ReconcileReport): ResponseEntity<ReconcileResponse> =
        ResponseEntity
            .status(if (report.succeeded) HttpStatus.OK else HttpStatus.UNPROCESSABLE_ENTITY)
            .body(ReconcileResponse.from(report))

    private companion object {
        val log = LoggerFactory.getLogger(PlatformReconcileController::class.java)
        const val PLATFORM_RECONCILE = "platform:Reconcile"
    }
}

package io.telos.portal.provisioner.adapter.reconcile.restIn

import io.telos.portal.common.web.TraceIds
import io.telos.portal.provisioner.ProvisionerAdminApiEnabled
import io.telos.portal.provisioner.application.port.inbound.reconcile.ReconcileAllInPort
import io.telos.portal.provisioner.application.port.inbound.reconcile.ReconcileAppCommand
import io.telos.portal.provisioner.application.port.inbound.reconcile.ReconcileAppInPort
import io.telos.portal.provisioner.application.port.inbound.reconcile.ReconcileTenantInPort
import io.telos.portal.provisioner.domain.model.AppName
import io.telos.portal.provisioner.domain.model.ReconcileReport
import io.telos.portal.provisioner.domain.model.TenantId
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/**
 * 관리 API. 두 실행이 쓴다.
 * - 로컬(5-4, make provision): 127.0.0.1 전용, 인증 없음. 포털 BFF 와 함께 켤 때는 닫히고 /api/platform 을 쓴다.
 * - 클러스터 안 프로비저너(계획 provisioner-in-cluster): BFF(portal-api)가 원격 어댑터로 부른다. 호출자는 보안 체인이 TokenReview 로 확인한다.
 *   사용자 인가는 BFF 가 이미 했고, 요청자(사용자 이름, BFF 요청 ID)는 헤더로 받아 감사 로그에 남긴다.
 * 기본은 드라이런이고 dryRun=false 일 때만 적용한다. 적용은 ReconcileGate(적용 잠금 Lease)를 거친다(다른 보유자면 409 + holder).
 * 대조 실패가 있으면 422 와 대조 결과 본문으로 답한다(작업 보고서라 problem+json 이 아니다, CLAUDE.md §5-1).
 * 요청 오류(식별자 형식)는 ProvisionerExceptionHandler 가 problem+json 으로 답한다.
 */
@RestController
@RequestMapping("/internal/provisioner")
@ProvisionerAdminApiEnabled
class ReconcileController(
    private val tenants: ReconcileTenantInPort,
    private val apps: ReconcileAppInPort,
    private val all: ReconcileAllInPort,
    private val gate: ReconcileGate,
) {
    @PostMapping("/tenants/{tenant}")
    fun tenant(
        @PathVariable tenant: String,
        @RequestParam(defaultValue = "true") dryRun: Boolean,
        @RequestHeader(name = REQUESTED_BY, required = false) requestedBy: String?,
        @RequestHeader(name = REQUEST_ID, required = false) requestId: String?,
    ): ResponseEntity<ReconcileResponse> {
        val id = TenantId(tenant)
        val report = gate.apply(dryRun) { tenants.reconcile(id, dryRun) }
        audit(id.value, report, requestedBy, requestId)
        return respond(report)
    }

    @PostMapping("/tenants/{tenant}/apps/{app}")
    fun app(
        @PathVariable tenant: String,
        @PathVariable app: String,
        @RequestParam(defaultValue = "true") dryRun: Boolean,
        @RequestHeader(name = REQUESTED_BY, required = false) requestedBy: String?,
        @RequestHeader(name = REQUEST_ID, required = false) requestId: String?,
    ): ResponseEntity<ReconcileResponse> {
        val command = ReconcileAppCommand(TenantId(tenant), AppName(app), dryRun)
        val report = gate.apply(dryRun) { apps.reconcile(command) }
        audit("${command.tenant}/${command.app}", report, requestedBy, requestId)
        return respond(report)
    }

    @PostMapping("/all")
    fun reconcileAll(
        @RequestParam(defaultValue = "true") dryRun: Boolean,
        @RequestHeader(name = REQUESTED_BY, required = false) requestedBy: String?,
        @RequestHeader(name = REQUEST_ID, required = false) requestId: String?,
    ): ResponseEntity<ReconcileAllResponse> {
        val report = gate.apply(dryRun) { all.reconcileAll(dryRun) }
        log.info(
            "내부 대조 target=all dryRun={} changed={} failures={} requestedBy={} requestId={} traceId={}",
            dryRun,
            report.reports.any { it.changed },
            report.failures.size,
            safe(requestedBy, USERNAME),
            safe(requestId, REQUEST_ID_FORMAT),
            TraceIds.current(),
        )
        return ResponseEntity
            .status(if (report.failures.isEmpty()) HttpStatus.OK else HttpStatus.UNPROCESSABLE_ENTITY)
            .body(ReconcileAllResponse.from(dryRun, report))
    }

    private fun respond(report: ReconcileReport): ResponseEntity<ReconcileResponse> =
        ResponseEntity
            .status(if (report.succeeded) HttpStatus.OK else HttpStatus.UNPROCESSABLE_ENTITY)
            .body(ReconcileResponse.from(report))

    private fun audit(
        target: String,
        report: ReconcileReport,
        requestedBy: String?,
        requestId: String?,
    ) = log.info(
        "내부 대조 target={} dryRun={} changed={} failure={} requestedBy={} requestId={} traceId={}",
        target,
        report.dryRun,
        report.changed,
        report.failure?.code,
        safe(requestedBy, USERNAME),
        safe(requestId, REQUEST_ID_FORMAT),
        TraceIds.current(),
    )

    /** 헤더 값은 로그에만 쓴다. 형식 밖이면(로그 주입) 버린다. 로컬 make provision 은 헤더가 없다 */
    private fun safe(
        value: String?,
        format: Regex,
    ): String = value?.takeIf { format.matches(it) } ?: "-"

    companion object {
        /** BFF 가 싣는 요청자 사용자 이름 (원격 어댑터와 같은 이름) */
        const val REQUESTED_BY = "X-Telos-Requested-By"

        /** BFF 요청 추적 ID (BFF 로그의 traceId 와 같은 값) */
        const val REQUEST_ID = "X-Telos-Request-Id"
        private val USERNAME = Regex("^[A-Za-z0-9][A-Za-z0-9_.@-]{0,63}$")
        private val REQUEST_ID_FORMAT = Regex("^[A-Za-z0-9-]{1,64}$")
        private val log = LoggerFactory.getLogger(ReconcileController::class.java)
    }
}

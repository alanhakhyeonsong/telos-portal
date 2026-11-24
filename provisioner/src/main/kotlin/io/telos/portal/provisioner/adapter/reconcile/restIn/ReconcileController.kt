package io.telos.portal.provisioner.adapter.reconcile.restIn

import io.telos.portal.provisioner.ProvisionerEnabled
import io.telos.portal.provisioner.application.port.inbound.reconcile.ReconcileAllInPort
import io.telos.portal.provisioner.application.port.inbound.reconcile.ReconcileAppCommand
import io.telos.portal.provisioner.application.port.inbound.reconcile.ReconcileAppInPort
import io.telos.portal.provisioner.application.port.inbound.reconcile.ReconcileTenantInPort
import io.telos.portal.provisioner.domain.exception.InvalidIdentifierException
import io.telos.portal.provisioner.domain.model.AppName
import io.telos.portal.provisioner.domain.model.ReconcileReport
import io.telos.portal.provisioner.domain.model.TenantId
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/**
 * 관리 API (5-4, 127.0.0.1 전용, 인증 없음 → 5-5 에서 OIDC). 기본은 드라이런이고 dryRun=false 일 때만 적용한다.
 * 실패가 있으면 422 로 돌려준다(대조 결과 본문은 같다).
 */
@RestController
@RequestMapping("/internal/provisioner")
@ProvisionerEnabled
class ReconcileController(
    private val tenants: ReconcileTenantInPort,
    private val apps: ReconcileAppInPort,
    private val all: ReconcileAllInPort,
) {
    @PostMapping("/tenants/{tenant}")
    fun tenant(
        @PathVariable tenant: String,
        @RequestParam(defaultValue = "true") dryRun: Boolean,
    ) = respond(tenants.reconcile(TenantId(tenant), dryRun))

    @PostMapping("/tenants/{tenant}/apps/{app}")
    fun app(
        @PathVariable tenant: String,
        @PathVariable app: String,
        @RequestParam(defaultValue = "true") dryRun: Boolean,
    ) = respond(apps.reconcile(ReconcileAppCommand(TenantId(tenant), AppName(app), dryRun)))

    @PostMapping("/all")
    fun reconcileAll(
        @RequestParam(defaultValue = "true") dryRun: Boolean,
    ): ResponseEntity<ReconcileAllResponse> {
        val report = all.reconcileAll(dryRun)
        return ResponseEntity
            .status(if (report.failures.isEmpty()) HttpStatus.OK else HttpStatus.UNPROCESSABLE_ENTITY)
            .body(ReconcileAllResponse.from(dryRun, report))
    }

    @ExceptionHandler(InvalidIdentifierException::class)
    fun invalid(e: InvalidIdentifierException) = ResponseEntity.badRequest().body(ErrorResponse(e.code.name, e.message))

    private fun respond(report: ReconcileReport): ResponseEntity<ReconcileResponse> =
        ResponseEntity
            .status(if (report.succeeded) HttpStatus.OK else HttpStatus.UNPROCESSABLE_ENTITY)
            .body(ReconcileResponse.from(report))
}

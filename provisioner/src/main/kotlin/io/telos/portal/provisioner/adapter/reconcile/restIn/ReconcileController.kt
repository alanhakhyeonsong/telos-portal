package io.telos.portal.provisioner.adapter.reconcile.restIn

import io.telos.portal.provisioner.application.port.inbound.ReconcileAllInPort
import io.telos.portal.provisioner.application.port.inbound.ReconcileAppInPort
import io.telos.portal.provisioner.application.port.inbound.ReconcileTenantInPort
import io.telos.portal.provisioner.domain.exception.InvalidIdentifierException
import io.telos.portal.provisioner.domain.model.AppName
import io.telos.portal.provisioner.domain.model.ReconcileAllReport
import io.telos.portal.provisioner.domain.model.ReconcileReport
import io.telos.portal.provisioner.domain.model.ReconcileTarget
import io.telos.portal.provisioner.domain.model.TenantId
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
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
@ConditionalOnProperty(prefix = "telos.provisioner", name = ["openbao-url"])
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
    ) = respond(apps.reconcile(TenantId(tenant), AppName(app), dryRun))

    @PostMapping("/all")
    fun reconcileAll(
        @RequestParam(defaultValue = "true") dryRun: Boolean,
    ): ResponseEntity<AllResponse> {
        val report: ReconcileAllReport = all.reconcileAll(dryRun)
        val body = AllResponse(dryRun, report.reports.map(::toResponse), report.failures.size)
        return ResponseEntity.status(if (report.failures.isEmpty()) HttpStatus.OK else HttpStatus.UNPROCESSABLE_ENTITY).body(body)
    }

    @ExceptionHandler(InvalidIdentifierException::class)
    fun invalid(e: InvalidIdentifierException) = ResponseEntity.badRequest().body(mapOf("code" to e.code.name, "message" to e.message))

    private fun respond(report: ReconcileReport): ResponseEntity<Response> =
        ResponseEntity.status(if (report.succeeded) HttpStatus.OK else HttpStatus.UNPROCESSABLE_ENTITY).body(toResponse(report))

    private fun toResponse(r: ReconcileReport) =
        Response(
            target =
                when (val t = r.target) {
                    is ReconcileTarget.Tenant -> t.tenant.value
                    is ReconcileTarget.App -> "${t.tenant.value}/${t.app.value}"
                },
            dryRun = r.dryRun,
            changed = r.changed,
            steps = r.steps.map { StepResponse(it.step.name, it.outcome.name, it.detail) },
            failure = r.failure?.let { FailureResponse(it.step.name, it.code.name, it.message) },
        )

    data class Response(
        val target: String,
        val dryRun: Boolean,
        val changed: Boolean,
        val steps: List<StepResponse>,
        val failure: FailureResponse?,
    )

    data class StepResponse(
        val step: String,
        val outcome: String,
        val detail: String?,
    )

    data class FailureResponse(
        val step: String,
        val code: String,
        val message: String,
    )

    data class AllResponse(
        val dryRun: Boolean,
        val reports: List<Response>,
        val failures: Int,
    )
}

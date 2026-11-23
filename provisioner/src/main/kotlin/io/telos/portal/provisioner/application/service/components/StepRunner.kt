package io.telos.portal.provisioner.application.service.components

import io.telos.portal.provisioner.domain.exception.DomainException
import io.telos.portal.provisioner.domain.exception.ProvisionerErrorCode
import io.telos.portal.provisioner.domain.model.ReconcileFailure
import io.telos.portal.provisioner.domain.model.ReconcileReport
import io.telos.portal.provisioner.domain.model.ReconcileStep
import io.telos.portal.provisioner.domain.model.ReconcileTarget
import io.telos.portal.provisioner.domain.model.StepResult

object StepRunner {
    /**
     * 단계를 차례로 돌리고, 실패하면 그 대상의 다음 단계로 가지 않는다. 이미 적용한 것은 되돌리지 않는다 (design.md §3.14.1).
     * 도메인 예외가 아닌 실패는 도구 API 실패로 본다. 도구 클라이언트 예외 메시지는 메서드·경로·상태만 담는다.
     */
    fun runSteps(
        target: ReconcileTarget,
        dryRun: Boolean,
        steps: List<Pair<ReconcileStep, () -> StepResult>>,
    ): ReconcileReport {
        val done = mutableListOf<StepResult>()
        for ((step, run) in steps) {
            try {
                done += run()
            } catch (e: DomainException) {
                return ReconcileReport(target, dryRun, done, ReconcileFailure(step, e.code, e.message ?: e.code.name))
            } catch (
                @Suppress("TooGenericExceptionCaught") e: RuntimeException,
            ) {
                val message = "${e.javaClass.simpleName}: ${e.message ?: ""}".take(MAX_MESSAGE)
                return ReconcileReport(target, dryRun, done, ReconcileFailure(step, ProvisionerErrorCode.TOOL_API_FAILED, message))
            }
        }
        return ReconcileReport(target, dryRun, done)
    }

    private const val MAX_MESSAGE = 300
}

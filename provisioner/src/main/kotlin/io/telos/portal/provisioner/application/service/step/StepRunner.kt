package io.telos.portal.provisioner.application.service.step

import io.telos.portal.common.http.ToolApiException
import io.telos.portal.provisioner.domain.exception.DomainException
import io.telos.portal.provisioner.domain.exception.ProvisionerErrorCode
import io.telos.portal.provisioner.domain.model.ReconcileFailure
import io.telos.portal.provisioner.domain.model.ReconcileReport
import io.telos.portal.provisioner.domain.model.ReconcileStep
import io.telos.portal.provisioner.domain.model.ReconcileTarget
import io.telos.portal.provisioner.domain.model.StepResult
import org.slf4j.LoggerFactory

object StepRunner {
    private val log = LoggerFactory.getLogger(StepRunner::class.java)

    /**
     * 단계를 차례로 돌리고, 실패하면 그 대상의 다음 단계로 가지 않는다. 이미 적용한 것은 되돌리지 않는다 (design.md §3.14.1).
     * 도메인 예외가 아닌 실패는 도구 API 실패로 본다. 보고서와 로그 모두 메서드·경로·상태와 예외 클래스 체인만 남기고
     * 서드파티 예외 메시지(도구 응답 본문, 비밀값이 섞일 수 있다)는 남기지 않는다 (CLAUDE.md §5)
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
                log.warn("대조 단계 실패 target={} step={} summary={} causes={}", target, step, summary(e), causes(e))
                return ReconcileReport(target, dryRun, done, ReconcileFailure(step, ProvisionerErrorCode.TOOL_API_FAILED, summary(e)))
            }
        }
        return ReconcileReport(target, dryRun, done)
    }

    /** 사용자에게 보이는 실패 요약. 도구 클라이언트 예외는 메서드·경로·HTTP 상태, 그 밖은 클래스 이름뿐이다 */
    internal fun summary(e: RuntimeException): String =
        when (e) {
            is ToolApiException -> "도구 API 실패: ${e.method} ${e.path} → HTTP ${e.status}"
            else -> "도구 API 실패: ${e.javaClass.simpleName} (상세는 프로비저너 로그)"
        }.take(MAX_MESSAGE)

    /** 원인 체인의 클래스 이름. 메시지는 넣지 않는다 */
    private fun causes(e: Throwable): String =
        generateSequence(e) { it.cause?.takeIf { c -> c !== it } }
            .take(MAX_CAUSES)
            .joinToString(" <- ") { it.javaClass.name }

    private const val MAX_MESSAGE = 300
    private const val MAX_CAUSES = 5
}

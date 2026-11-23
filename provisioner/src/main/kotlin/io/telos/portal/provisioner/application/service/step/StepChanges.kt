package io.telos.portal.provisioner.application.service.step

import io.telos.portal.provisioner.application.port.outbound.cluster.ApplyOutcome
import io.telos.portal.provisioner.domain.model.ReconcileOutcome
import io.telos.portal.provisioner.domain.model.ReconcileStep
import io.telos.portal.provisioner.domain.model.StepResult

/** 단계 안의 변경을 모아 단계 결과 하나로 만든다. 처음 만든 것이 있으면 CREATED, 바꾼 것이 있으면 UPDATED */
class StepChanges(
    private val step: ReconcileStep,
) {
    private val created = mutableListOf<String>()
    private val updated = mutableListOf<String>()

    fun created(what: String) = created.add(what)

    fun updated(what: String) = updated.add(what)

    fun record(
        what: String,
        outcome: ApplyOutcome,
    ) {
        when (outcome) {
            ApplyOutcome.CREATED -> created(what)
            ApplyOutcome.UPDATED -> updated(what)
            ApplyOutcome.UNCHANGED -> Unit
        }
    }

    fun result(note: String? = null): StepResult {
        val outcome =
            when {
                created.isNotEmpty() -> ReconcileOutcome.CREATED
                updated.isNotEmpty() -> ReconcileOutcome.UPDATED
                else -> ReconcileOutcome.UNCHANGED
            }
        val parts =
            listOfNotNull(
                created.takeIf { it.isNotEmpty() }?.joinToString(prefix = "생성: "),
                updated.takeIf { it.isNotEmpty() }?.joinToString(prefix = "변경: "),
                note,
            )
        return StepResult(step, outcome, parts.joinToString("; ").ifBlank { null })
    }
}

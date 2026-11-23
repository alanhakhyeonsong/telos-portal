package io.telos.portal.provisioner.application.service.components

import io.telos.portal.provisioner.application.port.outbound.ApplyOutcome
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

/** 클러스터 매니페스트 공통 */
object Manifests {
    const val MANAGED_BY = "telos.io/managed-by"
    const val MANAGER = "telos-provisioner"
    const val TENANT = "telos.io/tenant"

    fun meta(
        name: String,
        namespace: String?,
        labels: Map<String, String> = emptyMap(),
    ): Map<String, Any?> =
        buildMap {
            put("name", name)
            if (namespace != null) put("namespace", namespace)
            if (labels.isNotEmpty()) put("labels", labels)
        }

    /** 비밀값 이관과 같은 모양의 ExternalSecret (dataFrom extract 하나, Owner·Retain). 이름·키는 소비자 계약이라 바꾸지 않는다 */
    fun externalSecret(
        name: String,
        namespace: String,
        store: String,
        kvPath: String,
        secretType: String,
        targetLabels: Map<String, String>,
        refreshInterval: String,
    ): Map<String, Any?> =
        mapOf(
            "apiVersion" to "external-secrets.io/v1",
            "kind" to "ExternalSecret",
            "metadata" to meta(name, namespace, mapOf(MANAGED_BY to MANAGER)),
            "spec" to
                mapOf(
                    "refreshInterval" to refreshInterval,
                    "secretStoreRef" to mapOf("kind" to "ClusterSecretStore", "name" to store),
                    "target" to
                        mapOf(
                            "name" to name,
                            "creationPolicy" to "Owner",
                            "deletionPolicy" to "Retain",
                            "template" to
                                mapOf(
                                    "type" to secretType,
                                    "metadata" to mapOf("labels" to targetLabels + (MANAGED_BY to "external-secrets")),
                                ),
                        ),
                    "dataFrom" to listOf(mapOf("extract" to mapOf("key" to kvPath))),
                ),
        )
}

package io.telos.portal.common.argocd

import java.time.Instant

data class ArgoApplication(
    val name: String,
    val labels: Map<String, String>,
    val sources: List<ArgoSource>,
    /** Synced, OutOfSync, Unknown */
    val syncStatus: String?,
    /** sources 와 같은 순서 */
    val syncRevisions: List<String>,
    /** Healthy, Progressing, Degraded, Suspended, Missing, Unknown */
    val healthStatus: String?,
    /** 마지막 동기화 작업 단계: Running, Succeeded, Failed, Error, Terminating. 작업이 없었으면 null */
    val operationPhase: String?,
    val reconciledAt: Instant?,
)

data class ArgoSource(
    val repoUrl: String,
    /** 다른 소스가 값 파일을 참조할 때의 이름 (예: values) */
    val ref: String?,
)

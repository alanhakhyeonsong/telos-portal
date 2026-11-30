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
    /** 관리 대상 리소스(status.resources). 리소스 조회·액션의 이름·네임스페이스는 여기서만 얻는다 (ADR 0035) */
    val resources: List<ArgoResourceRef> = emptyList(),
)

/** Application 이 관리하는 리소스 하나(status.resources[]). 코어 그룹은 group 이 빈 문자열이다 */
data class ArgoResourceRef(
    val group: String,
    val version: String,
    val kind: String,
    val namespace: String,
    val name: String,
)

data class ArgoSource(
    val repoUrl: String,
    /** 다른 소스가 값 파일을 참조할 때의 이름 (예: values) */
    val ref: String?,
)

/** AppProject 요약: 허용 소스 저장소와 배포 대상 클러스터 이름(destinations[].name, 이름이 없는 대상은 뺀다) */
data class ArgoProject(
    val name: String,
    val sourceRepos: List<String>,
    val destinationNames: List<String>,
)

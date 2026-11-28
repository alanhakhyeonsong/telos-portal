package io.telos.portal.delivery.adapter.build.restIn

import io.telos.portal.delivery.application.port.inbound.build.BuildSourceResult
import io.telos.portal.delivery.application.port.inbound.build.BuildSummaryResult
import io.telos.portal.delivery.application.port.inbound.build.QueueStatusResult
import java.time.Instant

/** 빌드 목록 항목 (CLAUDE.md §5-1) */
data class BuildResponse(
    val number: Long,
    val sourceSha: String,
    /** SUCCESS, FAILURE, ABORTED. 진행 중이면 null */
    val result: String?,
    val startedAt: Instant,
    val finishedAt: Instant?,
) {
    companion object {
        fun from(r: BuildSummaryResult) = BuildResponse(r.number, r.sourceSha.value, r.result?.name, r.startedAt, r.finishedAt)
    }
}

/** 빌드 실행 접수. 상태는 Location 의 큐 상태 주소로 본다 */
data class BuildQueuedResponse(
    val queueId: Long,
)

data class QueueStatusResponse(
    /** WAITING, STARTED, CANCELLED */
    val state: String,
    /** STARTED 일 때 빌드 번호 */
    val buildNumber: Long?,
) {
    companion object {
        fun from(r: QueueStatusResult) = QueueStatusResponse(r.state.name, r.buildNumber)
    }
}

/** SSE log 이벤트 본문. 줄바꿈이 SSE 프레임을 깨지 않게 JSON 으로 싼다 */
data class LogEventResponse(
    val text: String,
)

/** SSE end 이벤트 본문 */
data class LogEndResponse(
    /** COMPLETED(빌드가 끝남), BYTE_LIMIT, TIME_LIMIT */
    val reason: String,
    /** 다음에 이어 받을 위치 (상한으로 끝났을 때 Last-Event-ID 로 쓴다) */
    val next: Long,
)

/** 빌드 출처 (앱 상세 > 빌드·배포 안내) */
data class BuildSourceResponse(
    /** 앱의 배포 브랜치 CI Job 이 있다 */
    val ownJob: Boolean,
    /** 자기 Job 이 없을 때 이미지를 함께 게시하는 같은 팀 앱 이름(예: portal-provisioner 는 portal-api). 모르면 null */
    val publishedBy: String?,
) {
    companion object {
        fun from(r: BuildSourceResult) = BuildSourceResponse(r.ownJob, r.publishedBy?.value)
    }
}

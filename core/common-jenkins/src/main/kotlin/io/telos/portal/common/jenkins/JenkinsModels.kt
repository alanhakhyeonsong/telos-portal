package io.telos.portal.common.jenkins

import java.time.Instant

data class JenkinsBuild(
    val number: Long,
    /** SUCCESS, FAILURE, ABORTED, UNSTABLE, NOT_BUILT. 진행 중이면 null */
    val result: String?,
    val inProgress: Boolean,
    val startedAt: Instant,
    /** 진행 중이면 0 */
    val durationMillis: Long,
    val artifacts: List<String>,
    val revisions: List<JenkinsRevision>,
)

/** Git 체크아웃 하나 (BuildData) */
data class JenkinsRevision(
    val sha: String,
    val remoteUrls: List<String>,
)

data class JenkinsQueueItem(
    val id: Long,
    val cancelled: Boolean,
    /** 빌드가 시작됐으면 그 번호 */
    val executableNumber: Long?,
    /** 큐에 넣은 Job 의 주소 (…/job/<tenant>/job/<app>/job/<branch>/). 큐 ID 는 Jenkins 전체 번호라 어느 Job 것인지 이것으로 확인한다 */
    val taskUrl: String = "",
)

/** 로그 조각. next 는 다음 읽기의 start, more 는 빌드가 아직 로그를 쓰고 있는지다 */
class JenkinsLogChunk(
    val text: String,
    val next: Long,
    val more: Boolean,
)

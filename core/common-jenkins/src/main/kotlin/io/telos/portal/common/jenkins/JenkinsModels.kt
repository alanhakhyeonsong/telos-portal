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

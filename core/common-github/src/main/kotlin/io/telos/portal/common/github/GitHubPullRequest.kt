package io.telos.portal.common.github

/** PR 요약. merged 는 병합된 PR 만 true (닫힌 PR 은 open=false, merged=false). head 는 PR 브랜치 이름(같은 저장소 브랜치) */
data class GitHubPullRequest(
    val number: Long,
    val url: String,
    val open: Boolean,
    val merged: Boolean,
    val head: String,
)

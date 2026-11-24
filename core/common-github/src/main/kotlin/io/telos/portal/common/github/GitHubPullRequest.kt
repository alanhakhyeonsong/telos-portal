package io.telos.portal.common.github

/** PR 요약. merged 는 병합된 PR 만 true (닫힌 PR 은 open=false, merged=false) */
data class GitHubPullRequest(
    val number: Long,
    val url: String,
    val open: Boolean,
    val merged: Boolean,
)

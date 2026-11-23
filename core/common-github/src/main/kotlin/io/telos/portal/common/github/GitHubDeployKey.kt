package io.telos.portal.common.github

data class GitHubDeployKey(
    val id: Long,
    val title: String,
    val key: String,
    val readOnly: Boolean,
)

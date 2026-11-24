package io.telos.portal.delivery.adapter.connect.restIn

import io.telos.portal.delivery.application.port.inbound.connect.ConnectResult
import io.telos.portal.delivery.application.port.inbound.connect.ConnectionStatus

data class ConnectResponse(
    val app: String,
    val branch: String,
    val pullRequestUrl: String,
) {
    companion object {
        fun from(r: ConnectResult) = ConnectResponse(r.app.value, r.branch, r.pullRequestUrl)
    }
}

/** state: PULL_REQUEST_OPEN, PULL_REQUEST_CLOSED, WAITING_RECONCILE, READY */
data class ConnectionResponse(
    val app: String,
    val state: String,
    val pullRequestUrl: String?,
    val environments: List<String>,
    val ciJob: Boolean,
) {
    companion object {
        fun from(s: ConnectionStatus) =
            ConnectionResponse(s.app.value, s.state.name, s.pullRequestUrl, s.environments.map { it.value }, s.ciJob)
    }
}

package io.telos.portal.runtime.application.port.inbound.logs

import io.telos.portal.runtime.domain.model.ContainerName
import io.telos.portal.runtime.domain.model.PodName
import io.telos.portal.runtime.domain.model.RuntimeScope

/** 로그 질의. tailLines 는 1~MAX_TAIL_LINES, follow 면 끊을 때까지 이어진다 */
data class PodLogQuery(
    val scope: RuntimeScope,
    val pod: PodName,
    val container: ContainerName?,
    val tailLines: Int,
    val follow: Boolean,
) {
    init {
        require(tailLines in 1..MAX_TAIL_LINES) { "tailLines 범위 밖이다: $tailLines" }
    }

    companion object {
        const val DEFAULT_TAIL_LINES = 200
        const val MAX_TAIL_LINES = 2000
    }
}

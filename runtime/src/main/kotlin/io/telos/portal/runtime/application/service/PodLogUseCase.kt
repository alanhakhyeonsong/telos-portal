package io.telos.portal.runtime.application.service

import io.telos.portal.runtime.RuntimeEnabled
import io.telos.portal.runtime.application.port.inbound.logs.PodLogInPort
import io.telos.portal.runtime.application.port.inbound.logs.PodLogQuery
import io.telos.portal.runtime.application.port.outbound.cluster.LogOptions
import io.telos.portal.runtime.application.port.outbound.cluster.LogStream
import io.telos.portal.runtime.application.port.outbound.cluster.RuntimeClusterOutPort
import io.telos.portal.runtime.domain.exception.PodNotFoundException
import org.springframework.stereotype.Service

/**
 * Pod 로그 (design.md §3.13.5: 줄 수·바이트 상한, 저장하지 않음). Pod 는 앱 네임스페이스 안에서만 찾는다.
 * 바이트 상한은 API 서버에 넘긴다(LIMIT_BYTES). 스트림의 시간·전송량 상한은 들어오는 어댑터가 건다
 */
@Service
@RuntimeEnabled
class PodLogUseCase(
    private val cluster: RuntimeClusterOutPort,
) : PodLogInPort {
    override fun open(query: PodLogQuery): LogStream =
        cluster.openLog(
            query.scope.environment,
            query.scope.namespace,
            query.pod,
            query.container,
            LogOptions(query.tailLines, LIMIT_BYTES, query.follow),
        ) ?: throw PodNotFoundException()

    private companion object {
        const val LIMIT_BYTES = 2 * 1024 * 1024
    }
}

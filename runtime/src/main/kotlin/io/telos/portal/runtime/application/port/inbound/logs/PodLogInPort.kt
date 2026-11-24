package io.telos.portal.runtime.application.port.inbound.logs

import io.telos.portal.runtime.application.port.outbound.cluster.LogStream

/** 런타임 로그 (design.md §3.13.5 runtime:ReadLogs). 로그는 저장하지 않는다. 인가(요청마다 감사)는 부르는 쪽이 먼저 한다 */
interface PodLogInPort {
    /** 앱 네임스페이스 Pod 의 로그를 연다. Pod 가 없으면 PodNotFoundException. 받은 쪽이 닫아야 한다 */
    fun open(query: PodLogQuery): LogStream
}

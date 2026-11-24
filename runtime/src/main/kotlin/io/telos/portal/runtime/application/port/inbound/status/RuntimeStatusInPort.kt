package io.telos.portal.runtime.application.port.inbound.status

import io.telos.portal.runtime.application.port.outbound.cluster.RuntimeSnapshot
import io.telos.portal.runtime.domain.model.RuntimeScope

/** 앱 상세 > 런타임 (design.md §3.13.5): 앱 네임스페이스의 Deployment·ReplicaSet·Pod·이벤트. 인가는 부르는 쪽이 먼저 한다 */
interface RuntimeStatusInPort {
    /** 환경 연결이 없으면 EnvironmentNotFoundException, 클러스터 호출 실패는 ToolApiFailedException */
    fun status(scope: RuntimeScope): RuntimeSnapshot
}

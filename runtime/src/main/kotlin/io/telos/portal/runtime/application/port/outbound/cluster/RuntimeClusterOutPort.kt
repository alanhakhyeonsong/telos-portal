package io.telos.portal.runtime.application.port.outbound.cluster

import io.telos.portal.runtime.domain.model.ContainerName
import io.telos.portal.runtime.domain.model.EnvironmentId
import io.telos.portal.runtime.domain.model.PodName

/**
 * 대상 클러스터(target-cluster 역할) 조회. 포털 런타임 조회 SA 로 읽는다. 쓰기 메서드는 없다 (design.md §3.11.4 클러스터 쓰기 권한 없음).
 * 환경의 클러스터 연결이 없으면 EnvironmentNotFoundException, API 호출이 실패하면 ToolApiFailedException
 */
interface RuntimeClusterOutPort {
    /** 네임스페이스의 Deployment·ReplicaSet·Pod·이벤트. 네임스페이스가 없으면 빈 목록들 */
    fun snapshot(
        environment: EnvironmentId,
        namespace: String,
    ): RuntimeSnapshot

    /** Pod 로그를 연다. Pod 가 없으면 null. 받은 쪽이 닫아야 한다 */
    fun openLog(
        environment: EnvironmentId,
        namespace: String,
        pod: PodName,
        container: ContainerName?,
        options: LogOptions,
    ): LogStream?
}

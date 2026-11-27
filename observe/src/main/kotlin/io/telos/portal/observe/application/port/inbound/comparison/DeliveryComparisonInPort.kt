package io.telos.portal.observe.application.port.inbound.comparison

/**
 * 배포 전후 비교 (계획 portal-observe-mgmt-delivery C-6). 배포 기록의 deployed_at 기준 전·후 구간의 골든 시그널·재시작·알림.
 * 인가(observe:ReadMetrics + deploy:Read)는 들어오는 어댑터가 먼저 한다
 */
interface DeliveryComparisonInPort {
    /** 기록이 없으면 DeliveryNotFoundException, 배포 시각이 없으면 NotDeployedException, 백엔드 실패는 ToolApiFailedException */
    fun compare(query: ComparisonQuery): ComparisonResult
}

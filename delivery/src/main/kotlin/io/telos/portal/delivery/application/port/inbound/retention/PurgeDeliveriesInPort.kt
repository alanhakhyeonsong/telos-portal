package io.telos.portal.delivery.application.port.inbound.retention

/**
 * 보관 기간이 지난 배포 기록을 지운다 (2026-11-24 사용자 결정: 1년). 앱·환경마다 최근 DEPLOYED 기록 몇 개는 기간과 관계없이 남긴다
 * (롤백 대상, design.md §3.11.3). 스케줄러가 하루 한 번 부른다
 */
interface PurgeDeliveriesInPort {
    /** 지운 기록 수 */
    fun purge(): Int
}

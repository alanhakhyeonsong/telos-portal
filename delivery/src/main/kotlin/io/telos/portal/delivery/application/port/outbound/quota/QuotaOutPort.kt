package io.telos.portal.delivery.application.port.outbound.quota

import io.telos.portal.delivery.domain.model.DeliveryScope

/**
 * 대상 클러스터 앱 네임스페이스(app-<tenant>-<app>)의 ResourceQuota 와 앱 워크로드 조회 (target-cluster 역할, 포털 런타임 조회 SA).
 * 블루그린 쿼터 경고에만 쓴다(PD-D7). 구현은 런타임 조회 클라이언트를 쓰는 조립 모듈 어댑터이고, 런타임 조회가 꺼져 있으면 빈이 없다
 */
interface QuotaOutPort {
    /** 범위 환경의 쿼터·워크로드. 그 환경의 조회 클러스터가 없으면 null. 클러스터 API 오류(권한 없음 403 포함)는 ToolApiException */
    fun capacity(scope: DeliveryScope): NamespaceCapacity?
}

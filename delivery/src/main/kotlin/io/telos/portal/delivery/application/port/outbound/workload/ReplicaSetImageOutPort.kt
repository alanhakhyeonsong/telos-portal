package io.telos.portal.delivery.application.port.outbound.workload

import io.telos.portal.delivery.domain.model.DeliveryScope

/**
 * 대상 클러스터 앱 네임스페이스(app-<tenant>-<app>)의 ReplicaSet 이미지 조회 (포털 런타임 조회 SA, replicasets get).
 * 점진 배포 진행 중 안정 버전 이미지에 쓴다(계획 portal-progressive-delivery-fixes L3). Argo CD 리소스 API 는 테넌트 AppProject
 * 허용 목록 밖의 자식 ReplicaSet 을 주지 않는다(2026-12-06 실측, 400 "not found as part of application").
 * 구현은 런타임 조회 클라이언트를 쓰는 조립 모듈 어댑터이고, 런타임 조회가 꺼져 있으면 빈이 없다
 */
interface ReplicaSetImageOutPort {
    /**
     * 범위 환경의 ReplicaSet name 의 첫 컨테이너 이미지. 조회 클러스터나 ReplicaSet 이 없으면 null.
     * 클러스터 API 오류(권한 없음 403 포함)는 ToolApiException
     */
    fun image(
        scope: DeliveryScope,
        replicaSet: String,
    ): String?
}

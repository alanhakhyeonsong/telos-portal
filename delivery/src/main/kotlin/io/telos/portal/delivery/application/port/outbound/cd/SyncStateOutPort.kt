package io.telos.portal.delivery.application.port.outbound.cd

import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.DeliveryScope
import io.telos.portal.delivery.domain.model.TenantId

/** GitOps 도구(gitops-cd 역할)의 앱 동기화 상태 조회. 포털 조회 계정으로 읽는다 (design.md §3.11.4) */
interface SyncStateOutPort {
    /** 테넌트 앱(팀·앱·환경 라벨이 있는 것)의 동기화 상태. 라벨·값 형식이 틀린 것은 빼고 준다. 배포 전(동기화 리비전 없음)인 것은 revision null 로 포함한다. 도구 호출이 실패하면 ToolApiException */
    fun applications(): List<AppSyncState>

    /** 이름으로 앱 하나. 없거나 권한 밖이거나 테넌트 앱 라벨·값 형식이 틀리면 null. 도구 호출이 실패하면 ToolApiException */
    fun application(name: String): AppSyncState?

    /** 범위(팀·앱·환경)의 앱. 없으면 null. 도구 호출이 실패하면 ToolApiException */
    fun application(scope: DeliveryScope): AppSyncState?

    /** 팀·앱의 모든 환경. 없으면 빈 목록. 도구 호출이 실패하면 ToolApiException. 기본은 전체 목록을 거른다(어댑터는 라벨로 좁혀 묻는다) */
    fun applications(
        tenant: TenantId,
        app: AppName,
    ): List<AppSyncState> = applications().filter { it.scope.tenant == tenant && it.scope.app == app }
}

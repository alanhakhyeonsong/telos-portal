package io.telos.portal.delivery.application.port.inbound.connect

import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.TenantId

/**
 * 저장소 연결 (design.md §3.11 사용자 기능, 5-5 계획서 E). 팀 GitOps 저장소에 apps/<app>/ 를 만드는 PR 을 열고,
 * 병합 뒤 프로비저너 앱 대조가 CI Job·소스 저장소 키·앱 네임스페이스를 만든다. 저장소 생성과 GitHub App 설치는 사람이 한다(ADR 0022)
 */
interface ConnectAppInPort {
    /**
     * 연결 PR 을 연다. 팀 GitOps 저장소가 없으면 GitOpsRepositoryMissingException, 팀에 없는 환경이면 ConnectRequestInvalidException,
     * 앱이 이미 있으면 AppAlreadyConnectedException, 연결 PR 이 열려 있으면 ConnectInProgressException
     */
    fun connect(command: ConnectCommand): ConnectResult

    /** 연결 진행 상태. 연결 요청도 앱도 없으면 ConnectionNotFoundException */
    fun connection(
        tenant: TenantId,
        app: AppName,
    ): ConnectionStatus
}

package io.telos.portal.delivery.application.port.inbound.build

import io.telos.portal.delivery.application.port.inbound.app.AppKey

/**
 * 앱의 빌드 출처 (앱 상세 > 빌드·배포 안내). 같은 팀 다른 앱의 빌드가 이미지를 함께 게시하는 앱(파이프라인 alsoPublish)은 자기 CI Job 이 없다.
 * 화면은 이 결과로 빌드 실행을 막고 게시한 앱을 안내한다. 인가는 부르는 쪽이 먼저 한다
 */
interface BuildSourceInPort {
    /**
     * 자기 배포 브랜치 Job 이 있으면 ownJob=true, publishedBy=null.
     * 없으면 CI 배포 환경에 배포된 값 파일 trace.buildId 로 게시한 앱을 찾는다. 아직 배포 전이거나 알 수 없으면 publishedBy=null.
     * 도구 호출이 실패하면 ToolApiFailedException(502, 실패한 도구의 역할 이름)
     */
    fun source(app: AppKey): BuildSourceResult
}

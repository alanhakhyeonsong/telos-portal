package io.telos.portal.delivery.application.port.inbound.rollback

/**
 * 롤백 (design.md §3.11.3, §3.13.5 deploy:Rollback). 이전 배포의 이미지 값 파일로 되돌리는 GitOps 변경을 만든다.
 * CI 자동 배포 환경(Alpha)은 기본 브랜치에 바로 커밋하고, 그 밖의 환경은 PR 을 만든다. 클러스터에는 쓰지 않는다(배포는 Git 으로만).
 * 인가는 부르는 쪽이 먼저 한다
 */
interface RollbackInPort {
    /**
     * 앱이 없으면 AppNotFoundException(404), 되돌릴 배포가 없으면 NoRollbackTargetException(409),
     * 그사이 값 파일이 바뀌었으면 RollbackConflictException(409), GitOps 저장소 호출 실패는 ToolApiFailedException(502)
     */
    fun rollback(command: RollbackCommand): RollbackResult
}

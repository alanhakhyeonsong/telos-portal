/**
 * CI 자동 배포 환경 (BE telos.portal.delivery.ci-environment 와 같은 값). 이 환경의 롤백은 바로 커밋이고, 그 밖은 PR 이다(§3.13.5 버튼 문구).
 * 실제 방식은 BE 가 정하고 응답(mode)으로 알려 준다. 이 값은 버튼 문구에만 쓴다
 */
export const CI_ENVIRONMENT = 'alpha'

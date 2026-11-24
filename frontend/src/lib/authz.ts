import type { Schemas } from '@/api/client'

/**
 * 화면 판정용 TRN (design.md §3.13.5). 빌드·이미지·저장소 연결은 Management(mgmt), 배포·런타임은 대상 클러스터(환경)다.
 * 판정 결과는 숨김·비활성에만 쓴다. 인가는 API 가 매 요청 다시 한다
 */
export const MANAGEMENT_CLUSTER = 'mgmt'

export const trn = {
  app: (cluster: string, team: string, app: string) => `trn:telos:${cluster}:${team}:app/${app}`,
  /** 팀에 새 앱을 연결할 수 있는지 (정책은 app/* 에 걸려 있어 이름 하나로 판정한다) */
  teamConnect: (team: string) => `trn:telos:${MANAGEMENT_CLUSTER}:${team}:app/connect-preview`,
  /** 팀 구성원 (정책 원본이 Management 의 포털에 있다) */
  teamMembers: (team: string) => `trn:telos:${MANAGEMENT_CLUSTER}:${team}:iam/members`,
  platform: () => `trn:telos:${MANAGEMENT_CLUSTER}:*:platform/tenants`,
}

export type Permissions = Schemas['PermissionsResponse']

export interface Access {
  allowed: boolean
  /** 비활성일 때 툴팁. 권한 사유와 상태 사유를 나눠 보인다 (§3.13.5) */
  reason?: string
}

export function check(permissions: Permissions | undefined, action: string, resource: string): Access {
  const entry = permissions?.resources.find((r) => r.resource === resource)
  if (!entry) return { allowed: false, reason: '권한을 확인하는 중이에요' }
  if (entry.allowed.includes(action)) return { allowed: true }
  return { allowed: false, reason: `팀 관리자에게 ${action} 권한을 요청하세요` }
}

/** 리소스에 액션 중 하나라도 허용되면 true (메뉴·탭 보임) */
export function any(permissions: Permissions | undefined, actions: string[], resource: string): boolean {
  const entry = permissions?.resources.find((r) => r.resource === resource)
  return Boolean(entry && actions.some((a) => entry.allowed.includes(a)))
}

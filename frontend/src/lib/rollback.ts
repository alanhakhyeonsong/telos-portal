import type { Schemas } from '@/api/client'

type Delivery = Schemas['DeliveryResponse']

/** Git 이 지금 배포보다 앞선 커밋을 가리키는 상태 (점진 배포 정지·중단) */
const GIT_AHEAD = new Set(['GITOPS_APPLIED', 'DEGRADED'])

/** 동기화 관찰 시각, 없으면 갱신 시각 (BE RollbackPlanner.observed). 문자열 정밀도가 달라 시각으로 비교한다 */
const observed = (d: Delivery) => Date.parse(d.sync?.observedAt ?? d.updatedAt)
const seen = (d: Delivery) => Date.parse(d.firstSeenAt)

export interface RollbackPlan {
  /** 지금 배포 중 = 동기화 관찰이 가장 최근인 DEPLOYED */
  current: Delivery | undefined
  /** 되돌릴 수 있는 기록 (최근 것부터) */
  candidates: Delivery[]
  /** 지정 없이 롤백할 때의 대상 */
  defaultTarget: Delivery | undefined
  /** 지금 배포보다 나중에 관찰된 GITOPS_APPLIED·DEGRADED 가 있어 지금 배포로 Git 을 되돌린다 */
  gitAhead: boolean
}

/**
 * 롤백 대상 고르기. BE RollbackPlanner 와 같은 규칙이다 (docs/api/delivery.md 롤백·점진 배포).
 * - 후보 = 지금 것이 아닌 DEPLOYED 중 GitOps 반영 리비전을 아는 것, 기본 대상은 지금 것보다 먼저 본 후보 중 가장 최근
 * - 단, 지금 것보다 나중에 관찰된 GITOPS_APPLIED·DEGRADED 기록(GitOps 리비전 있음)이 있으면 지금 것도 후보이고 기본 대상이다
 */
export function rollbackPlan(items: Delivery[]): RollbackPlan {
  const deployed = items.filter((d) => d.status === 'DEPLOYED')
  const current = deployed.reduce<Delivery | undefined>((best, d) => (!best || observed(d) > observed(best) ? d : best), undefined)
  if (!current) return { current, candidates: [], defaultTarget: undefined, gitAhead: false }
  const gitAhead = current.gitops !== null && items.some((d) => GIT_AHEAD.has(d.status) && d.gitops !== null && observed(d) > observed(current))
  const candidates = deployed
    .filter((d) => (gitAhead || d.commitSha !== current.commitSha) && d.gitops !== null)
    .sort((a, b) => seen(b) - seen(a))
  const defaultTarget = gitAhead ? current : candidates.find((d) => seen(d) < seen(current))
  return { current, candidates, defaultTarget, gitAhead }
}

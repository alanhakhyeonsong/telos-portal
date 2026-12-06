import type { Schemas } from '@/api/client'

type Delivery = Schemas['DeliveryResponse']

/** Git 이 지금 배포보다 앞선 커밋을 가리키는 상태 (점진 배포 정지·중단) */
const GIT_AHEAD = new Set(['GITOPS_APPLIED', 'DEGRADED'])

/**
 * 재동기화 대기: 이미 배포됐던 기록을 롤백 커밋이 다시 가리키는데 아직 정상이 아니다(점진 배포 정지·중단). 상태는 DEPLOYED 그대로다.
 * BE DeliveryRecord.resyncPending 과 같다 (lessons-log 2026-12-06)
 */
export const resyncPending = (d: Pick<Delivery, 'status' | 'sync'>) => d.status === 'DEPLOYED' && d.sync !== null && d.sync.healthStatus !== 'HEALTHY'

/** 배포 기록 하나의 키: 커밋 + 빌드 번호 (FX-D1, 같은 커밋 재빌드는 다른 기록). 빌드를 모르는 기록은 커밋마다 하나다 */
export const recordKey = (d: Pick<Delivery, 'commitSha' | 'build'>) => `${d.commitSha}#${d.build?.number ?? ''}`

/** 같은 배포 기록인가 (커밋과 빌드 번호가 모두 같다) */
export const sameRecord = (a: Pick<Delivery, 'commitSha' | 'build'> | null | undefined, b: Pick<Delivery, 'commitSha' | 'build'> | null | undefined) =>
  Boolean(a && b && recordKey(a) === recordKey(b))

/** 롤백·중단 응답이 가리키는 기록. 빌드 번호가 있으면 그 빌드, 없으면 그 커밋의 가장 최근 빌드(목록은 최근 것부터) */
export function findRecord(items: Delivery[], commitSha: string | null | undefined, buildNumber: number | null | undefined): Delivery | undefined {
  if (!commitSha) return undefined
  return items.find((d) => d.commitSha === commitSha && (buildNumber === null || buildNumber === undefined || d.build?.number === buildNumber))
}

/** 화면에 보일 기록 시각: 빌드 시작을 먼저, 없으면 처음 본 시각 (기록을 처음 본 시각은 같은 커밋 옛 기록이면 오래전일 수 있다) */
export const recordTime = (d: Delivery) => d.build?.startedAt ?? d.firstSeenAt

/** 동기화 관찰 시각, 없으면 갱신 시각 (BE RollbackPlanner.observed). 문자열 정밀도가 달라 시각으로 비교한다 */
const observed = (d: Delivery) => Date.parse(d.sync?.observedAt ?? d.updatedAt)
const seen = (d: Delivery) => Date.parse(d.firstSeenAt)

export interface RollbackPlan {
  /** 지금 배포 중 = 재동기화 대기가 아닌 DEPLOYED 중 동기화 관찰이 가장 최근인 것 */
  current: Delivery | undefined
  /** 되돌릴 수 있는 기록 (최근 것부터) */
  candidates: Delivery[]
  /** 지정 없이 롤백할 때의 대상 */
  defaultTarget: Delivery | undefined
  /** 지금 배포보다 나중에 관찰된 GITOPS_APPLIED·DEGRADED·재동기화 대기가 있어 지금 배포로 Git 을 되돌린다 */
  gitAhead: boolean
}

/**
 * 롤백 대상 고르기. BE RollbackPlanner 와 같은 규칙이다 (docs/api/delivery.md 롤백·점진 배포). 기록은 빌드 단위다(같은 커밋 재빌드도 따로)
 * - 후보 = 지금 것이 아닌 DEPLOYED 중 GitOps 반영 리비전을 아는 것, 기본 대상은 지금 것보다 먼저 본 후보 중 가장 최근
 * - 단, 지금 것보다 나중에 관찰된 Git 앞섬 기록(GITOPS_APPLIED·DEGRADED·재동기화 대기 DEPLOYED, GitOps 리비전 있음)이 있으면
 *   지금 것도 후보이고 기본 대상이다. 앞섬 기록 자체는 후보가 아니다(Git 이 이미 가리킨다)
 */
export function rollbackPlan(items: Delivery[]): RollbackPlan {
  const deployed = items.filter((d) => d.status === 'DEPLOYED')
  const latest = (list: Delivery[]) => list.reduce<Delivery | undefined>((best, d) => (!best || observed(d) > observed(best) ? d : best), undefined)
  const current = latest(deployed.filter((d) => !resyncPending(d))) ?? latest(deployed)
  if (!current) return { current, candidates: [], defaultTarget: undefined, gitAhead: false }
  const ahead =
    current.gitops === null
      ? []
      : items.filter((d) => (GIT_AHEAD.has(d.status) || resyncPending(d)) && d.gitops !== null && observed(d) > observed(current))
  const gitAhead = ahead.length > 0
  const candidates = deployed
    .filter((d) => (gitAhead || !sameRecord(d, current)) && !ahead.some((a) => sameRecord(a, d)) && d.gitops !== null)
    .sort((a, b) => seen(b) - seen(a))
  const defaultTarget = gitAhead ? current : candidates.find((d) => seen(d) < seen(current))
  return { current, candidates, defaultTarget, gitAhead }
}

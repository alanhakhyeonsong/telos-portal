import { describe, expect, it } from 'vitest'
import type { Schemas } from '@/api/client'
import { rollbackPlan } from './rollback'

type Delivery = Schemas['DeliveryResponse']

const at = (min: number) => new Date(Date.UTC(2026, 10, 30, 12, 0) + min * 60_000).toISOString()

/** 분 단위 시각으로 기록을 만든다. observed 가 없으면 sync 가 없다(갱신 시각 = seen) */
function record(c: string, status: string, seen: number, opts: { observed?: number; updated?: number; gitops?: boolean } = {}): Delivery {
  return {
    tenant: 't',
    app: 'web',
    environment: 'alpha',
    commitSha: c.repeat(40),
    status,
    build: null,
    image: null,
    gitops: opts.gitops === false ? null : { revision: 'e'.repeat(40), appliedAt: at(seen) },
    sync: opts.observed === undefined ? null : { revision: 'e'.repeat(40), syncStatus: 'SYNCED', healthStatus: 'HEALTHY', observedAt: at(opts.observed) },
    deployedAt: null,
    firstSeenAt: at(seen),
    updatedAt: at(opts.updated ?? opts.observed ?? seen),
    rollout: null,
  }
}

describe('rollbackPlan (BE RollbackPlanner 와 같은 규칙)', () => {
  it('보통: 지금 배포가 아닌 DEPLOYED 중 지금보다 먼저 본 가장 최근 것이 기본 대상이다', () => {
    const items = [record('d', 'BUILDING', 50), record('c', 'DEPLOYED', 40, { observed: 42 }), record('b', 'DEPLOYED', 20, { observed: 22 }), record('a', 'DEPLOYED', 0, { observed: 2 })]
    const plan = rollbackPlan(items)
    expect(plan.current?.commitSha).toBe('c'.repeat(40))
    expect(plan.gitAhead).toBe(false)
    expect(plan.defaultTarget?.commitSha).toBe('b'.repeat(40))
    expect(plan.candidates.map((d) => d.commitSha[0])).toEqual(['b', 'a'])
  })

  it('지금 배포보다 나중에 관찰된 GITOPS_APPLIED 가 있으면(카나리 정지) 지금 배포가 후보이자 기본 대상이다', () => {
    const items = [record('d', 'GITOPS_APPLIED', 50, { updated: 51 }), record('c', 'DEPLOYED', 40, { observed: 42 }), record('a', 'DEPLOYED', 0, { observed: 2 })]
    const plan = rollbackPlan(items)
    expect(plan.gitAhead).toBe(true)
    expect(plan.defaultTarget?.commitSha).toBe('c'.repeat(40))
    expect(plan.candidates.map((d) => d.commitSha[0])).toEqual(['c', 'a'])
  })

  it('중단 뒤 DEGRADED 로 관찰돼도 지금 배포가 기본 대상이다', () => {
    const items = [record('d', 'DEGRADED', 50, { observed: 55 }), record('c', 'DEPLOYED', 40, { observed: 42 }), record('a', 'DEPLOYED', 0, { observed: 2 })]
    expect(rollbackPlan(items).defaultTarget?.commitSha).toBe('c'.repeat(40))
  })

  it('앞선 기록이 지금 배포보다 먼저 관찰됐거나 GitOps 리비전이 없으면 옛 규칙 그대로다', () => {
    const older = [record('d', 'DEGRADED', 10, { observed: 12 }), record('c', 'DEPLOYED', 40, { observed: 42 }), record('a', 'DEPLOYED', 0, { observed: 2 })]
    expect(rollbackPlan(older).gitAhead).toBe(false)
    expect(rollbackPlan(older).defaultTarget?.commitSha).toBe('a'.repeat(40))
    const noGitops = [record('d', 'GITOPS_APPLIED', 50, { gitops: false }), record('c', 'DEPLOYED', 40, { observed: 42 }), record('a', 'DEPLOYED', 0, { observed: 2 })]
    expect(rollbackPlan(noGitops).gitAhead).toBe(false)
  })

  it('경계: 관찰 시각이 같으면 앞선 것으로 보지 않는다', () => {
    const items = [record('d', 'GITOPS_APPLIED', 50, { updated: 42 }), record('c', 'DEPLOYED', 40, { observed: 42 }), record('a', 'DEPLOYED', 0, { observed: 2 })]
    expect(rollbackPlan(items).gitAhead).toBe(false)
  })

  it('지금 배포가 없거나 이전 배포가 없으면 기본 대상이 없다', () => {
    expect(rollbackPlan([record('d', 'GITOPS_APPLIED', 50)]).defaultTarget).toBeUndefined()
    expect(rollbackPlan([]).current).toBeUndefined()
    const single = rollbackPlan([record('c', 'DEPLOYED', 40, { observed: 42 })])
    expect(single.current?.commitSha).toBe('c'.repeat(40))
    expect(single.defaultTarget).toBeUndefined()
    expect(single.candidates).toEqual([])
  })

  it('정밀도가 다른 시각 문자열도 시각으로 비교한다', () => {
    const c = record('c', 'DEPLOYED', 40, { observed: 42 })
    const d = { ...record('d', 'GITOPS_APPLIED', 50), updatedAt: c.sync!.observedAt.replace('.000Z', '.5Z') }
    expect(rollbackPlan([d, c, record('a', 'DEPLOYED', 0, { observed: 2 })]).gitAhead).toBe(true)
  })
})

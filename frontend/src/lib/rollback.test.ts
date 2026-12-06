import { describe, expect, it } from 'vitest'
import type { Schemas } from '@/api/client'
import { findRecord, recordKey, recordTime, resyncPending, rollbackPlan, sameRecord } from './rollback'

type Delivery = Schemas['DeliveryResponse']

const at = (min: number) => new Date(Date.UTC(2026, 10, 30, 12, 0) + min * 60_000).toISOString()

/** 분 단위 시각으로 기록을 만든다. observed 가 없으면 sync 가 없다(갱신 시각 = seen) */
function record(c: string, status: string, seen: number, opts: { observed?: number; updated?: number; gitops?: boolean; build?: number; health?: string } = {}): Delivery {
  return {
    tenant: 't',
    app: 'web',
    environment: 'alpha',
    commitSha: c.repeat(40),
    status,
    build: opts.build === undefined ? null : { number: opts.build, result: 'SUCCESS', startedAt: at(seen), finishedAt: null },
    image: null,
    gitops: opts.gitops === false ? null : { revision: 'e'.repeat(40), appliedAt: at(seen) },
    sync: opts.observed === undefined ? null : { revision: 'e'.repeat(40), syncStatus: 'SYNCED', healthStatus: opts.health ?? 'HEALTHY', observedAt: at(opts.observed) },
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

describe('배포 기록은 빌드 단위다 (FX-D1, 같은 커밋 재빌드)', () => {
  it('같은 커밋의 다른 빌드는 다른 기록이다', () => {
    const b15 = record('f', 'DEPLOYED', 0, { build: 15 })
    const b16 = record('f', 'DEPLOYED', 10, { build: 16 })
    expect(sameRecord(b15, b16)).toBe(false)
    expect(sameRecord(b16, { ...b16 })).toBe(true)
    expect(recordKey(b15)).not.toBe(recordKey(b16))
    expect(recordKey(record('f', 'DEPLOYED', 0))).toBe(`${'f'.repeat(40)}#`)
    expect(sameRecord(undefined, b16)).toBe(false)
  })

  it('블루그린 중단(같은 커밋 #17 DEGRADED) 뒤 기본 대상은 운영 중인 #16 이다 (I2 재현)', () => {
    const items = [
      record('f', 'DEGRADED', 30, { observed: 31, build: 17 }),
      record('f', 'DEPLOYED', 20, { observed: 21, build: 16 }),
      record('f', 'DEPLOYED', 10, { observed: 11, build: 15 }),
      record('7', 'DEPLOYED', 0, { observed: 1, build: 12 }),
    ]
    const plan = rollbackPlan(items)
    expect(plan.current?.build?.number).toBe(16)
    expect(plan.gitAhead).toBe(true)
    expect(plan.defaultTarget?.build?.number).toBe(16)
  })

  it('이전 빌드로 되돌린 커밋이 정지·중단되면(재동기화 대기) 지금 배포가 기본 대상이고 되돌린 빌드는 후보가 아니다 (lessons-log 2026-12-06)', () => {
    for (const health of ['SUSPENDED', 'DEGRADED']) {
      const items = [record('8', 'DEPLOYED', 20, { observed: 21, build: 18 }), record('7', 'DEPLOYED', 10, { observed: 40, build: 17, health })]
      expect(resyncPending(items[1]!)).toBe(true)
      const plan = rollbackPlan(items)
      expect(plan.current?.build?.number).toBe(18)
      expect(plan.gitAhead).toBe(true)
      expect(plan.defaultTarget?.build?.number).toBe(18)
      expect(plan.candidates.map((d) => d.build?.number)).toEqual([18])
    }
  })

  it('모든 DEPLOYED 가 재동기화 대기면 그중 가장 최근이 지금 배포이고 앞섬은 없다 (BE 와 같은 대체 경로)', () => {
    const items = [record('8', 'DEPLOYED', 20, { observed: 50, build: 18, health: 'SUSPENDED' }), record('7', 'DEPLOYED', 10, { observed: 40, build: 17, health: 'DEGRADED' })]
    const plan = rollbackPlan(items)
    expect(plan.current?.build?.number).toBe(18)
    expect(plan.gitAhead).toBe(false)
    expect(plan.defaultTarget?.build?.number).toBe(17)
  })

  it('되돌린 지금 배포가 다시 동기화되면 재동기화 대기였던 빌드는 다시 이전 후보다', () => {
    const items = [record('8', 'DEPLOYED', 20, { observed: 50, build: 18 }), record('7', 'DEPLOYED', 10, { observed: 40, build: 17, health: 'DEGRADED' })]
    const plan = rollbackPlan(items)
    expect(plan.current?.build?.number).toBe(18)
    expect(plan.gitAhead).toBe(false)
    expect(plan.defaultTarget?.build?.number).toBe(17)
  })

  it('Git 이 앞서지 않으면 같은 커밋의 앞 빌드도 후보이고 기본 대상이다', () => {
    const items = [record('f', 'DEPLOYED', 20, { observed: 21, build: 16 }), record('f', 'DEPLOYED', 10, { observed: 11, build: 15 })]
    const plan = rollbackPlan(items)
    expect(plan.candidates.map((d) => d.build?.number)).toEqual([15])
    expect(plan.defaultTarget?.build?.number).toBe(15)
  })

  it('응답의 커밋·빌드로 기록을 찾는다. 빌드가 없으면 그 커밋의 가장 최근 기록', () => {
    const items = [record('f', 'DEPLOYED', 20, { build: 16 }), record('f', 'DEPLOYED', 10, { build: 15 })]
    expect(findRecord(items, 'f'.repeat(40), 15)?.build?.number).toBe(15)
    expect(findRecord(items, 'f'.repeat(40), null)?.build?.number).toBe(16)
    expect(findRecord(items, 'f'.repeat(40), 99)).toBeUndefined()
    expect(findRecord(items, null, 15)).toBeUndefined()
  })

  it('기록 시각은 빌드 시작을 먼저 보인다', () => {
    const built = { ...record('f', 'DEPLOYED', 0, { build: 16 }), build: { number: 16, result: null, startedAt: at(50), finishedAt: null } }
    expect(recordTime(built)).toBe(at(50))
    expect(recordTime(record('f', 'DEPLOYED', 3))).toBe(at(3))
  })
})

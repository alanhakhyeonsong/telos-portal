import { describe, expect, it } from 'vitest'
import { AWAITING_FIRST_DEPLOY, deliveryView, environmentView } from './status'

describe('environmentView', () => {
  it('배포 전(첫 빌드 전) 환경은 동기화·건강 상태와 상관없이 배포 전이다', () => {
    expect(environmentView('UNKNOWN', 'HEALTHY', true)).toEqual(AWAITING_FIRST_DEPLOY)
    expect(environmentView('OUT_OF_SYNC', 'DEGRADED', true)).toEqual(AWAITING_FIRST_DEPLOY)
  })

  it('배포된 환경은 건강 상태를 우선하고 동기화가 밀리면 경고다', () => {
    expect(environmentView('SYNCED', 'HEALTHY', false).label).toBe('정상')
    expect(environmentView('OUT_OF_SYNC', 'HEALTHY').label).toBe('변경 대기')
    expect(environmentView('SYNCED', 'DEGRADED').tone).toBe('danger')
  })
})

describe('deliveryView (재동기화 대기, lessons-log 2026-12-06)', () => {
  const sync = (healthStatus: string) => ({ revision: 'e'.repeat(40), syncStatus: 'SYNCED', healthStatus, observedAt: '2026-12-06T12:00:00Z' })
  it('정상 DEPLOYED 와 sync 없는 기록은 상태 그대로다', () => {
    expect(deliveryView({ status: 'DEPLOYED', sync: sync('HEALTHY') }).label).toBe('배포됨')
    expect(deliveryView({ status: 'GITOPS_APPLIED', sync: null }).label).toBe('배포 중')
  })
  it('재동기화 대기는 정지·진행이면 되돌리는 중, 중단이면 경고다', () => {
    expect(deliveryView({ status: 'DEPLOYED', sync: sync('SUSPENDED') })).toEqual({ label: '되돌리는 중', tone: 'info', live: true })
    expect(deliveryView({ status: 'DEPLOYED', sync: sync('PROGRESSING') }).label).toBe('되돌리는 중')
    expect(deliveryView({ status: 'DEPLOYED', sync: sync('DEGRADED') })).toEqual({ label: '되돌리기 중단', tone: 'warning' })
  })
  it('DEPLOYED 가 아니면 건강 상태와 관계없이 상태 그대로다', () => {
    expect(deliveryView({ status: 'DEGRADED', sync: sync('DEGRADED') }).label).toBe('비정상')
  })
})

import { describe, expect, it } from 'vitest'
import { AWAITING_FIRST_DEPLOY, environmentView } from './status'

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

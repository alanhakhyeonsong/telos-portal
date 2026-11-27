import { describe, expect, it } from 'vitest'
import { check, trn } from './authz'

describe('화면 판정 TRN (ADR 0031)', () => {
  const stages = { 'mgmt-kr1': 'mgmt', 'alpha-kr1': 'alpha' }

  it('경로의 환경(CLUSTER_ID)을 논리 환경으로 바꾼다', () => {
    expect(trn.envApp(stages, 'alpha-kr1', 'team-a', 'web')).toBe('trn:telos:alpha:team-a:app/web')
  })

  it('대응표에 없거나 아직 받지 못했으면 빈 값이고, 판정은 허용되지 않는다', () => {
    expect(trn.envApp(stages, 'beta-kr1', 'team-a', 'web')).toBe('')
    expect(trn.envApp(undefined, 'alpha-kr1', 'team-a', 'web')).toBe('')
    expect(trn.envApp(stages, 'toString', 'team-a', 'web')).toBe('')
    expect(check({ subject: 's', teams: [], policyRevision: null, ttlSeconds: 60, products: {}, resources: [] }, 'deploy:Read', '').allowed).toBe(false)
  })

  it('Management 리소스는 클러스터 ID 와 관계없이 mgmt 다', () => {
    expect(trn.managementApp('team-a', 'web')).toBe('trn:telos:mgmt:team-a:app/web')
    expect(trn.teamConnect('team-a')).toBe('trn:telos:mgmt:team-a:app/connect-preview')
    expect(trn.platform()).toBe('trn:telos:mgmt:*:platform/tenants')
    expect(trn.teamMembers('team-a')).toBe('trn:telos:mgmt:team-a:iam/members')
  })
})

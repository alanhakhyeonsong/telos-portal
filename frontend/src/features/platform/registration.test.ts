import { describe, expect, it } from 'vitest'
import { ApiError } from '@/api/errors'
import { registrationStepStatus, tenantState } from '@/lib/status'
import { gitopsRepositoryName, registrationRejection, serverFieldErrors, teamAdminError, tenantIdError, validateRegistration, type RegistrationForm } from './registration'

const valid: RegistrationForm = {
  id: 'team-order',
  displayName: '주문 팀',
  quotaPreset: 'small',
  targetClusters: ['alpha-kr1'],
  gitopsRepository: true,
  teamAdmins: ['kim'],
  reason: '주문 서비스 이관',
}

describe('팀 ID', () => {
  it('소문자로 시작하고 42자까지', () => {
    expect(tenantIdError('team-order', 42)).toBeUndefined()
    expect(tenantIdError('a', 42)).toBeUndefined()
    expect(tenantIdError('a'.repeat(42), 42)).toBeUndefined()
    expect(tenantIdError('a'.repeat(43), 42)).toMatch('42자')
  })
  it('형식 위반', () => {
    expect(tenantIdError('', 42)).toBeDefined()
    expect(tenantIdError('1team', 42)).toBeDefined()
    expect(tenantIdError('Team', 42)).toBeDefined()
    expect(tenantIdError('team-', 42)).toBeDefined()
    expect(tenantIdError('team_a', 42)).toBeDefined()
  })
  it('예약어와 telos- 접두는 거부한다', () => {
    expect(tenantIdError('platform', 42)).toMatch('platform')
    expect(tenantIdError('telos-x', 42)).toMatch('telos-')
    expect(tenantIdError('platform-a', 42)).toBeUndefined()
  })
  it('저장소 이름은 telos-gitops-<id> 로 고정이다', () => {
    expect(gitopsRepositoryName('team-order')).toBe('telos-gitops-team-order')
  })
})

describe('team-admin', () => {
  it('Keycloak 사용자 이름 형식', () => {
    expect(teamAdminError('kim')).toBeUndefined()
    expect(teamAdminError('kim.lee@corp')).toBeUndefined()
    expect(teamAdminError('a'.repeat(64))).toBeUndefined()
    expect(teamAdminError('a'.repeat(65))).toBeDefined()
    expect(teamAdminError('_kim')).toBeDefined()
    expect(teamAdminError('Kim')).toBeDefined()
    expect(teamAdminError('')).toBeDefined()
  })
})

describe('등록 입력 검사', () => {
  it('맞는 입력은 오류가 없다', () => {
    expect(validateRegistration(valid, 42, ['small', 'medium'])).toEqual({})
  })
  it('대상 클러스터는 비어도 된다 (프로필 전체)', () => {
    expect(validateRegistration({ ...valid, targetClusters: [] }, 42, ['small'])).toEqual({})
  })
  it('필드마다 오류를 BE 와 같은 경로로 모은다', () => {
    const errors = validateRegistration({ ...valid, id: '', displayName: ' ', quotaPreset: 'huge', teamAdmins: ['kim', 'Bad!'], reason: '' }, 42, ['small'])
    expect(Object.keys(errors).sort()).toEqual(['displayName', 'id', 'quotaPreset', 'reason', 'teamAdmins[1]'])
  })
  it('team-admin 은 1~5명, 중복 없이', () => {
    expect(validateRegistration({ ...valid, teamAdmins: [] }, 42, ['small']).teamAdmins).toBeDefined()
    expect(validateRegistration({ ...valid, teamAdmins: ['a', 'b', 'c', 'd', 'e'] }, 42, ['small'])).toEqual({})
    expect(validateRegistration({ ...valid, teamAdmins: ['a', 'b', 'c', 'd', 'e', 'f'] }, 42, ['small']).teamAdmins).toMatch('5명')
    expect(validateRegistration({ ...valid, teamAdmins: ['a', 'a'] }, 42, ['small']).teamAdmins).toMatch('두 번')
  })
  it('표시 이름 64자, 줄바꿈 금지', () => {
    expect(validateRegistration({ ...valid, displayName: '가'.repeat(64) }, 42, ['small'])).toEqual({})
    expect(validateRegistration({ ...valid, displayName: '가'.repeat(65) }, 42, ['small']).displayName).toBeDefined()
    expect(validateRegistration({ ...valid, displayName: '주문\n팀' }, 42, ['small']).displayName).toBeDefined()
  })
  it('사유는 여러 줄을 받고 500자까지', () => {
    expect(validateRegistration({ ...valid, reason: '첫 줄\n둘째 줄' }, 42, ['small'])).toEqual({})
    expect(validateRegistration({ ...valid, reason: 'a'.repeat(501) }, 42, ['small']).reason).toMatch('500자')
  })
})

describe('서버 오류 해석', () => {
  it('400 VALIDATION_FAILED 의 errors 를 필드별로 바꾼다', () => {
    const error = new ApiError(400, 'VALIDATION_FAILED', '입력 값이 규칙에 맞지 않습니다', 't', {
      errors: [
        { field: 'id', message: '팀 ID 는 필수입니다' },
        { field: 'teamAdmins[0]', message: 'Keycloak 사용자 이름 형식이 아닙니다' },
        { field: 'id', message: '두 번째 문장' },
        { field: 1, message: '형식이 아닌 항목' },
      ],
    })
    expect(serverFieldErrors(error)).toEqual({ id: '팀 ID 는 필수입니다', 'teamAdmins[0]': 'Keycloak 사용자 이름 형식이 아닙니다' })
    expect(registrationRejection(error)).toBeNull()
  })
  it('다른 오류는 필드 오류가 아니다', () => {
    expect(serverFieldErrors(new ApiError(409, 'TENANT_EXISTS', '이미 등록된 팀입니다'))).toEqual({})
    expect(serverFieldErrors(new Error('x'))).toEqual({})
  })
  it('409 확장 필드(PR 주소, 겹치는 팀)를 꺼낸다', () => {
    const progress = registrationRejection(new ApiError(409, 'REGISTRATION_IN_PROGRESS', '열려 있음', 't', { pullRequestUrl: 'https://github.com/o/telos-gitops/pull/12' }))
    expect(progress).toMatchObject({ title: '이 팀의 등록 PR 이 이미 열려 있어요', pullRequestUrl: 'https://github.com/o/telos-gitops/pull/12' })
    const conflict = registrationRejection(new ApiError(409, 'TENANT_ID_CONFLICT', '겹침', 't', { conflictingTenant: 'team-order-api' }))
    expect(conflict?.conflictingTenant).toBe('team-order-api')
    expect(registrationRejection(new ApiError(503, 'CATALOG_WRITE_UNAVAILABLE', '설치 없음'))?.title).toBe('지금은 등록 PR 을 열 수 없어요')
    expect(registrationRejection(new ApiError(500, 'INTERNAL_ERROR', '오류'))?.title).toBe('등록하지 못했어요')
  })
})

describe('상태 문구', () => {
  it('목록 행 상태와 단계 상태, 모르는 값은 원문', () => {
    expect(tenantState('REGISTERING').label).toBe('등록 중')
    expect(tenantState('PREPARING').label).toBe('준비 중')
    expect(tenantState('READY').label).toBe('운영')
    expect(tenantState('NEW_STATE').label).toBe('NEW_STATE')
    for (const s of ['DONE', 'WAITING', 'ACTION_REQUIRED', 'FAILED', 'PENDING', 'NOT_APPLICABLE', 'UNKNOWN', 'MANUAL']) {
      expect(registrationStepStatus(s).label).not.toBe(s)
    }
  })
})

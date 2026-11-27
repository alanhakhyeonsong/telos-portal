import { ApiError } from '@/api/errors'

/**
 * 팀 등록 입력 검사 (ADR 0032, 계획 portal-tenant-registration). BE TenantRegistration·TenantIdRules 와 같은 규칙을 화면에서 먼저 알려 준다.
 * 최종 판정은 BE 다(400 VALIDATION_FAILED, 409 TENANT_ID_RESERVED 등). 길이 상한은 options.idMaxLength 를 쓴다
 */
export const TEAM_ADMINS_MAX = 5
export const DISPLAY_NAME_MAX = 64
export const REASON_MAX = 500
const ID_PATTERN = /^[a-z]([-a-z0-9]*[a-z0-9])?$/
const USERNAME = /^[a-z0-9][a-z0-9_.@-]{0,63}$/
const RESERVED_ID = 'platform'
const PLATFORM_PREFIX = 'telos-'
const GITOPS_REPOSITORY_PREFIX = 'telos-gitops-'
// 표시 이름은 한 줄이다. 사유는 줄바꿈만 받는다 (BE \p{Cntrl} 과 같은 범위)
// eslint-disable-next-line no-control-regex
const CONTROL = /[\u0000-\u001f\u007f]/
// eslint-disable-next-line no-control-regex
const REASON_CONTROL = /[\u0000-\u0009\u000b-\u001f\u007f]/

export interface RegistrationForm {
  id: string
  displayName: string
  quotaPreset: string
  targetClusters: string[]
  gitopsRepository: boolean
  teamAdmins: string[]
  reason: string
}

/** 필드 경로(BE 와 같은 표기: id, teamAdmins[1]) → 문장 */
export type FieldErrors = Record<string, string>

export function tenantIdError(id: string, maxLength: number): string | undefined {
  if (!id) return '팀 ID 를 입력해 주세요'
  if (id.length > maxLength) return `${maxLength}자 이하로 정해 주세요 (지금 ${id.length}자)`
  if (!ID_PATTERN.test(id)) return '영문 소문자로 시작하고 소문자·숫자·하이픈(-)만 쓰며, 하이픈으로 끝날 수 없어요'
  if (id === RESERVED_ID || id.startsWith(PLATFORM_PREFIX)) return 'platform 과 telos- 로 시작하는 이름은 플랫폼이 써서 쓸 수 없어요'
  return undefined
}

export function teamAdminError(username: string): string | undefined {
  if (!username) return '사용자 이름을 입력해 주세요'
  if (!USERNAME.test(username)) return 'Keycloak 사용자 이름 형식이 아니에요 (영문 소문자·숫자로 시작, 소문자·숫자·_ . @ - 64자까지)'
  return undefined
}

/** 저장소를 쓰면 이름이 고정이다 (ADR 0002). 소유자는 서버가 카탈로그 저장소 소유자로 붙인다 */
export const gitopsRepositoryName = (id: string) => `${GITOPS_REPOSITORY_PREFIX}${id}`

/** 화면에서 먼저 보는 검사. 위반이 없으면 빈 객체다. 사유는 BE 에서는 비어도 되지만 화면은 감사 기록을 위해 받는다 */
export function validateRegistration(form: RegistrationForm, idMaxLength: number, presets: string[]): FieldErrors {
  const errors: FieldErrors = {}
  const idError = tenantIdError(form.id, idMaxLength)
  if (idError) errors.id = idError

  const name = form.displayName.trim()
  if (!name) errors.displayName = '표시 이름을 입력해 주세요'
  else if ([...name].length > DISPLAY_NAME_MAX) errors.displayName = `${DISPLAY_NAME_MAX}자 이하로 정해 주세요`
  else if (CONTROL.test(name)) errors.displayName = '줄바꿈이나 제어 문자를 쓸 수 없어요'

  if (!presets.includes(form.quotaPreset)) errors.quotaPreset = '빌드 쿼터를 골라 주세요'

  const admins = form.teamAdmins
  if (admins.length === 0) errors.teamAdmins = '첫 team-admin 을 1명 이상 넣어 주세요'
  else if (admins.length > TEAM_ADMINS_MAX) errors.teamAdmins = `첫 team-admin 은 ${TEAM_ADMINS_MAX}명까지예요`
  admins.forEach((a, i) => {
    const e = teamAdminError(a)
    if (e) errors[`teamAdmins[${i}]`] = e
  })
  if (!errors.teamAdmins && new Set(admins).size !== admins.length) errors.teamAdmins = '같은 사용자를 두 번 넣을 수 없어요'

  const reason = form.reason.trim()
  if (!reason) errors.reason = '등록 사유를 적어 주세요. PR 본문과 감사 기록에 남아요'
  else if (reason.length > REASON_MAX) errors.reason = `${REASON_MAX}자 이하로 적어 주세요`
  else if (REASON_CONTROL.test(reason)) errors.reason = '제어 문자를 쓸 수 없어요'
  return errors
}

/** 400 VALIDATION_FAILED 의 errors: [{field, message}] 를 필드별로 바꾼다. 같은 필드가 여러 번이면 첫 문장을 쓴다 */
export function serverFieldErrors(error: unknown): FieldErrors {
  if (!(error instanceof ApiError) || error.code !== 'VALIDATION_FAILED') return {}
  const list = error.extensions.errors
  if (!Array.isArray(list)) return {}
  const result: FieldErrors = {}
  for (const item of list) {
    if (!item || typeof item !== 'object') continue
    const { field, message } = item as { field?: unknown; message?: unknown }
    if (typeof field === 'string' && typeof message === 'string' && !(field in result)) result[field] = message
  }
  return result
}

/** 409·503·502 처럼 필드가 아닌 거절. 화면이 링크를 붙일 수 있게 확장 필드를 꺼낸다 */
export interface RegistrationRejection {
  code: string
  title: string
  detail: string
  traceId?: string
  pullRequestUrl?: string
  conflictingTenant?: string
}

const REJECTION_TITLE: Record<string, string> = {
  TENANT_EXISTS: '이미 등록된 팀이에요',
  REGISTRATION_IN_PROGRESS: '이 팀의 등록 PR 이 이미 열려 있어요',
  TENANT_ID_CONFLICT: '다른 팀 ID 와 겹쳐요',
  TENANT_ID_RESERVED: '쓸 수 없는 팀 ID 예요',
  CATALOG_WRITE_UNAVAILABLE: '지금은 등록 PR 을 열 수 없어요',
  SCM_API_FAILED: 'GitHub 호출에 실패했어요',
}

export function registrationRejection(error: unknown): RegistrationRejection | null {
  if (!(error instanceof ApiError) || error.code === 'VALIDATION_FAILED') return null
  const text = (key: string) => (typeof error.extensions[key] === 'string' ? (error.extensions[key] as string) : undefined)
  return {
    code: error.code,
    title: REJECTION_TITLE[error.code] ?? '등록하지 못했어요',
    detail: error.detail,
    traceId: error.traceId,
    pullRequestUrl: text('pullRequestUrl'),
    conflictingTenant: text('conflictingTenant'),
  }
}

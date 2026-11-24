/**
 * 저장소 연결 입력 검사. BE 와 같은 규칙을 화면에서 먼저 알려 준다(최종 판정은 BE, 400 CONNECT_REQUEST_INVALID·INVALID_IDENTIFIER).
 * 앱 이름: RFC 1123 라벨, 40자 이하, 네임스페이스 app-<팀>-<앱> 63자 이하. 포트: 1024~65535
 */
const RFC1123 = /^[a-z0-9]([-a-z0-9]*[a-z0-9])?$/
// BE GitRepository 와 같은 글자 규칙 (소유자·이름 [A-Za-z0-9._-] 100자, . 과 .. 금지)
const GITHUB = /^(?:git@github\.com:|https:\/\/github\.com\/)?([A-Za-z0-9._-]{1,100})\/([A-Za-z0-9._-]{1,100}?)(?:\.git)?\/?$/
export const APP_NAME_MAX = 40
const NAMESPACE_MAX = 63

export function parseRepository(input: string): { owner: string; name: string } | null {
  const m = GITHUB.exec(input.trim())
  if (!m || !m[1] || !m[2] || ['.', '..'].includes(m[1]) || ['.', '..'].includes(m[2])) return null
  return { owner: m[1], name: m[2] }
}

export function appNameError(name: string, team: string): string | undefined {
  if (!name) return '앱 이름을 입력해 주세요'
  if (name.length > APP_NAME_MAX) return `${APP_NAME_MAX}자 이하로 정해 주세요`
  if (!RFC1123.test(name)) return '영문 소문자, 숫자, 하이픈(-)만 쓸 수 있고 하이픈으로 시작·끝날 수 없어요'
  if (`app-${team}-${name}`.length > NAMESPACE_MAX) return `팀 이름과 합쳐 너무 길어요 (app-${team}-${name} 이 63자를 넘어요)`
  return undefined
}

/** 저장소 이름에서 앱 이름 후보를 만든다 */
export function suggestAppName(repository: string): string {
  return repository
    .toLowerCase()
    .replace(/[^a-z0-9-]+/g, '-')
    .replace(/^-+|-+$/g, '')
    .slice(0, APP_NAME_MAX)
    .replace(/-+$/, '')
}

export function portError(value: string): string | undefined {
  if (!/^\d+$/.test(value)) return '숫자로 입력해 주세요'
  const n = Number(value)
  if (n < 1024 || n > 65535) return '1024 부터 65535 사이로 정해 주세요'
  return undefined
}

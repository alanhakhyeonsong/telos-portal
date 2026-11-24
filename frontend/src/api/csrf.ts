/**
 * CSRF (Spring Security spa 방식): BE 가 XSRF-TOKEN 쿠키를 주고, 상태를 바꾸는 요청은 같은 값을 X-XSRF-TOKEN 헤더로 보낸다.
 * 쿠키는 스크립트가 읽을 수 있게 열려 있다(HttpOnly 아님). 세션 쿠키(TELOS_SESSION)는 HttpOnly 라 읽지 않는다
 */
export const CSRF_HEADER = 'X-XSRF-TOKEN'

export function csrfToken(): string | undefined {
  const match = document.cookie.split('; ').find((c) => c.startsWith('XSRF-TOKEN='))
  return match ? decodeURIComponent(match.slice('XSRF-TOKEN='.length)) : undefined
}

/** 쿠키가 없거나 바뀌었을 때 GET 한 번으로 새 토큰을 받는다 */
export async function refreshCsrf(): Promise<void> {
  await fetch('/api/me', { credentials: 'same-origin', headers: { Accept: 'application/json' } })
}

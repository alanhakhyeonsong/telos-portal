import { CSRF_HEADER, csrfToken, refreshCsrf } from '@/api/csrf'

const RETURN_KEY = 'telos.returnTo'

/** Keycloak 로그인으로 보낸다. 돌아올 화면은 세션 저장소에 두고 로그인 뒤 첫 화면에서 꺼낸다 */
export function login(returnTo: string = window.location.pathname + window.location.search) {
  try {
    if (returnTo && returnTo !== '/') sessionStorage.setItem(RETURN_KEY, returnTo)
  } catch {
    // 저장소를 못 쓰면 첫 화면으로 돌아온다
  }
  window.location.assign('/oauth2/authorization/keycloak')
}

/** 로그인 뒤 돌아갈 화면. 같은 사이트 경로만 받는다(열린 리다이렉트 방지) */
export function takeReturnTo(): string | null {
  try {
    const value = sessionStorage.getItem(RETURN_KEY)
    sessionStorage.removeItem(RETURN_KEY)
    return value && value.startsWith('/') && !value.startsWith('//') ? value : null
  } catch {
    return null
  }
}

/** 로그아웃: BFF 세션을 끝내고 Keycloak end-session 으로 이동한다 (BE 가 Accept JSON 이면 이동할 주소를 준다) */
export async function logout(): Promise<void> {
  const send = () =>
    fetch('/logout', { method: 'POST', credentials: 'same-origin', headers: { Accept: 'application/json', [CSRF_HEADER]: csrfToken() ?? '' } })
  let response = await send()
  if (response.status === 403) {
    await refreshCsrf()
    response = await send()
  }
  if (response.ok) {
    const body = (await response.json()) as { redirectUrl?: string }
    window.location.assign(body.redirectUrl ?? '/')
    return
  }
  window.location.assign('/')
}

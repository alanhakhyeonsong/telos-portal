import createClient, { type Middleware } from 'openapi-fetch'
import { ApiError, problemToApiError, toApiError } from './errors'
import { CSRF_HEADER, csrfToken, refreshCsrf } from './csrf'
import type { components, paths } from './schema'

export type Schemas = components['schemas']

const SAFE = new Set(['GET', 'HEAD', 'OPTIONS'])

const csrf: Middleware = {
  onRequest({ request }) {
    request.headers.set('Accept', 'application/json')
    if (!SAFE.has(request.method)) {
      const token = csrfToken()
      if (token) request.headers.set(CSRF_HEADER, token)
    }
    return request
  },
}

/** 포털 BFF 클라이언트. 같은 출처(세션 쿠키)만 쓴다. 경로·본문·응답 타입은 OpenAPI 에서 만든 schema.d.ts 다 */
export const api = createClient<paths>({ baseUrl: '', credentials: 'same-origin' })
api.use(csrf)

type Result<T> = { data?: T; error?: unknown; response: Response }

/** openapi-fetch 결과를 값 또는 ApiError 로 바꾼다. 네트워크 실패는 status 0 이다 */
export async function call<T>(request: () => Promise<Result<T>>): Promise<T> {
  let result: Result<T>
  try {
    result = await request()
  } catch {
    throw new ApiError(0, 'NETWORK', '서버에 연결하지 못했어요')
  }
  if (result.response.ok) return result.data as T
  throw problemToApiError(result.response, result.error)
}

/** 상태를 바꾸는 요청. CSRF 토큰이 바뀌었으면(403 CSRF_INVALID) 새 토큰을 받아 한 번 더 보낸다 */
export async function mutate<T>(request: () => Promise<Result<T>>): Promise<T> {
  try {
    return await call(request)
  } catch (e) {
    if (e instanceof ApiError && e.code === 'CSRF_INVALID') {
      await refreshCsrf()
      return call(request)
    }
    throw e
  }
}

/**
 * 대조 실행(운영). 200 과 422(실패가 있는 대조 보고서) 모두 보고서다. 그 밖은 ApiError 다.
 * openapi-fetch 는 422 를 오류로 넘겨 보고서 본문을 잃으므로 fetch 로 직접 부른다
 */
export async function reconcileReport<T>(path: string, dryRun: boolean): Promise<T> {
  const send = () =>
    fetch(`${path}?dryRun=${dryRun}`, {
      method: 'POST',
      credentials: 'same-origin',
      headers: { Accept: 'application/json', [CSRF_HEADER]: csrfToken() ?? '' },
    })
  let response: Response
  try {
    response = await send()
    if (response.status === 403) {
      const error = await toApiError(response.clone())
      if (error.code === 'CSRF_INVALID') {
        await refreshCsrf()
        response = await send()
      }
    }
  } catch {
    throw new ApiError(0, 'NETWORK', '서버에 연결하지 못했어요')
  }
  if (response.status === 200 || response.status === 422) return (await response.json()) as T
  throw await toApiError(response)
}

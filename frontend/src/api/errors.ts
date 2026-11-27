/** 포털 API 오류 (RFC 9457 problem+json, ADR 0023). code 로 분기하고 traceId 는 문의용으로 보여 준다 */
export class ApiError extends Error {
  readonly status: number
  readonly code: string
  readonly detail: string
  readonly traceId: string | undefined
  /** problem+json 확장 필드 (팀 등록의 errors, pullRequestUrl, conflictingTenant 등). 없으면 빈 객체다 */
  readonly extensions: Readonly<Record<string, unknown>>

  constructor(status: number, code: string, detail: string, traceId?: string, extensions: Record<string, unknown> = {}) {
    super(`${code}: ${detail}`)
    this.name = 'ApiError'
    this.status = status
    this.code = code
    this.detail = detail
    this.traceId = traceId
    this.extensions = extensions
  }

  /** 로그인이 없거나 끊겼다 (세션 만료 포함) */
  get unauthenticated(): boolean {
    return this.status === 401
  }
}

interface Problem {
  code?: string
  detail?: string
  title?: string
  traceId?: string
}

/** 이미 읽은 본문(openapi-fetch 의 error)으로 만든다. 본문이 JSON 이 아니면(프록시 오류 화면 등) 상태만 쓴다 */
export function problemToApiError(response: Response, parsed: unknown): ApiError {
  const body: Problem & Record<string, unknown> = parsed && typeof parsed === 'object' ? (parsed as Problem & Record<string, unknown>) : {}
  const traceId = body.traceId ?? response.headers.get('X-Trace-Id') ?? undefined
  return new ApiError(response.status, body.code ?? `HTTP_${response.status}`, body.detail ?? body.title ?? response.statusText, traceId, body)
}

/** 본문을 아직 읽지 않은 응답 (fetch 를 직접 쓴 곳) */
export async function toApiError(response: Response): Promise<ApiError> {
  let parsed: unknown
  try {
    const text = await response.text()
    parsed = text ? JSON.parse(text) : undefined
  } catch {
    parsed = undefined
  }
  return problemToApiError(response, parsed)
}

/** 화면에 보일 오류 문구. 서버 detail 은 이미 사용자용 문장이다(5xx 는 고정 문구) */
export function errorMessage(error: unknown): string {
  if (error instanceof ApiError) {
    if (error.status === 0) return '서버에 연결하지 못했어요. 잠시 뒤 다시 시도해 주세요'
    if (error.code === 'CSRF_INVALID') return '보안 토큰이 바뀌었어요. 다시 시도해 주세요'
    return error.detail || '요청을 처리하지 못했어요'
  }
  return '알 수 없는 오류가 났어요'
}

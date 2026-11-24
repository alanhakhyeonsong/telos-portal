/**
 * 로그 SSE (빌드 로그, Pod 로그). 이벤트는 log(본문)와 end(끝난 이유) 둘이다.
 * EventSource 는 끊기면 스스로 다시 붙는데, Pod 로그는 이어 받기 위치가 없어 같은 줄을 다시 받는다. 그래서 오류가 나면 닫고 화면이 다시 연결을 고르게 한다
 */
export interface LogStreamHandlers<T> {
  onLog: (data: T) => void
  onEnd: (reason: string) => void
  onError: () => void
}

export function openLogStream<T>(url: string, handlers: LogStreamHandlers<T>): () => void {
  const source = new EventSource(url, { withCredentials: true })
  let closed = false
  const close = () => {
    closed = true
    source.close()
  }
  source.addEventListener('log', (e) => {
    try {
      handlers.onLog(JSON.parse((e as MessageEvent<string>).data) as T)
    } catch {
      // 모양이 다른 이벤트는 버린다
    }
  })
  source.addEventListener('end', (e) => {
    let reason = 'COMPLETED'
    try {
      reason = (JSON.parse((e as MessageEvent<string>).data) as { reason: string }).reason
    } catch {
      // 기본값
    }
    close()
    handlers.onEnd(reason)
  })
  source.onerror = () => {
    if (closed) return
    close()
    handlers.onError()
  }
  return close
}

import { ArrowDown, RefreshCw } from 'lucide-react'
import { useCallback, useEffect, useRef, useState } from 'react'
import { openLogStream } from '@/api/sse'
import { Badge, Button, Spinner } from '@/design/components'
import styles from './LogViewer.module.css'

const END_REASON: Record<string, string> = {
  COMPLETED: '끝까지 받았어요',
  BYTE_LIMIT: '크기 상한에 닿아 멈췄어요',
  LINE_LIMIT: '줄 수 상한에 닿아 멈췄어요',
  TIME_LIMIT: '시간 상한에 닿아 멈췄어요',
}
/** 화면에 둘 최대 글자 수 (브라우저 메모리). 넘으면 앞부분을 버린다 */
const MAX_CHARS = 2_000_000

/** 로그 이벤트 모양: 빌드 로그 {text}, Pod 로그 {lines} */
export type LogFormat = 'text' | 'lines'

function toText(format: LogFormat, event: unknown): string {
  if (format === 'text') return (event as { text?: string }).text ?? ''
  return ((event as { lines?: string[] }).lines ?? []).map((l) => `${l}\n`).join('')
}

type State = { kind: 'streaming' } | { kind: 'ended'; reason: string } | { kind: 'error' }

/** SSE 로그 보기. 다시 받기는 스트림을 새로 만든다(key 로 다시 붙여 상태를 비운다) */
export function LogViewer({ url, format, height = 460 }: { url: string; format: LogFormat; height?: number }) {
  const [attempt, setAttempt] = useState(0)
  return <LogStream key={`${url}#${attempt}`} url={url} format={format} height={height} onRetry={() => setAttempt((n) => n + 1)} />
}

/**
 * 아래에 붙어 있으면 새 줄을 따라 내려가고, 위로 올리면 멈춘다.
 * 로그 원문은 텍스트 노드로만 넣는다(HTML 로 해석하지 않는다)
 */
function LogStream({ url, format, height, onRetry }: { url: string; format: LogFormat; height: number; onRetry: () => void }) {
  const [text, setText] = useState('')
  const [state, setState] = useState<State>({ kind: 'streaming' })
  const [follow, setFollow] = useState(true)
  const box = useRef<HTMLPreElement>(null)

  useEffect(
    () =>
      openLogStream<unknown>(url, {
        onLog: (event) =>
          setText((prev) => {
            const next = prev + toText(format, event)
            return next.length > MAX_CHARS ? next.slice(-MAX_CHARS) : next
          }),
        onEnd: (reason) => setState({ kind: 'ended', reason }),
        onError: () => setState({ kind: 'error' }),
      }),
    [url, format],
  )

  useEffect(() => {
    if (follow && box.current) box.current.scrollTop = box.current.scrollHeight
  }, [text, follow])

  const onScroll = useCallback(() => {
    const el = box.current
    if (el) setFollow(el.scrollHeight - el.scrollTop - el.clientHeight < 40)
  }, [])

  return (
    <div className={styles.wrap}>
      <div className={styles.bar}>
        {state.kind === 'streaming' && (
          <Badge tone="info">
            <Spinner size={12} /> 받는 중
          </Badge>
        )}
        {state.kind === 'ended' && <Badge tone="neutral">{END_REASON[state.reason] ?? state.reason}</Badge>}
        {state.kind === 'error' && <Badge tone="danger">연결이 끊겼어요</Badge>}
        <span className={styles.spacer} />
        {!follow && (
          <Button size="sm" variant="ghost" icon={<ArrowDown size={14} aria-hidden="true" />} onClick={() => setFollow(true)}>
            맨 아래로
          </Button>
        )}
        {state.kind !== 'streaming' && (
          <Button size="sm" variant="ghost" icon={<RefreshCw size={14} aria-hidden="true" />} onClick={onRetry}>
            다시 받기
          </Button>
        )}
      </div>
      <pre ref={box} className={styles.log} style={{ height }} onScroll={onScroll} data-testid="log-output" tabIndex={0} aria-label="로그">
        {text || (state.kind === 'streaming' ? '로그를 기다리고 있어요…' : '받은 로그가 없어요')}
      </pre>
    </div>
  )
}

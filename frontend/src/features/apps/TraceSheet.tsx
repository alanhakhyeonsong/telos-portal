import { useTrace } from '@/api/queries'
import { Badge, ErrorView, ListSkeleton, Sheet } from '@/design/components'
import styles from './ObserveTab.module.css'

type Scope = { team: string; app: string; environment: string }

/**
 * 트레이스 하나 (observe:ReadTraces). 스팬 워터폴: 막대 위치·길이는 트레이스 첫 스팬부터의 시각 비율이다.
 * 범위 밖(다른 팀·도구) 스팬은 내용 없이 개수만 보인다. 속성은 서버 허용 목록뿐이고 텍스트로만 넣는다
 */
export function TraceSheet({ scope, traceId, onClose }: { scope: Scope; traceId: string | null; onClose: () => void }) {
  const trace = useTrace(scope, traceId)
  return (
    <Sheet open={Boolean(traceId)} onOpenChange={(open) => !open && onClose()} wide title="트레이스" description={<span className="mono">{traceId}</span>}>
      {trace.isPending ? (
        <ListSkeleton rows={4} />
      ) : trace.isError ? (
        <ErrorView error={trace.error} onRetry={() => trace.refetch()} compact />
      ) : (
        <Waterfall spans={trace.data.spans} hidden={trace.data.hiddenSpans} />
      )}
    </Sheet>
  )
}

type Span = { spanId: string; parentSpanId?: string | null; name: string; service?: string | null; start: string; durationMs: number; error: boolean; attributes: Record<string, string> }

function Waterfall({ spans, hidden }: { spans: Span[]; hidden: number }) {
  const starts = spans.map((s) => Date.parse(s.start))
  const t0 = Math.min(...starts)
  const t1 = Math.max(...spans.map((s, i) => (starts[i] ?? t0) + s.durationMs))
  const total = Math.max(t1 - t0, 0.001)
  const byId = new Map(spans.map((s) => [s.spanId, s]))
  const depth = (s: Span): number => {
    let d = 0
    let p = s.parentSpanId ? byId.get(s.parentSpanId) : undefined
    while (p && d < 20) {
      d += 1
      p = p.parentSpanId ? byId.get(p.parentSpanId) : undefined
    }
    return d
  }
  return (
    <div className={styles.waterfall}>
      <p className={styles.muted}>
        스팬 {spans.length}개 · 전체 {total.toFixed(1)}ms{hidden > 0 && ` · 다른 범위 스팬 ${hidden}개는 숨김`}
      </p>
      <ol>
        {spans.map((s, i) => {
          const left = (((starts[i] ?? t0) - t0) / total) * 100
          const width = Math.max((s.durationMs / total) * 100, 0.5)
          const attrs = Object.entries(s.attributes)
          return (
            <li key={s.spanId} className={styles.spanRow}>
              <div className={styles.spanName} style={{ paddingLeft: depth(s) * 12 }}>
                <span className={styles.spanTitle}>{s.name}</span>
                {s.error && <Badge tone="danger" size="sm">오류</Badge>}
                <span className={styles.muted}>{s.service}</span>
              </div>
              <div className={styles.spanTrack} title={`${s.durationMs.toFixed(2)}ms`}>
                <span className={styles.spanBar} data-error={s.error || undefined} style={{ left: `${left}%`, width: `${width}%` }} />
              </div>
              <span className={styles.spanDuration}>{s.durationMs.toFixed(1)}ms</span>
              {attrs.length > 0 && (
                <p className={styles.spanAttrs}>
                  {attrs.map(([k, v]) => `${k}=${v}`).join('  ')}
                </p>
              )}
            </li>
          )
        })}
      </ol>
    </div>
  )
}

import { Search } from 'lucide-react'
import { useState, type FormEvent } from 'react'
import { useObserveLogs, type LogSearch as Query, type ObserveRange } from '@/api/queries'
import { Badge, Button, ErrorView, ListSkeleton, SelectField, StateView, TextField } from '@/design/components'
import { absoluteTime } from '@/lib/format'
import { levelTone } from '@/lib/observe'
import styles from './ObserveTab.module.css'

type Scope = { team: string; app: string; environment: string }

const LEVELS = [
  { value: '', label: '모든 수준' },
  { value: 'error', label: 'error' },
  { value: 'warn', label: 'warn' },
  { value: 'info', label: 'info' },
  { value: 'debug', label: 'debug' },
]

/**
 * 로그 검색 (observe:ReadLogs). 조건은 제출할 때만 적용한다(입력 중에 질의하지 않는다). 줄은 텍스트 노드로만 넣는다.
 * traceId 가 있는 줄은 트레이스로 넘어간다
 */
export function LogSearch({ scope, range, onTrace, initialTraceId }: { scope: Scope; range: ObserveRange; onTrace: (id: string) => void; initialTraceId?: string }) {
  const [draft, setDraft] = useState({ level: '', q: '', traceId: initialTraceId ?? '' })
  const [applied, setApplied] = useState<Omit<Query, 'range'>>({ traceId: initialTraceId })
  const logs = useObserveLogs(scope, { ...applied, range }, true)

  const submit = (e: FormEvent) => {
    e.preventDefault()
    setApplied({ level: draft.level, q: draft.q.trim(), traceId: draft.traceId.trim() })
  }

  const lines = logs.data?.pages.flatMap((p) => p.items) ?? []
  return (
    <div className={styles.logs}>
      <form className={styles.logForm} onSubmit={submit} role="search" aria-label="로그 검색">
        <SelectField label="수준" value={draft.level} options={LEVELS} onChange={(e) => setDraft({ ...draft, level: e.target.value })} />
        <TextField label="키워드" value={draft.q} maxLength={200} placeholder="찾을 문자열" onChange={(e) => setDraft({ ...draft, q: e.target.value })} />
        <TextField label="traceId" value={draft.traceId} maxLength={32} placeholder="32자리 16진수" onChange={(e) => setDraft({ ...draft, traceId: e.target.value })} />
        <Button type="submit" icon={<Search size={16} aria-hidden="true" />}>
          검색
        </Button>
      </form>
      {logs.isPending ? (
        <ListSkeleton rows={4} />
      ) : logs.isError ? (
        <ErrorView error={logs.error} onRetry={() => logs.refetch()} compact />
      ) : lines.length === 0 ? (
        <StateView compact emoji="🔎" title="조건에 맞는 로그가 없어요" description="기간을 늘리거나 조건을 바꿔 보세요." />
      ) : (
        <>
          <ol className={styles.logLines} data-testid="observe-logs">
            {lines.map((l, i) => (
              <li key={`${l.time}-${i}`} className={styles.logLine}>
                <span className={styles.logTime}>{absoluteTime(l.time)}</span>
                <Badge tone={levelTone(l.level)} size="sm">
                  {l.level ?? '-'}
                </Badge>
                <span className={styles.logPod}>{l.pod}</span>
                <span className={styles.logMessage}>
                  {l.message}
                  {l.truncated && <span className={styles.muted}> (잘림)</span>}
                </span>
                {l.traceId && (
                  <button type="button" className={styles.traceLink} onClick={() => onTrace(l.traceId as string)}>
                    트레이스
                  </button>
                )}
              </li>
            ))}
          </ol>
          {logs.hasNextPage && (
            <Button variant="secondary" size="sm" onClick={() => logs.fetchNextPage()} disabled={logs.isFetchingNextPage}>
              더 보기
            </Button>
          )}
        </>
      )}
    </div>
  )
}

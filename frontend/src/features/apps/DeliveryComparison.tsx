import type { Schemas } from '@/api/client'
import { Badge, ErrorView, Skeleton } from '@/design/components'
import { absoluteTime, relativeTime } from '@/lib/format'
import { formatMetric, regressed } from '@/lib/observe'
import styles from './DeliveriesTab.module.css'

type Comparison = Schemas['ComparisonResponse']

const LABELS: Record<string, string> = {
  requests: '요청 수',
  'error-rate': '5xx 비율',
  latency: '지연 (p95, 없으면 평균)',
  restarts: '재시작',
  cpu: 'CPU',
  memory: '메모리',
}

/** 배포 전후 비교 결과가 나빠졌는지 (롤백 버튼 강조용) */
export function comparisonRegressed(c: Comparison | undefined): boolean {
  return Boolean(c?.signals.some((s) => regressed(s.id, s.before, s.after)))
}

/**
 * 배포 기록 상세의 전후 비교 (observe:ReadMetrics + deploy:Read). 배포 시각 기준 전·후 30분과 그 구간 알림.
 * 나빠진 신호는 강조한다. 판정은 사람이 한다(자동 롤백 없음)
 */
export function DeliveryComparison({ query }: { query: { isPending: boolean; isError: boolean; error: unknown; data?: Comparison; refetch: () => void } }) {
  if (query.isPending) return <Skeleton height={120} />
  if (query.isError) return <ErrorView error={query.error as Error} onRetry={() => query.refetch()} compact />
  const c = query.data
  if (!c) return null
  return (
    <div className={styles.comparison} data-testid="delivery-comparison">
      <p className={styles.muted}>
        배포 {absoluteTime(c.deployedAt)} 기준 전·후 {c.windowMinutes}분{!c.afterComplete && ' (배포 뒤 구간이 아직 지나는 중이에요)'}
      </p>
      <table className={styles.comparisonTable}>
        <thead>
          <tr>
            <th scope="col">신호</th>
            <th scope="col">배포 전</th>
            <th scope="col">배포 후</th>
          </tr>
        </thead>
        <tbody>
          {c.signals.map((s) => {
            const bad = regressed(s.id, s.before, s.after)
            return (
              <tr key={s.id} data-regressed={bad || undefined}>
                <th scope="row">{LABELS[s.id] ?? s.id}</th>
                <td>{formatMetric(s.unit, s.before)}</td>
                <td>
                  {formatMetric(s.unit, s.after)}
                  {bad && (
                    <>
                      {' '}
                      <Badge tone="danger" size="sm">
                        나빠짐
                      </Badge>
                    </>
                  )}
                </td>
              </tr>
            )
          })}
        </tbody>
      </table>
      {c.alerts.length > 0 && (
        <ul className={styles.comparisonAlerts}>
          {c.alerts.map((a) => (
            <li key={`${a.fingerprint}-${a.startsAt}`}>
              <Badge tone={a.state === 'FIRING' ? 'danger' : 'neutral'} size="sm">
                {a.state === 'FIRING' ? '울림' : '해소'}
              </Badge>{' '}
              {a.alertname} · {relativeTime(a.startsAt)} 시작
            </li>
          ))}
        </ul>
      )}
    </div>
  )
}

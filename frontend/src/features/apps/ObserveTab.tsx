import { useState } from 'react'
import type { Schemas } from '@/api/client'
import { ApiError } from '@/api/errors'
import { useMe, useObserveAlerts, useObserveMetric, useObservePanels, useObserveTraces, type ObserveRange } from '@/api/queries'
import { Badge, Card, ErrorView, List, ListRow, ListSkeleton, Section, Segmented, Skeleton, StateView, Switch } from '@/design/components'
import { check, trn, type Permissions } from '@/lib/authz'
import { absoluteTime, relativeTime } from '@/lib/format'
import { LogSearch } from './LogSearch'
import { MetricChart } from './MetricChart'
import { TraceSheet } from './TraceSheet'
import styles from './ObserveTab.module.css'

type Scope = { team: string; app: string }
type Panel = Schemas['PanelInfoResponse']

const RANGES: Array<{ value: ObserveRange; label: string }> = [
  { value: '1h', label: '1시간' },
  { value: '6h', label: '6시간' },
  { value: '24h', label: '24시간' },
  { value: '7d', label: '7일' },
]

/**
 * 관측 (계획 portal-observe-mgmt-delivery P5, design.md §3.13.5). 지표·알림은 observe:ReadMetrics, 로그는 observe:ReadLogs,
 * 트레이스는 observe:ReadTraces. 권한이 없는 영역은 이유를 보인다(숨김은 보안 통제가 아니다, 서버가 다시 판정한다).
 * 패널은 하나씩 읽어 한 패널의 실패가 다른 패널을 막지 않는다
 */
export function ObserveTab({ scope, environment, permissions }: { scope: Scope; environment: string; permissions: Permissions | undefined }) {
  const stages = useMe().data?.environments
  const resource = trn.envApp(stages, environment, scope.team, scope.app)
  const can = {
    metrics: check(permissions, 'observe:ReadMetrics', resource).allowed,
    logs: check(permissions, 'observe:ReadLogs', resource).allowed,
    traces: check(permissions, 'observe:ReadTraces', resource).allowed,
  }
  const target = { ...scope, environment }
  const [range, setRange] = useState<ObserveRange>('1h')
  const [traceId, setTraceId] = useState<string | null>(null)

  return (
    <div className={styles.stack}>
      <div className={styles.toolbar}>
        <span className={styles.muted}>{environment} · 최근</span>
        <Segmented label="기간" value={range} onChange={setRange} options={RANGES} />
      </div>

      {can.metrics ? <Panels scope={target} range={range} /> : <NoAccess what="지표" />}
      {can.metrics && <Alerts scope={target} />}

      <Section title="트레이스" description="최근 요청 (최대 30건)">
        {can.traces ? <Traces scope={target} range={range} onOpen={setTraceId} /> : <NoAccess what="트레이스" compact />}
      </Section>

      <Section title="로그" description="최신순, 한 번에 100줄">
        {can.logs ? <LogSearch scope={target} range={range} onTrace={setTraceId} /> : <NoAccess what="로그" compact />}
      </Section>

      <TraceSheet scope={target} traceId={traceId} onClose={() => setTraceId(null)} />
    </div>
  )
}

function NoAccess({ what, compact }: { what: string; compact?: boolean }) {
  return <StateView compact={compact} emoji="🔒" title={`${what}를 볼 권한이 없어요`} description={`팀 관리자에게 ${what} 조회 권한을 요청하세요. 로그·트레이스는 개발자 역할부터 볼 수 있어요.`} />
}

function Panels({ scope, range }: { scope: { team: string; app: string; environment: string }; range: ObserveRange }) {
  const panels = useObservePanels(scope, true)
  if (panels.isPending) return <ListSkeleton rows={2} />
  if (panels.isError && panels.error instanceof ApiError && panels.error.code === 'OBSERVE_DISABLED')
    return <StateView compact emoji="🛰️" title="관측 조회가 꺼져 있어요" description="포털에 관측 저장소 연결이 설정되지 않았어요. 운영자에게 문의하세요." />
  if (panels.isError) return <ErrorView error={panels.error} onRetry={() => panels.refetch()} compact />
  const absent = panels.data.items.some((p) => p.reason === 'APP_METRICS_ABSENT')
  return (
    <Section title="지표" description={absent ? '앱이 요청 지표를 내지 않아 리소스 지표만 보여요' : '요청·오류·지연과 리소스'}>
      <div className={styles.grid}>
        {panels.data.items.map((p) => (
          <PanelCard key={p.id} scope={scope} panel={p} range={range} />
        ))}
      </div>
    </Section>
  )
}

function PanelCard({ scope, panel, range }: { scope: { team: string; app: string; environment: string }; panel: Panel; range: ObserveRange }) {
  const metric = useObserveMetric(scope, panel.id, range, panel.available)
  return (
    <Card className={styles.panel} data-testid={`panel-${panel.id}`}>
      <div className={styles.panelHead}>
        <strong>{panel.title}</strong>
        <span className={styles.muted}>{panel.unit}</span>
      </div>
      {!panel.available ? (
        <p className={styles.muted}>앱 지표가 없어요. OpenTelemetry 계측을 켜면 보여요.</p>
      ) : metric.isPending ? (
        <Skeleton height={168} />
      ) : metric.isError ? (
        <ErrorView error={metric.error} onRetry={() => metric.refetch()} compact />
      ) : metric.data.series.length === 0 ? (
        <p className={styles.muted}>이 기간에 값이 없어요</p>
      ) : (
        <MetricChart metric={metric.data} long={range === '7d' || range === '24h'} />
      )}
    </Card>
  )
}

function Alerts({ scope }: { scope: { team: string; app: string; environment: string } }) {
  const alerts = useObserveAlerts(scope, true)
  if (alerts.isPending) return <ListSkeleton rows={1} />
  if (alerts.isError) return <ErrorView error={alerts.error} onRetry={() => alerts.refetch()} compact />
  const items = alerts.data.items
  return (
    <Section title="알림" description={items.some((a) => a.state === 'FIRING') ? '울리고 있는 알림이 있어요' : '최근 알림'}>
      {items.length === 0 ? (
        <StateView compact emoji="🔕" title="알림이 없어요" />
      ) : (
        <List inset>
          {items.map((a) => (
            <ListRow
              key={`${a.fingerprint}-${a.startsAt}`}
              leading={<Badge tone={a.state === 'FIRING' ? 'danger' : 'neutral'}>{a.state === 'FIRING' ? '울림' : '해소'}</Badge>}
              title={a.alertname}
              description={[a.summary, a.severity, `${relativeTime(a.startsAt)} 시작`, a.endsAt ? `${absoluteTime(a.endsAt)} 해소` : null].filter(Boolean).join(' · ')}
            />
          ))}
        </List>
      )}
    </Section>
  )
}

function Traces({ scope, range, onOpen }: { scope: { team: string; app: string; environment: string }; range: ObserveRange; onOpen: (id: string) => void }) {
  const [errorsOnly, setErrorsOnly] = useState(false)
  const traces = useObserveTraces(scope, range, errorsOnly, true)
  return (
    <div className={styles.traces}>
      <Switch checked={errorsOnly} onChange={setErrorsOnly} label="오류만" />
      {traces.isPending ? (
        <ListSkeleton rows={3} />
      ) : traces.isError ? (
        <ErrorView error={traces.error} onRetry={() => traces.refetch()} compact />
      ) : traces.data.items.length === 0 ? (
        <StateView compact emoji="🧭" title="이 기간에 트레이스가 없어요" />
      ) : (
        <List inset>
          {traces.data.items.map((t) => (
            <ListRow
              key={t.traceId}
              onClick={() => onOpen(t.traceId)}
              title={t.rootName ?? '다른 서비스에서 시작한 요청'}
              description={`${absoluteTime(t.start)} · ${t.durationMs ?? '<1'}ms`}
              trailing={<span className="mono">{t.traceId.slice(0, 8)}</span>}
            />
          ))}
        </List>
      )}
    </div>
  )
}

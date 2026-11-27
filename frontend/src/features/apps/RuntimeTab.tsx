import { Box, FileText, TriangleAlert } from 'lucide-react'
import { useState } from 'react'
import type { Schemas } from '@/api/client'
import { ApiError } from '@/api/errors'
import { useMe, useRuntime } from '@/api/queries'
import { Badge, Card, ErrorView, GuardedButton, List, ListRow, ListSkeleton, Section, SelectField, Sheet, StateView, StatusDot } from '@/design/components'
import { check, trn, type Permissions } from '@/lib/authz'
import { relativeTime } from '@/lib/format'
import { podView } from '@/lib/status'
import { LogViewer } from './LogViewer'
import styles from './RuntimeTab.module.css'

type Scope = { team: string; app: string }
type Pod = Schemas['PodResponse']

/** 런타임 (runtime:Read, 환경 TRN): Deployment·Pod·이벤트. 로그는 runtime:ReadLogs 일 때만 (§3.13.5). 쓰기 버튼은 두지 않는다 */
export function RuntimeTab({ scope, environment, permissions }: { scope: Scope; environment: string; permissions: Permissions | undefined }) {
  const runtime = useRuntime(scope, environment)
  const stages = useMe().data?.environments
  const logAccess = check(permissions, 'runtime:ReadLogs', trn.envApp(stages, environment, scope.team, scope.app))
  const [logPod, setLogPod] = useState<Pod | null>(null)

  if (runtime.isPending) return <ListSkeleton rows={3} />
  if (runtime.isError && unavailable(runtime.error))
    return <StateView compact emoji="🛰️" title={`${environment} 는 포털에서 런타임을 조회하지 않아요`} description="포털이 이 환경 클러스터에 조회 연결을 갖고 있지 않아요. 운영자에게 문의하세요." />
  if (runtime.isError) return <ErrorView error={runtime.error} onRetry={() => runtime.refetch()} compact />
  const { deployments, pods, events } = runtime.data
  if (deployments.length === 0 && pods.length === 0)
    return <StateView compact emoji="🌙" title={`${environment} 에서 실행 중인 것이 없어요`} description="배포가 끝나면 Pod 와 이벤트가 여기에 보여요." />

  const warnings = events.filter((e) => e.type === 'Warning')

  return (
    <div className={styles.stack}>
      <div className={styles.grid}>
        {deployments.map((d) => {
          const ratio = d.replicas ? d.readyReplicas / d.replicas : 0
          const healthy = d.replicas > 0 && d.readyReplicas === d.replicas
          return (
            <Card key={d.name} className={styles.deploy}>
              <div className={styles.deployHead}>
                <span className={styles.deployIcon}>
                  <Box size={18} aria-hidden="true" />
                </span>
                <div className={styles.deployName}>
                  <strong>{d.name}</strong>
                  <span>리비전 {d.revision ?? '-'}</span>
                </div>
                <Badge tone={healthy ? 'positive' : 'warning'}>{healthy ? '준비됨' : '준비 중'}</Badge>
              </div>
              <div className={styles.replicas}>
                <span className={styles.big}>
                  {d.readyReplicas}
                  <small>/{d.replicas}</small>
                </span>
                <span className={styles.replicaLabel}>준비된 Pod</span>
              </div>
              <div className={styles.progress} role="progressbar" aria-valuemin={0} aria-valuemax={d.replicas} aria-valuenow={d.readyReplicas}>
                <span style={{ width: `${Math.round(ratio * 100)}%` }} data-healthy={healthy || undefined} />
              </div>
              {d.images.map((img) => (
                <p key={img} className={styles.image}>
                  {img}
                </p>
              ))}
            </Card>
          )
        })}
      </div>

      <Section title="Pod" description={`${pods.length}개`}>
        <List inset>
          {pods.map((p) => {
            const v = podView(p.phase, p.ready)
            return (
              <ListRow
                key={p.name}
                testId={`pod-${p.name}`}
                leading={<StatusDot tone={v.tone} pulse={v.live} label={v.label} />}
                title={<span className="mono">{p.name}</span>}
                description={[v.label, p.restarts ? `재시작 ${p.restarts}회` : null, p.startedAt ? `${relativeTime(p.startedAt)} 시작` : null, p.node].filter(Boolean).join(' · ')}
                trailing={
                  <GuardedButton size="sm" variant="secondary" access={logAccess} icon={<FileText size={14} aria-hidden="true" />} onClick={() => setLogPod(p)}>
                    로그
                  </GuardedButton>
                }
              />
            )
          })}
        </List>
      </Section>

      <Section title="최근 이벤트" description={warnings.length ? `경고 ${warnings.length}개` : '경고 없음'}>
        {events.length === 0 ? (
          <p className={styles.muted}>최근 이벤트가 없어요</p>
        ) : (
          <List inset>
            {events.slice(0, 20).map((e, i) => (
              <ListRow
                key={`${e.objectName}-${e.reason}-${i}`}
                leading={
                  e.type === 'Warning' ? (
                    <span className={styles.warnIcon}>
                      <TriangleAlert size={16} aria-hidden="true" />
                    </span>
                  ) : (
                    <span className={styles.infoIcon} aria-hidden="true" />
                  )
                }
                title={e.reason ?? '-'}
                description={`${e.objectKind ?? ''} ${e.objectName ?? ''} · ${e.message ?? ''}`}
                trailing={<span>{e.count > 1 ? `${e.count}회 · ` : ''}{relativeTime(e.lastSeen)}</span>}
              />
            ))}
          </List>
        )}
      </Section>

      <PodLogSheet scope={scope} environment={environment} pod={logPod} onClose={() => setLogPod(null)} />
    </div>
  )
}

function PodLogSheet({ scope, environment, pod, onClose }: { scope: Scope; environment: string; pod: Pod | null; onClose: () => void }) {
  const [container, setContainer] = useState<string>('')
  const [tail, setTail] = useState('200')
  const chosen = container && pod?.containers.some((c) => c.name === container) ? container : pod?.containers[0]?.name
  const url = pod
    ? `/api/teams/${encodeURIComponent(scope.team)}/apps/${encodeURIComponent(scope.app)}/environments/${encodeURIComponent(environment)}/runtime/pods/${encodeURIComponent(pod.name)}/log?` +
      new URLSearchParams({ ...(chosen ? { container: chosen } : {}), tail, follow: 'true' }).toString()
    : ''
  return (
    <Sheet open={Boolean(pod)} onOpenChange={(open) => !open && onClose()} wide title="Pod 로그" description={pod?.name}>
      {pod && (
        <div className={styles.logStack}>
          <div className={styles.logControls}>
            {pod.containers.length > 1 && (
              <SelectField label="컨테이너" value={chosen} onChange={(e) => setContainer(e.target.value)} options={pod.containers.map((c) => ({ value: c.name, label: c.name }))} />
            )}
            <SelectField
              label="최근 줄 수"
              value={tail}
              onChange={(e) => setTail(e.target.value)}
              options={['100', '200', '500', '1000', '2000'].map((v) => ({ value: v, label: `${v}줄` }))}
            />
          </div>
          <LogViewer url={url} format="lines" height={420} />
        </div>
      )}
    </Sheet>
  )
}

/** 조회 대상이 아닌 환경(연결 없음, 백로그 5.2): 권한 문제가 아니므로 사유를 따로 보인다 */
function unavailable(error: unknown): boolean {
  return error instanceof ApiError && (error.code === 'ENVIRONMENT_NOT_FOUND' || error.code === 'TOOLS_DISABLED')
}

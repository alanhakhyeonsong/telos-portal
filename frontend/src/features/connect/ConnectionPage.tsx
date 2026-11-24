import { Check, ExternalLink } from 'lucide-react'
import { useNavigate, useParams } from 'react-router'
import { ApiError, errorMessage } from '@/api/errors'
import { useAppReconcile, useConnection, usePermissions } from '@/api/queries'
import { Badge, Button, Card, cx, ErrorView, GuardedButton, ListSkeleton, PageHeader, StateView, useToast } from '@/design/components'
import { check, MANAGEMENT_CLUSTER, trn } from '@/lib/authz'
import { connectionState } from '@/lib/status'
import styles from './ConnectionPage.module.css'

const STEPS = [
  { key: 'pr', title: '연결 PR 검토', text: '팀 GitOps 저장소의 PR 을 검토하고 병합해요' },
  { key: 'reconcile', title: '연결 마무리', text: '소스 저장소 키, CI Job, 앱 네임스페이스를 만들어요' },
  { key: 'ready', title: '첫 빌드', text: '기본 브랜치에 커밋하거나 빌드를 실행하면 첫 배포가 시작돼요' },
] as const

function stepIndex(state: string): number {
  if (state === 'PULL_REQUEST_OPEN' || state === 'PULL_REQUEST_CLOSED') return 0
  if (state === 'WAITING_RECONCILE') return 1
  return 2
}

/** 연결 진행 상태 (repo:Read). 병합 뒤 연결 마무리(프로비저너 앱 대조)는 repo:Connect 다 */
export function ConnectionPage() {
  const { team = '', app = '' } = useParams()
  const navigate = useNavigate()
  const connection = useConnection({ team, app })
  const resource = trn.app(MANAGEMENT_CLUSTER, team, app)
  const permissions = usePermissions([resource])
  const reconcile = useAppReconcile({ team, app })
  const toast = useToast()

  if (connection.isPending) return <ListSkeleton rows={3} />
  if (connection.error instanceof ApiError && connection.error.code === 'CONNECTION_NOT_FOUND')
    return <StateView emoji="🔍" title="연결 요청이 없어요" description="연결 PR 이 없거나 이미 병합 전에 닫혔어요." action={<Button onClick={() => navigate('/connect')}>저장소 연결</Button>} />
  if (connection.isError) return <ErrorView error={connection.error} onRetry={() => connection.refetch()} />

  const c = connection.data
  const view = connectionState(c.state)
  const at = stepIndex(c.state)
  const closed = c.state === 'PULL_REQUEST_CLOSED'

  return (
    <>
      <PageHeader back={{ to: '/apps', label: '앱' }} title={`${app} 연결`} subtitle={`${team} 팀`} meta={<Badge tone={view.tone} dot>{view.label}</Badge>} />
      <Card className={styles.card}>
        <ol className={styles.steps}>
          {STEPS.map((s, i) => {
            const state = c.state === 'READY' || i < at ? 'done' : i === at ? (closed ? 'blocked' : 'now') : 'todo'
            return (
              <li key={s.key} className={cx(styles.step, styles[state])}>
                <span className={styles.icon}>{state === 'done' ? <Check size={16} /> : i + 1}</span>
                <div className={styles.body}>
                  <strong>{s.title}</strong>
                  <p>{s.key === 'pr' && closed ? 'PR 이 병합되지 않고 닫혔어요. 다시 연결을 요청할 수 있어요' : s.text}</p>
                  {s.key === 'pr' && c.pullRequestUrl && (
                    <Button size="sm" variant="secondary" icon={<ExternalLink size={14} aria-hidden="true" />} onClick={() => window.open(c.pullRequestUrl ?? '', '_blank', 'noopener,noreferrer')}>
                      PR 열기
                    </Button>
                  )}
                  {s.key === 'reconcile' && state === 'now' && (
                    <GuardedButton
                      size="sm"
                      access={check(permissions.data, 'repo:Connect', resource)}
                      loading={reconcile.isPending}
                      onClick={() =>
                        reconcile.mutate(undefined, {
                          onSuccess: () => toast('연결을 마무리했어요', 'success'),
                          onError: (e) => toast(errorMessage(e), 'error'),
                        })
                      }
                    >
                      연결 마무리하기
                    </GuardedButton>
                  )}
                  {s.key === 'ready' && c.state === 'READY' && (
                    <Button size="sm" onClick={() => navigate(`/apps/${team}/${app}?tab=builds`)}>
                      앱으로 가기
                    </Button>
                  )}
                </div>
              </li>
            )
          })}
        </ol>
      </Card>
      {closed && (
        <div className={styles.retry}>
          <Button variant="weak" onClick={() => navigate('/connect')}>
            다시 연결 요청
          </Button>
        </div>
      )}
      {c.environments.length > 0 && (
        <p className={styles.note}>
          배포 환경: {c.environments.join(', ')} · CI Job {c.ciJob ? '있음' : '아직 없음'}. 첫 이미지가 나오기 전까지 GitOps 도구에서 이 앱이 실패로 보일 수 있어요.
        </p>
      )}
    </>
  )
}

import { CirclePlay, FileText, Square } from 'lucide-react'
import { useEffect, useRef, useState } from 'react'
import { useNavigate } from 'react-router'
import { errorMessage } from '@/api/errors'
import { fetchQueueStatus, useBuilds, useRunBuild, useStopBuild } from '@/api/queries'
import { Badge, Button, Card, ErrorView, GuardedButton, List, ListRow, ListSkeleton, Section, Sheet, StateView, StatusDot, useToast } from '@/design/components'
import { check, trn, type Permissions } from '@/lib/authz'
import { duration, relativeTime } from '@/lib/format'
import { buildResult } from '@/lib/status'
import { LogViewer } from './LogViewer'
import styles from './BuildsTab.module.css'

type Scope = { team: string; app: string }

/**
 * 빌드 (§3.13.5): 실행·중단은 build:Run·build:Cancel(Management TRN), 로그는 build:Read. 실행은 큐 → 빌드 번호를 기다린다.
 * publishedBy: 자기 빌드(Job)가 없고 같은 팀 다른 앱의 빌드가 이미지를 함께 게시하는 앱이면 그 앱 이름. 실행 대신 그 앱의 빌드로 안내한다
 */
export function BuildsTab({ scope, permissions, publishedBy = null }: { scope: Scope; permissions: Permissions | undefined; publishedBy?: string | null }) {
  const navigate = useNavigate()
  const builds = useBuilds(scope)
  const resource = trn.managementApp(scope.team, scope.app)
  const runAccess = check(permissions, 'build:Run', resource)
  const cancelAccess = check(permissions, 'build:Cancel', resource)
  const run = useRunBuild(scope)
  const stop = useStopBuild(scope)
  const toast = useToast()
  const [waiting, setWaiting] = useState(false)
  const [logOf, setLogOf] = useState<number | null>(null)
  const alive = useRef(true)
  useEffect(() => {
    alive.current = true
    return () => {
      alive.current = false
    }
  }, [])

  const running = builds.data?.items.some((b) => b.result === null) ?? false

  /** 큐 → 빌드 번호. Jenkins 는 대기 중인 같은 Job 요청을 합치므로 번호가 생길 때까지 큐를 본다 (2초 간격, 최대 2분) */
  const follow = async (queueId: number) => {
    setWaiting(true)
    try {
      for (let i = 0; i < 60 && alive.current; i++) {
        const status = await fetchQueueStatus(scope, queueId)
        if (status.buildNumber != null) {
          toast(`빌드 #${status.buildNumber} 이 시작됐어요`, 'success')
          if (alive.current) setLogOf(status.buildNumber)
          void builds.refetch()
          return
        }
        if (status.state === 'CANCELLED') {
          toast('대기 중이던 빌드가 취소됐어요', 'error')
          return
        }
        await new Promise((r) => setTimeout(r, 2_000))
      }
    } catch (e) {
      toast(errorMessage(e), 'error')
    } finally {
      if (alive.current) setWaiting(false)
    }
  }

  const start = () =>
    run.mutate(undefined, {
      onSuccess: (r) => {
        toast('빌드를 요청했어요. 곧 시작돼요')
        void follow(r.queueId)
      },
      onError: (e) => toast(errorMessage(e), 'error'),
    })

  if (publishedBy)
    return (
      <div className={styles.stack}>
        <Card className={styles.runCard}>
          <div>
            <h3 className={styles.runTitle}>{publishedBy} 빌드가 함께 배포해요</h3>
            <p className={styles.runText}>이 앱은 자기 빌드가 없어요. {publishedBy} 빌드가 같은 이미지를 이 앱에도 배포해요. 빌드 실행과 로그는 {publishedBy} 에서 봐요.</p>
          </div>
          <Button variant="secondary" onClick={() => navigate(`/apps/${scope.team}/${publishedBy}?tab=builds`)}>
            {publishedBy} 빌드로 가기
          </Button>
        </Card>
      </div>
    )

  return (
    <div className={styles.stack}>
      <Card className={styles.runCard}>
        <div>
          <h3 className={styles.runTitle}>기본 브랜치 빌드</h3>
          <p className={styles.runText}>
            {waiting ? '빌드 대기열에서 차례를 기다리고 있어요' : running ? '진행 중인 빌드가 있어요' : '최신 커밋으로 이미지를 만들고 서명해요'}
          </p>
        </div>
        <GuardedButton
          access={runAccess}
          blockedReason={waiting ? '이미 요청한 빌드가 대기 중이에요' : undefined}
          loading={run.isPending || waiting}
          icon={<CirclePlay size={18} aria-hidden="true" />}
          onClick={start}
        >
          빌드 실행
        </GuardedButton>
      </Card>

      <Section title="최근 빌드">
        {builds.isPending && <ListSkeleton rows={3} />}
        {builds.isError && <ErrorView error={builds.error} onRetry={() => builds.refetch()} compact />}
        {builds.isSuccess && builds.data.items.length === 0 && (
          <StateView compact emoji="🛠️" title="아직 빌드가 없어요" description="빌드 실행을 누르면 여기에 보여요. 커밋만으로는 빌드가 시작되지 않아요." />
        )}
        {builds.isSuccess && builds.data.items.length > 0 && (
          <List inset>
            {builds.data.items.map((b) => {
              const r = buildResult(b.result)
              return (
                <ListRow
                  key={b.number}
                  testId={`build-${b.number}`}
                  leading={<span className={styles.number}>#{b.number}</span>}
                  title={
                    <span className={styles.titleRow}>
                      <Badge tone={r.tone}>
                        {r.live && <StatusDot tone={r.tone} pulse label={r.label} />}
                        {r.label}
                      </Badge>
                    </span>
                  }
                  description={`${relativeTime(b.startedAt)} 시작 · ${duration(b.startedAt, b.finishedAt)}`}
                  trailing={
                    <span className={styles.actions}>
                      <Button size="sm" variant="secondary" icon={<FileText size={14} aria-hidden="true" />} onClick={() => setLogOf(b.number)}>
                        로그
                      </Button>
                      {b.result === null && (
                        <GuardedButton
                          size="sm"
                          variant="danger"
                          access={cancelAccess}
                          loading={stop.isPending && stop.variables === b.number}
                          icon={<Square size={12} aria-hidden="true" />}
                          onClick={() =>
                            stop.mutate(b.number, {
                              onSuccess: () => toast(`빌드 #${b.number} 중단을 요청했어요`),
                              onError: (e) => toast(errorMessage(e), 'error'),
                            })
                          }
                        >
                          중단
                        </GuardedButton>
                      )}
                    </span>
                  }
                />
              )
            })}
          </List>
        )}
      </Section>

      <Sheet open={logOf !== null} onOpenChange={(open) => !open && setLogOf(null)} wide title={`빌드 #${logOf ?? ''} 로그`}>
        {logOf !== null && (
          <LogViewer url={`/api/teams/${encodeURIComponent(scope.team)}/apps/${encodeURIComponent(scope.app)}/builds/${logOf}/log`} format="text" />
        )}
      </Sheet>
    </div>
  )
}

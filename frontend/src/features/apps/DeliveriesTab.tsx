import { Check, GitCommitHorizontal, RotateCcw, X } from 'lucide-react'
import { useMemo, useState } from 'react'
import { useNavigate } from 'react-router'
import type { Schemas } from '@/api/client'
import { errorMessage } from '@/api/errors'
import { useDeliveries, useDeliveryComparison, useMe, useRollback, useRollout } from '@/api/queries'
import { Badge, Button, Card, DescriptionList, ErrorView, GuardedButton, List, ListRow, ListSkeleton, Section, Sheet, StateView, StatusDot, cx, useToast } from '@/design/components'
import { check, trn, type Permissions } from '@/lib/authz'
import { absoluteTime, relativeTime, shortDigest, shortSha } from '@/lib/format'
import { findRecord, rollbackPlan, recordKey, recordTime, resyncPending, sameRecord } from '@/lib/rollback'
import { progressive, type Rollout } from '@/lib/rollout'
import { buildResult, DELIVERY_STEPS, deliveryStep, deliveryView, healthStatus, syncStatus } from '@/lib/status'
import { DeliveryComparison, comparisonRegressed } from './DeliveryComparison'
import { RolloutPanel } from './RolloutPanel'
import styles from './DeliveriesTab.module.css'

type Delivery = Schemas['DeliveryResponse']
type ActionResult = Schemas['RolloutActionResponse']
type Scope = { team: string; app: string }

/** 빌드 번호 표기. 다른 앱 빌드가 함께 배포하는 앱이면 번호가 그 앱 Job 의 것이라 앱 이름을 붙인다 (예: portal-api 빌드 #19) */
function buildNumberLabel(n: number, publishedBy: string | null): string {
  return publishedBy ? `${publishedBy} 빌드 #${n}` : `빌드 #${n}`
}

/**
 * deployEnv: 테넌트의 CI 배포 환경(DEPLOY_ENV)이면 롤백이 즉시 커밋이고, 아니면 PR 이다. 앱 목록 응답 값이고 버튼 문구에만 쓴다(실제 방식은 BE 가 정한다).
 * awaitingFirstDeploy: GitOps 도구가 아직 한 번도 동기화하지 못했다(첫 빌드 전). 첫 빌드는 빌드 탭(onOpenBuilds)에서 건다.
 * publishedBy: 자기 빌드가 없고 같은 팀 다른 앱의 빌드가 함께 배포하는 앱이면 그 앱 이름. 빌드 번호는 그 앱의 것이라 앱 이름을 붙여 보이고, 첫 빌드는 그 앱으로 안내한다
 */
export function DeliveriesTab({
  scope,
  environment,
  deployEnv,
  awaitingFirstDeploy,
  permissions,
  onOpenBuilds,
  publishedBy = null,
}: {
  scope: Scope
  environment: string
  deployEnv: boolean
  awaitingFirstDeploy: boolean
  permissions: Permissions | undefined
  onOpenBuilds?: () => void
  publishedBy?: string | null
}) {
  const navigate = useNavigate()
  const buildLabel = (n: number) => buildNumberLabel(n, publishedBy)
  const openPublisher = publishedBy ? () => navigate(`/apps/${scope.team}/${publishedBy}?tab=builds`) : undefined
  const deliveries = useDeliveries(scope, environment)
  const items = useMemo(() => deliveries.data?.pages.flatMap((p) => p.items) ?? [], [deliveries.data])
  // 롤백 대상은 BE RollbackPlanner 와 같은 규칙이다. 점진 배포 정지·중단으로 Git 이 앞서 있으면 지금 배포가 기본 대상이다
  const { current, candidates, defaultTarget: previous, gitAhead } = rollbackPlan(items)
  const [selected, setSelected] = useState<Delivery | null>(null)
  const [rollbackTarget, setRollbackTarget] = useState<Delivery | null>(null)
  const [abortResult, setAbortResult] = useState<ActionResult | null>(null)
  // 끝나지 않은 배포 기록이나 재동기화 대기(롤백 커밋이 점진 배포 단계에 있음)가 있으면 곧 Rollout 이 움직일 수 있어 끝난 상태에서도 천천히 다시 읽는다
  const rollout = useRollout(scope, environment, { watch: items.some((d) => d.status === 'GITOPS_APPLIED' || resyncPending(d)) })
  const live = rollout.data && progressive(rollout.data) ? rollout.data : null
  const stages = useMe().data?.environments
  const envResource = trn.envApp(stages, environment, scope.team, scope.app)
  const rollbackAccess = check(permissions, 'deploy:Rollback', envResource)
  const compareAllowed = check(permissions, 'observe:ReadMetrics', envResource).allowed
  const auto = deployEnv
  const rollbackLabel = gitAhead ? (auto ? 'Git 을 지금 버전으로 되돌리기' : '지금 버전으로 롤백 PR 만들기') : auto ? '이전 정상 버전으로 되돌리기' : '롤백 PR 만들기'
  // 중단 뒤 Git 되돌리기 대상: 중단 응답의 대상(BE RollbackPlanner, 커밋·빌드)을 먼저, 없으면 같은 규칙의 화면 계산
  const abortTarget = abortResult?.rollbackTargetCommitSha
    ? findRecord(items, abortResult.rollbackTargetCommitSha, abortResult.rollbackTargetBuildNumber ?? null)
    : previous
  const latest = items[0]
  const sheetRollout = (d: Delivery): Rollout | null => d.rollout ?? (live && sameRecord(d, latest) && d.status === 'GITOPS_APPLIED' ? live : null)

  if (deliveries.isPending) return <ListSkeleton rows={4} />
  if (deliveries.isError) return <ErrorView error={deliveries.error} onRetry={() => deliveries.refetch()} compact />
  if (items.length === 0 && awaitingFirstDeploy)
    return (
      <StateView
        compact
        emoji="🚀"
        title={`${environment} 에 아직 배포 전이에요`}
        description={
          publishedBy
            ? `이 앱은 ${publishedBy} 빌드가 같은 이미지를 함께 배포해요. ${publishedBy} 에서 빌드하면 배포가 시작돼요.`
            : '첫 빌드가 이미지를 만들고 GitOps 저장소에 올리면 배포가 시작돼요. 빌드 탭에서 첫 빌드를 실행하세요.'
        }
        action={
          <>
            {openPublisher ? (
              <Button onClick={openPublisher}>{publishedBy} 빌드로 가기</Button>
            ) : (
              onOpenBuilds && <Button onClick={onOpenBuilds}>빌드 탭에서 첫 빌드</Button>
            )}
            <GuardedButton variant="weak" icon={<RotateCcw size={15} aria-hidden="true" />} access={rollbackAccess} blockedReason="아직 배포된 버전이 없어요">
              {rollbackLabel}
            </GuardedButton>
          </>
        }
      />
    )
  if (items.length === 0)
    return publishedBy ? (
      <StateView
        compact
        emoji="📦"
        title={`${environment} 에 배포 기록이 없어요`}
        description={`이 앱은 ${publishedBy} 빌드가 같은 이미지를 함께 배포해요. ${publishedBy} 에서 빌드하면 빌드부터 배포까지 여기서 따라갈 수 있어요.`}
        action={<Button onClick={openPublisher}>{publishedBy} 빌드로 가기</Button>}
      />
    ) : (
      <StateView compact emoji="📦" title={`${environment} 에 배포 기록이 없어요`} description="빌드 탭에서 빌드를 실행하면 빌드부터 배포까지 여기서 따라갈 수 있어요." />
    )

  return (
    <div className={styles.stack}>
      {current ? (
        <Card className={styles.hero}>
          <div className={styles.heroHead}>
            <div>
              <p className={styles.eyebrow}>지금 {environment} 에 배포된 버전</p>
              <h3 className={styles.heroSha}>
                <GitCommitHorizontal size={22} aria-hidden="true" />
                <span className="mono">{shortSha(current.commitSha)}</span>
              </h3>
              <p className={styles.heroMeta}>
                {relativeTime(current.sync?.observedAt ?? current.updatedAt)} 확인
                {current.build && ` · ${buildLabel(current.build.number)}`}
              </p>
            </div>
            {current.sync && <HealthBadge health={current.sync.healthStatus} sync={current.sync.syncStatus} />}
          </div>
          <div className={styles.heroActions}>
            <Button variant="secondary" size="sm" onClick={() => setSelected(current)}>
              자세히
            </Button>
            <GuardedButton
              variant="weak"
              size="sm"
              icon={<RotateCcw size={15} aria-hidden="true" />}
              access={rollbackAccess}
              blockedReason={previous ? undefined : '되돌릴 이전 정상 버전이 없어요'}
              onClick={() => previous && setRollbackTarget(previous)}
            >
              {rollbackLabel}
            </GuardedButton>
          </div>
        </Card>
      ) : (
        <Card className={styles.hero}>
          <p className={styles.eyebrow}>지금 {environment} 에 배포된 버전</p>
          <p className={styles.heroMeta}>아직 배포가 끝난 버전이 없어요. 아래에서 진행 상황을 볼 수 있어요.</p>
          <div className={styles.heroActions}>
            <GuardedButton variant="weak" size="sm" icon={<RotateCcw size={15} aria-hidden="true" />} access={rollbackAccess} blockedReason="아직 배포된 버전이 없어요">
              {rollbackLabel}
            </GuardedButton>
          </div>
        </Card>
      )}

      {live && (
        <RolloutPanel
          scope={scope}
          environment={environment}
          rollout={live}
          actions={{
            advance: check(permissions, 'deploy:Advance', envResource),
            abort: check(permissions, 'deploy:Abort', envResource),
            onAborted: setAbortResult,
          }}
          rollback={
            live.aborted || abortResult
              ? {
                  access: rollbackAccess,
                  targetSha: abortTarget?.commitSha,
                  targetBuild: abortTarget?.build?.number ?? null,
                  onClick: () => abortTarget && setRollbackTarget(abortTarget),
                }
              : undefined
          }
        />
      )}

      <Section title="배포 기록" description="커밋 하나가 환경에 닿기까지의 단계">
        <List inset>
          {items.map((d) => {
            const s = deliveryView(d)
            return (
              <ListRow
                key={recordKey(d)}
                testId={`delivery-${d.commitSha.slice(0, 7)}${d.build ? `-${d.build.number}` : ''}`}
                onClick={() => setSelected(d)}
                leading={<StepDots status={d.status} />}
                title={<span className="mono">{shortSha(d.commitSha)}</span>}
                description={[d.build ? buildLabel(d.build.number) : null, d.image ? shortDigest(d.image.digest) : null, relativeTime(recordTime(d))]
                  .filter(Boolean)
                  .join(' · ')}
                trailing={
                  <Badge tone={s.tone}>
                    {s.live && <StatusDot tone={s.tone} pulse label={s.label} />}
                    {s.label}
                  </Badge>
                }
                chevron
              />
            )
          })}
        </List>
        {deliveries.hasNextPage && (
          <Button variant="ghost" loading={deliveries.isFetchingNextPage} onClick={() => deliveries.fetchNextPage()}>
            이전 기록 더 보기
          </Button>
        )}
      </Section>

      <DeliverySheet
        delivery={selected}
        rollout={selected ? sheetRollout(selected) : null}
        scope={scope}
        publishedBy={publishedBy}
        current={current}
        compare={compareAllowed ? { ...scope, environment } : undefined}
        onClose={() => setSelected(null)}
        rollback={
          selected && candidates.some((c) => sameRecord(c, selected))
            ? { access: rollbackAccess, label: auto ? '이 버전으로 되돌리기' : '이 버전으로 롤백 PR 만들기', onClick: () => { setRollbackTarget(selected); setSelected(null) } }
            : undefined
        }
      />
      <RollbackSheet scope={scope} environment={environment} target={rollbackTarget} auto={auto} onClose={() => setRollbackTarget(null)} />
    </div>
  )
}

function HealthBadge({ health, sync }: { health: string; sync: string }) {
  const h = healthStatus(health)
  const s = syncStatus(sync)
  return (
    <div className={styles.badges}>
      <Badge tone={h.tone} dot>
        {h.label}
      </Badge>
      {sync !== 'SYNCED' && <Badge tone={s.tone}>{s.label}</Badge>}
    </div>
  )
}

/** 네 단계 점: 지난 단계는 채움, 실패 단계는 빨강 */
function StepDots({ status }: { status: string }) {
  const { step, failed } = deliveryStep(status)
  return (
    <span className={styles.steps} aria-hidden="true">
      {DELIVERY_STEPS.map((name, i) => (
        <span key={name} className={cx(styles.stepDot, i < step && styles.done, i === step && (failed ? styles.failed : styles.now))} />
      ))}
    </span>
  )
}

function DeliverySheet({
  delivery,
  rollout,
  scope,
  publishedBy,
  current,
  compare,
  onClose,
  rollback,
}: {
  delivery: Delivery | null
  /** 이 기록이 환경의 최신 진행 중 기록이면 Rollout 상태 (읽기 전용으로 보인다) */
  rollout: Rollout | null
  scope: Scope
  publishedBy: string | null
  current: Delivery | undefined
  /** 배포 전후 비교 범위 (observe:ReadMetrics 가 있을 때만) */
  compare?: { team: string; app: string; environment: string }
  onClose: () => void
  rollback?: { access: ReturnType<typeof check>; label: string; onClick: () => void }
}) {
  const comparison = useDeliveryComparison(
    compare ?? { team: '', app: '', environment: '' },
    delivery?.deployedAt ? delivery.commitSha : null,
    Boolean(compare),
  )
  if (!delivery) return <Sheet open={false} onOpenChange={onClose} title="" />
  const { step, failed } = deliveryStep(delivery.status)
  const s = deliveryView(delivery)
  return (
    <Sheet
      open
      onOpenChange={(open) => !open && onClose()}
      wide
      title={
        <span className={styles.sheetTitle}>
          <span className="mono">{shortSha(delivery.commitSha, 12)}</span>
          <Badge tone={s.tone}>{s.label}</Badge>
          {delivery.build && <span className={styles.muted}>빌드 #{delivery.build.number}</span>}
          {sameRecord(current, delivery) && <Badge tone="positive">지금 배포됨</Badge>}
        </span>
      }
      description={
        delivery.build?.startedAt
          ? `${delivery.environment} · 빌드 시작 ${absoluteTime(delivery.build.startedAt)}`
          : `${delivery.environment} · 처음 본 시각 ${absoluteTime(delivery.firstSeenAt)}`
      }
      footer={rollback && (
        <GuardedButton
          variant={comparisonRegressed(comparison.data) ? 'danger' : 'weak'}
          access={rollback.access}
          icon={<RotateCcw size={16} aria-hidden="true" />}
          onClick={rollback.onClick}
        >
          {rollback.label}
        </GuardedButton>
      )}
    >
      <ol className={styles.timeline}>
        {DELIVERY_STEPS.map((name, i) => {
          const state = i < step ? 'tlDone' : i === step ? (failed ? 'tlFailed' : 'tlNow') : 'tlTodo'
          return (
            <li key={name} className={cx(styles.timelineItem, styles[state])}>
              <span className={styles.timelineIcon}>
                {state === 'tlDone' ? <Check size={14} /> : state === 'tlFailed' ? <X size={14} /> : i + 1}
              </span>
              <div className={styles.timelineBody}>
                <strong>{name}</strong>
                <TimelineDetail delivery={delivery} index={i} publishedBy={publishedBy} />
              </div>
            </li>
          )
        })}
      </ol>
      {rollout && progressive(rollout) && (
        <section className={styles.comparisonSection} aria-label="점진 배포 진행">
          <h3>점진 배포 진행</h3>
          <RolloutPanel scope={scope} environment={delivery.environment} rollout={rollout} />
        </section>
      )}
      {compare && delivery.deployedAt && (
        <section className={styles.comparisonSection} aria-label="배포 전후 비교">
          <h3>배포 전후 비교</h3>
          <DeliveryComparison query={comparison} />
        </section>
      )}
    </Sheet>
  )
}

function TimelineDetail({ delivery, index, publishedBy }: { delivery: Delivery; index: number; publishedBy: string | null }) {
  if (index === 0)
    return delivery.build ? (
      <DescriptionList
        items={[
          { label: '빌드', value: `${publishedBy ? `${publishedBy} ` : ''}#${delivery.build.number} · ${buildResult(delivery.build.result).label}` },
          { label: '시작', value: absoluteTime(delivery.build.startedAt) },
        ]}
      />
    ) : (
      <p className={styles.muted}>빌드 정보를 기다리고 있어요</p>
    )
  if (index === 1)
    return delivery.image ? (
      <DescriptionList
        items={[
          { label: 'digest', value: <span className="mono">{shortDigest(delivery.image.digest)}</span> },
          { label: '서명', value: delivery.image.signed ? '서명됨' : '서명 없음' },
        ]}
      />
    ) : (
      <p className={styles.muted}>이미지가 아직 없어요</p>
    )
  if (index === 2)
    return delivery.gitops ? (
      <DescriptionList
        items={[
          { label: '리비전', value: <span className="mono">{shortSha(delivery.gitops.revision)}</span> },
          { label: '반영', value: absoluteTime(delivery.gitops.appliedAt) },
        ]}
      />
    ) : (
      <p className={styles.muted}>GitOps 저장소 반영을 기다리고 있어요</p>
    )
  return delivery.sync ? (
    <DescriptionList
      items={[
        { label: '상태', value: `${healthStatus(delivery.sync.healthStatus).label} · ${syncStatus(delivery.sync.syncStatus).label}` },
        { label: '확인', value: absoluteTime(delivery.sync.observedAt) },
      ]}
    />
  ) : (
    <p className={styles.muted}>클러스터 반영을 기다리고 있어요</p>
  )
}

function RollbackSheet({ scope, environment, target, auto, onClose }: { scope: Scope; environment: string; target: Delivery | null; auto: boolean; onClose: () => void }) {
  const rollback = useRollback(scope, environment)
  const toast = useToast()
  const submit = () => {
    if (!target) return
    rollback.mutate({ targetCommitSha: target.commitSha, targetBuildNumber: target.build?.number ?? null }, {
      onSuccess: (r) => {
        onClose()
        const built = r.targetBuildNumber != null ? ` (빌드 #${r.targetBuildNumber})` : ''
        toast(r.mode === 'COMMIT' ? `${shortSha(r.targetCommitSha)}${built} 로 되돌리는 커밋을 만들었어요` : '롤백 PR 을 만들었어요', 'success')
        if (r.pullRequestUrl) window.open(r.pullRequestUrl, '_blank', 'noopener,noreferrer')
      },
    })
  }
  const label = target ? `${shortSha(target.commitSha)}${target.build ? ` (빌드 #${target.build.number})` : ''}` : ''
  return (
    <Sheet
      open={Boolean(target)}
      onOpenChange={(open) => {
        if (!open) {
          rollback.reset()
          onClose()
        }
      }}
      title={auto ? '이 버전으로 되돌릴까요?' : '롤백 PR 을 만들까요?'}
      description={
        auto
          ? `${environment} 에 ${label} 이미지를 다시 배포하는 커밋을 바로 만들어요. 커밋에는 요청한 사람이 남아요.`
          : `${environment} 에 ${label} 이미지로 되돌리는 PR 을 만들어요. 병합은 승인자가 해요.`
      }
      footer={
        <>
          <Button variant="secondary" onClick={onClose}>
            취소
          </Button>
          <Button loading={rollback.isPending} onClick={submit}>
            {auto ? '되돌리기' : 'PR 만들기'}
          </Button>
        </>
      }
    >
      {target?.image && (
        <DescriptionList
          items={[
            { label: '커밋', value: <span className="mono">{shortSha(target.commitSha, 12)}</span> },
            ...(target.build ? [{ label: '빌드', value: `#${target.build.number}` }] : []),
            { label: '이미지', value: <span className="mono">{shortDigest(target.image.digest)}</span> },
          ]}
        />
      )}
      {rollback.isError && <p className={styles.error} role="alert">{errorMessage(rollback.error)}</p>}
    </Sheet>
  )
}

import { ExternalLink, FastForward, OctagonX, RotateCcw, SkipForward, TriangleAlert } from 'lucide-react'
import { useState } from 'react'
import type { Schemas } from '@/api/client'
import { errorMessage } from '@/api/errors'
import { useRolloutAction } from '@/api/queries'
import { Badge, Button, Card, DescriptionList, GuardedButton, Sheet, StatusDot, useToast } from '@/design/components'
import type { Access } from '@/lib/authz'
import { relativeTime, shortSha } from '@/lib/format'
import {
  canaryProgressLabel,
  promoteConfirmText,
  rolloutActionBlocked,
  rolloutActionLabel,
  rolloutPhaseView,
  routeNotReadyMessage,
  strategyLabel,
  strategySwitchView,
  trafficMismatchMessage,
  weightPercent,
  type Rollout,
  type RolloutAction,
} from '@/lib/rollout'
import styles from './RolloutPanel.module.css'

type Scope = { team: string; app: string }
type ActionResult = Schemas['RolloutActionResponse']
type ActionAccess = { advance: Access; abort: Access; onAborted: (result: ActionResult) => void }

const DONE: Record<RolloutAction, (strategy: string) => string> = {
  ADVANCE: () => '다음 단계로 진행했어요',
  PROMOTE_FULL: (s) => (s === 'BLUE_GREEN' ? '새 버전으로 전환했어요' : '끝까지 진행했어요'),
  ABORT: () => '중단했어요. 트래픽을 안정 버전으로 되돌렸어요',
}

/**
 * 점진 배포 진행 패널 (ADR 0035, PD-D6·PD-D8). 카나리는 단계와 비율, 블루그린은 미리보기 주소, 둘 다 안정·새 이미지를 보인다.
 * trafficMismatch 는 포털이 읽은 Rollout 비율과 HTTPRoute weight 가 다르다는 뜻이다(실측 함정 1·2).
 * routeNotReady 는 HTTPRoute 에 canary backendRef 가 없어 Rollout 이 멈췄다는 뜻이다(전략 커밋 뒤 동기화가 라우트를 건너뜀, 2026-11-30 실측).
 * actions 가 없으면 읽기 전용이다(배포 기록 상세). 중단 뒤 Git 되돌리기는 기존 롤백 흐름(rollback)을 부른다. 자동 revert 하지 않는다
 */
export function RolloutPanel({
  scope,
  environment,
  rollout,
  actions,
  rollback,
}: {
  scope: Scope
  environment: string
  rollout: Rollout
  actions?: ActionAccess
  /** 중단된 뒤에만 넘긴다: "Git 도 되돌리기". targetSha 가 없으면 비활성. targetBuild 는 대상 빌드 번호(같은 커밋 재빌드 구분) */
  rollback?: { access: Access; targetSha: string | undefined; targetBuild?: number | null; onClick: () => void }
}) {
  const phase = rolloutPhaseView(rollout)
  const canary = rollout.strategy === 'CANARY'
  // 중단 뒤에는 Rollouts 가 단계 인덱스를 처음으로 돌려 "시작 전" 처럼 보이므로 단계를 숨긴다
  const step = canary && !rollout.aborted ? canaryProgressLabel(rollout) : null
  const mismatch = trafficMismatchMessage(rollout)
  const routeStalled = routeNotReadyMessage(rollout)
  return (
    <Card className={styles.panel} data-testid="rollout-panel" role="region" aria-label="점진 배포 진행">
      <div className={styles.head}>
        <div>
          <p className={styles.eyebrow}>
            {environment} 점진 배포 · {strategyLabel(rollout.strategy)}
          </p>
          <p className={styles.title}>
            <Badge tone={phase.tone}>
              {phase.live && <StatusDot tone={phase.tone} pulse label={phase.label} />}
              {phase.label}
            </Badge>
            {step && <span className={styles.step}>{step}</span>}
          </p>
        </div>
        {rollout.pausedSince && rollout.phase === 'PAUSED' && <span className={styles.meta}>{relativeTime(rollout.pausedSince)} 정지</span>}
      </div>

      {rollout.strategySwitch && <SwitchNotice stage={rollout.strategySwitch.stage} />}

      {canary && <WeightBar weight={rollout.canaryWeight} />}

      {routeStalled && (
        <p className={styles.warning} role="alert" data-testid="route-not-ready">
          <TriangleAlert size={16} aria-hidden="true" />
          <span>{routeStalled}</span>
        </p>
      )}

      {mismatch && (
        <p className={styles.warning} role="alert" data-testid="traffic-mismatch">
          <TriangleAlert size={16} aria-hidden="true" />
          <span>{mismatch}</span>
        </p>
      )}

      {rollout.strategy === 'BLUE_GREEN' && rollout.previewUrl && (
        <a className={styles.preview} href={rollout.previewUrl} target="_blank" rel="noopener noreferrer">
          <ExternalLink size={15} aria-hidden="true" />
          미리보기 열기
          <span className="mono">{rollout.previewUrl.replace(/^https?:\/\//, '')}</span>
        </a>
      )}

      <DescriptionList
        items={[
          { label: '안정 버전', value: <span className={styles.image}>{rollout.stableImage ?? '-'}</span>, key: 'stable' },
          { label: '새 버전', value: <span className={styles.image}>{rollout.canaryImage ?? '진행 중인 새 버전 없음'}</span>, key: 'canary' },
          ...(rollout.strategy === 'BLUE_GREEN'
            ? [{ label: '리비전', value: <span className="mono">운영 {rollout.activeRevision ?? '-'} · 미리보기 {rollout.previewRevision ?? '-'}</span>, key: 'rev' }]
            : []),
        ]}
      />

      {actions && <Actions scope={scope} environment={environment} rollout={rollout} access={actions} />}

      {rollback && (
        <div className={styles.suggest} data-testid="rollback-suggestion">
          <p>
            트래픽은 안정 버전으로 돌아갔지만 Git 은 아직 새 커밋을 가리켜요. Git 도 되돌려야 다음 동기화에서 다시 배포되지 않아요.
          </p>
          {rollback.targetSha && (
            <p className={styles.meta} data-testid="rollback-target">
              되돌릴 대상 <span className="mono">{shortSha(rollback.targetSha)}</span>
              {rollback.targetBuild != null && ` · 빌드 #${rollback.targetBuild}`}
            </p>
          )}
          <GuardedButton
            variant="danger"
            size="sm"
            icon={<RotateCcw size={15} aria-hidden="true" />}
            access={rollback.access}
            blockedReason={rollback.targetSha ? undefined : '되돌릴 배포 기록을 찾지 못했어요'}
            onClick={rollback.onClick}
          >
            Git 도 되돌리기
          </GuardedButton>
        </div>
      )}
    </Card>
  )
}

function SwitchNotice({ stage }: { stage: string }) {
  const v = strategySwitchView(stage)
  return (
    <div className={v.tone === 'warning' ? styles.warning : styles.info} role="status">
      <strong>{v.label}</strong>
      <span>{v.description}</span>
    </div>
  )
}

/** 안정 : 새 버전 비율 막대 */
function WeightBar({ weight }: { weight: number | null }) {
  const canary = weightPercent(weight)
  return (
    <div className={styles.weight}>
      <div className={styles.bar} role="img" aria-label={`새 버전 ${canary}%, 안정 버전 ${100 - canary}%`} data-testid="canary-weight">
        <span className={styles.stablePart} style={{ width: `${100 - canary}%` }} />
        <span className={styles.canaryPart} style={{ width: `${canary}%` }} />
      </div>
      <div className={styles.legend}>
        <span>안정 {100 - canary}%</span>
        <strong>새 버전 {canary}%</strong>
      </div>
    </div>
  )
}

function Actions({ scope, environment, rollout, access }: { scope: Scope; environment: string; rollout: Rollout; access: ActionAccess }) {
  const action = useRolloutAction(scope, environment)
  const toast = useToast()
  // 되돌리기 어려운 동작(끝까지 진행·전환, 중단)은 확인 창을 거친다. 다음 단계(resume)는 바로 실행한다
  const [confirming, setConfirming] = useState<Exclude<RolloutAction, 'ADVANCE'> | null>(null)
  const ask = (a: Exclude<RolloutAction, 'ADVANCE'>) => {
    action.reset()
    setConfirming(a)
  }
  const run = (a: RolloutAction) =>
    action.mutate(a, {
      onSuccess: (r) => {
        setConfirming(null)
        toast(DONE[a](rollout.strategy), 'success')
        if (a === 'ABORT') access.onAborted(r)
      },
      onError: () => setConfirming(null),
    })
  const promote = promoteConfirmText(rollout, environment)
  const confirm =
    confirming === 'PROMOTE_FULL'
      ? { title: promote.title, description: promote.description, button: rolloutActionLabel(rollout.strategy, 'PROMOTE_FULL') + '하기', variant: 'primary' as const }
      : {
          title: '배포를 중단할까요?',
          description: `${environment} 의 트래픽을 모두 안정 버전으로 되돌려요. Git 은 그대로라 배포 기록은 "비정상" 이 되고, 이어서 Git 되돌리기를 안내해요.`,
          button: '중단하기',
          variant: 'danger' as const,
        }
  const canary = rollout.strategy === 'CANARY'
  const pending = (a: RolloutAction) => action.isPending && action.variables === a
  return (
    <>
      <div className={styles.actions}>
        {canary && (
          <GuardedButton
            size="sm"
            icon={<SkipForward size={15} aria-hidden="true" />}
            access={access.advance}
            blockedReason={rolloutActionBlocked(rollout, 'ADVANCE')}
            loading={pending('ADVANCE')}
            disabled={action.isPending}
            onClick={() => run('ADVANCE')}
          >
            {rolloutActionLabel(rollout.strategy, 'ADVANCE')}
          </GuardedButton>
        )}
        <GuardedButton
          size="sm"
          variant={canary ? 'secondary' : 'primary'}
          icon={<FastForward size={15} aria-hidden="true" />}
          access={access.advance}
          blockedReason={rolloutActionBlocked(rollout, 'PROMOTE_FULL')}
          disabled={action.isPending}
          onClick={() => ask('PROMOTE_FULL')}
        >
          {rolloutActionLabel(rollout.strategy, 'PROMOTE_FULL')}
        </GuardedButton>
        <GuardedButton
          size="sm"
          variant="weak"
          icon={<OctagonX size={15} aria-hidden="true" />}
          access={access.abort}
          blockedReason={rolloutActionBlocked(rollout, 'ABORT')}
          disabled={action.isPending}
          onClick={() => ask('ABORT')}
        >
          {rolloutActionLabel(rollout.strategy, 'ABORT')}
        </GuardedButton>
      </div>
      {action.isError && !confirming && (
        <p className={styles.error} role="alert">
          {errorMessage(action.error)}
        </p>
      )}
      <Sheet
        open={confirming !== null}
        onOpenChange={(open) => !open && setConfirming(null)}
        title={confirm.title}
        description={confirm.description}
        footer={
          <>
            <Button variant="secondary" onClick={() => setConfirming(null)}>
              취소
            </Button>
            <Button variant={confirm.variant} loading={confirming !== null && pending(confirming)} onClick={() => confirming && run(confirming)}>
              {confirm.button}
            </Button>
          </>
        }
      />
    </>
  )
}

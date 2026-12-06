import { ExternalLink, Rows3, SplitSquareHorizontal, ToggleRight } from 'lucide-react'
import { useEffect, useState } from 'react'
import type { Schemas } from '@/api/client'
import { ApiError } from '@/api/errors'
import { useChangeStrategy, useRollout } from '@/api/queries'
import { Card, ErrorView, GuardedButton, Section, Segmented, Skeleton, Switch, cx } from '@/design/components'
import type { Access } from '@/lib/authz'
import { shortSha } from '@/lib/format'
import {
  awaitingStrategy,
  quotaWarningView,
  rolloutInProgress,
  strategyErrorMessage,
  STRATEGY_WATCH_LIMIT,
  strategyLabel,
  strategySwitchView,
  strategyTo,
  type Strategy,
  type StrategyTarget,
} from '@/lib/rollout'
import styles from './SettingsTab.module.css'

type Scope = { team: string; app: string }
type ChangeResult = Schemas['StrategyChangeResponse']
type Preset = 'STANDARD' | 'FAST'

const STRATEGIES: Array<{ value: Strategy; text: string; icon: typeof Rows3 }> = [
  { value: 'ROLLING', text: 'Pod 를 차례로 바꿔요. 모든 앱이 쓸 수 있는 기본 방식이에요.', icon: Rows3 },
  { value: 'BLUE_GREEN', text: '새 버전을 미리보기 주소에 띄우고, 확인한 뒤 한 번에 전환해요. 전환 중 Pod 가 두 배 필요해요.', icon: ToggleRight },
  { value: 'CANARY', text: '트래픽 일부만 새 버전으로 보내고 단계마다 멈춰 확인해요.', icon: SplitSquareHorizontal },
]

/** 서버가 앱 정의를 보고 거절한 점진 배포 (worker·cronjob, 차트 0.5.0 미만). 앱 형태·차트 버전은 API 가 따로 내려 주지 않아 422 응답으로 안다 */
const UNSUPPORTED = new Set(['STRATEGY_NOT_SUPPORTED', 'CHART_VERSION_UNSUPPORTED'])

/**
 * 앱 설정: 배포 전략 (app:Configure, 앱의 CI 자동 배포 환경 TRN). 값은 테넌트 GitOps 저장소 apps/<app>/values-strategy.yaml 이고 모든 환경에 걸린다.
 * 지금 전략과 롤링 전환 상태는 자동 배포 환경의 Rollout 상태로 읽는다. 진행 중이면 바꿀 수 없다(409 ROLLOUT_IN_PROGRESS).
 * 바로 커밋(COMMIT)한 뒤에는 Argo CD 가 동기화해야 지금 전략이 바뀐다. 목표 전략이 보일 때까지(상한 3분) 5초마다 다시 읽고,
 * 그동안 선택은 목표 전략에 둔다. 상한을 넘기면 동기화를 기다린다는 안내를 남긴다 (계획 fixes L5, I6)
 */
export function SettingsTab({ scope, environment, configure }: { scope: Scope; environment: string; configure: Access }) {
  const [target, setTarget] = useState<StrategyTarget | null>(null)
  const [timedOut, setTimedOut] = useState(false)
  const rollout = useRollout(scope, environment, { target })
  const change = useChangeStrategy(scope)
  const current = (rollout.data?.strategy ?? null) as Strategy | null
  const [picked, setPicked] = useState<Strategy | null>(null)
  const awaiting = awaitingStrategy(rollout.data, target)
  const [preset, setPreset] = useState<Preset>('STANDARD')
  const [manualGate, setManualGate] = useState(true)
  const [result, setResult] = useState<ChangeResult | null>(null)
  const [unsupported, setUnsupported] = useState<string | null>(null)
  const chosen = picked ?? current ?? 'ROLLING'
  const switching = rollout.data?.strategySwitch ?? null
  const progressiveBlocked = unsupported ?? undefined

  // 목표 전략이 보이면 awaitingStrategy 가 false 가 되어 폴링이 원래 규칙으로 돌아간다. 선택(picked)은 그때 지금 전략과 같다.
  // 상한이 지나면 감시를 멈춘다(폴링 간격 함수는 다음 조회 때만 다시 불리므로 시각으로 끊는다).
  // 목표에 닿으면(awaiting false) 타이머를 치워서, 그 뒤 사용자가 고른 전략을 지우거나 엉뚱한 안내를 띄우지 않는다
  useEffect(() => {
    if (!target || !awaiting) return
    const timer = window.setTimeout(() => {
      setTarget(null)
      setPicked(null)
      setTimedOut(true)
    }, Math.max(0, target.until - Date.now()))
    return () => window.clearTimeout(timer)
  }, [target, awaiting])

  const blocked = rollout.isPending
    ? '지금 전략을 읽는 중이에요'
    : awaiting
      ? 'Argo CD 가 바뀐 전략을 반영하기를 기다리는 중이에요'
    : switching
      ? '롤링으로 전환하는 중이라 끝난 뒤 바꿀 수 있어요'
      : rolloutInProgress(rollout.data)
        ? `${environment} 에 배포가 진행 중이라 끝난 뒤 바꿀 수 있어요`
        : chosen !== 'ROLLING' && progressiveBlocked
          ? progressiveBlocked
          : chosen === current && chosen !== 'CANARY'
            ? '지금 쓰는 전략이에요'
            : undefined

  const submit = () => {
    setResult(null)
    setTimedOut(false)
    setTarget(null)
    change.mutate(
      { strategy: chosen, preset: chosen === 'CANARY' ? preset : null, manualGate: chosen === 'CANARY' ? manualGate : null },
      {
        onSuccess: (r) => {
          setResult(r)
          if (r.mode === 'COMMIT' && r.strategy !== current) {
            setPicked(r.strategy as Strategy)
            setTarget({ strategy: r.strategy as Strategy, until: Date.now() + STRATEGY_WATCH_LIMIT })
          } else {
            setPicked(null)
          }
        },
        onError: (e) => {
          if (e instanceof ApiError && UNSUPPORTED.has(e.code)) setUnsupported(e.detail)
        },
      },
    )
  }

  return (
    <div className={styles.stack}>
      <Section
        title="배포 전략"
        description={`새 버전을 어떻게 내보낼지 정해요. 모든 환경에 같이 걸리고, 지금 상태는 ${environment} 기준이에요.`}
      >
        {rollout.isPending ? (
          <Skeleton height={96} />
        ) : rollout.isError ? (
          <ErrorView error={rollout.error} onRetry={() => rollout.refetch()} compact />
        ) : (
          <p className={styles.current}>
            지금 전략 <strong>{strategyLabel(current ?? 'ROLLING')}</strong>
          </p>
        )}

        {switching && (
          <div className={strategySwitchView(switching.stage).tone === 'warning' ? styles.warning : styles.info} role="status" data-testid="strategy-switch">
            <strong>{strategySwitchView(switching.stage).label}</strong>
            <span>{strategySwitchView(switching.stage).description}</span>
          </div>
        )}

        <div className={styles.choices} role="radiogroup" aria-label="배포 전략">
          {STRATEGIES.map(({ value, text, icon: Icon }) => {
            const disabled = value !== 'ROLLING' && Boolean(progressiveBlocked)
            return (
              <button
                key={value}
                type="button"
                role="radio"
                aria-checked={chosen === value}
                disabled={disabled}
                title={disabled ? progressiveBlocked : undefined}
                className={cx(styles.choice, chosen === value && styles.choiceOn)}
                onClick={() => setPicked(value)}
              >
                <Icon size={22} aria-hidden="true" />
                <span className={styles.choiceTitle}>
                  {strategyLabel(value)}
                  {current === value && <span className={styles.now}>지금</span>}
                </span>
                <span className={styles.choiceText}>{text}</span>
              </button>
            )
          })}
        </div>

        {chosen === 'CANARY' && (
          <Card className={styles.options}>
            <div className={styles.optionRow}>
              <span className={styles.optionLabel}>단계</span>
              <Segmented
                label="카나리 단계"
                value={preset}
                onChange={setPreset}
                options={[
                  { value: 'STANDARD', label: '표준 20% → 50% → 100%' },
                  { value: 'FAST', label: '빠르게 50% → 100%' },
                ]}
              />
            </div>
            <Switch checked={manualGate} onChange={setManualGate} label="단계마다 멈추기" description="멈춘 단계에서 포털의 다음 단계 버튼을 눌러야 이어 가요" />
          </Card>
        )}

        <p className={styles.hint}>
          {progressiveBlocked ?? '블루그린·카나리는 웹 서비스 앱이고 표준 앱 차트 0.5.0 이상일 때만 쓸 수 있어요. 점진 배포에서 롤링으로 돌아갈 때는 끊김이 없도록 두 단계로 바꿔요.'}
        </p>

        <div className={styles.actions}>
          <GuardedButton access={configure} blockedReason={blocked} loading={change.isPending} onClick={submit}>
            {strategyTo(chosen)} 바꾸기
          </GuardedButton>
        </div>

        {change.isError && (
          <p className={styles.error} role="alert">
            {strategyErrorMessage(change.error)}
          </p>
        )}
        {result && <ResultView result={result} />}
        {awaiting && (
          <p className={styles.info} role="status" data-testid="strategy-awaiting">
            {strategyTo(target?.strategy ?? chosen)} 바뀌기를 기다리는 중이에요. Argo CD 가 동기화하면 위 표시가 바뀌어요.
          </p>
        )}
        {timedOut && !awaiting && current !== (result?.strategy ?? current) && (
          <p className={styles.warning} role="status" data-testid="strategy-sync-wait">
            3분이 지나도 전략 표시가 바뀌지 않았어요. Argo CD 동기화를 기다리는 중일 수 있어요. 잠시 뒤 새로고침하거나 운영자에게 동기화 상태를 확인해 달라고 하세요.
          </p>
        )}
      </Section>
    </div>
  )
}

function ResultView({ result }: { result: ChangeResult }) {
  return (
    <Card className={styles.result} data-testid="strategy-result">
      <strong>
        {result.mode === 'UNCHANGED'
          ? '이미 같은 설정이라 바꾸지 않았어요'
          : result.twoStep
            ? '롤링으로 두 단계 전환을 시작했어요'
            : `${strategyTo(result.strategy)} 바꾸는 ${result.mode === 'PULL_REQUEST' ? 'PR 을 열었어요' : '커밋을 만들었어요'}`}
      </strong>
      {result.mode === 'COMMIT' && result.gitopsCommit && (
        <span>
          GitOps 커밋 <span className="mono">{shortSha(result.gitopsCommit)}</span>. Argo CD 가 동기화하면 반영돼요.
        </span>
      )}
      {result.mode === 'PULL_REQUEST' && result.pullRequestUrl && (
        <a className={styles.link} href={result.pullRequestUrl} target="_blank" rel="noopener noreferrer">
          <ExternalLink size={15} aria-hidden="true" />
          PR 열기
        </a>
      )}
      {result.warnings.length > 0 && (
        <ul className={styles.warnings}>
          {result.warnings.map((w, i) => {
            const v = quotaWarningView(w)
            return (
              <li key={`${w.environment}-${w.resource ?? ''}-${i}`} className={v.tone === 'warning' ? styles.warning : styles.info} data-kind={w.kind}>
                {v.text}
              </li>
            )
          })}
        </ul>
      )}
    </Card>
  )
}

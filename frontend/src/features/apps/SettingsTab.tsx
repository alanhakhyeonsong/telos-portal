import { ExternalLink, Rows3, SplitSquareHorizontal, ToggleRight } from 'lucide-react'
import { useState } from 'react'
import type { Schemas } from '@/api/client'
import { ApiError, errorMessage } from '@/api/errors'
import { useChangeStrategy, useRollout } from '@/api/queries'
import { Card, ErrorView, GuardedButton, Section, Segmented, Skeleton, Switch, cx } from '@/design/components'
import type { Access } from '@/lib/authz'
import { shortSha } from '@/lib/format'
import { quotaWarningView, rolloutInProgress, strategyLabel, strategySwitchView, strategyTo, type Strategy } from '@/lib/rollout'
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
 * 지금 전략과 롤링 전환 상태는 자동 배포 환경의 Rollout 상태로 읽는다. 진행 중이면 바꿀 수 없다(409 ROLLOUT_IN_PROGRESS)
 */
export function SettingsTab({ scope, environment, configure }: { scope: Scope; environment: string; configure: Access }) {
  const rollout = useRollout(scope, environment)
  const change = useChangeStrategy(scope)
  const current = (rollout.data?.strategy ?? null) as Strategy | null
  const [picked, setPicked] = useState<Strategy | null>(null)
  const [preset, setPreset] = useState<Preset>('STANDARD')
  const [manualGate, setManualGate] = useState(true)
  const [result, setResult] = useState<ChangeResult | null>(null)
  const [unsupported, setUnsupported] = useState<string | null>(null)
  const chosen = picked ?? current ?? 'ROLLING'
  const switching = rollout.data?.strategySwitch ?? null
  const progressiveBlocked = unsupported ?? undefined

  const blocked = rollout.isPending
    ? '지금 전략을 읽는 중이에요'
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
    change.mutate(
      { strategy: chosen, preset: chosen === 'CANARY' ? preset : null, manualGate: chosen === 'CANARY' ? manualGate : null },
      {
        onSuccess: (r) => {
          setResult(r)
          setPicked(null)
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
            {errorMessage(change.error)}
          </p>
        )}
        {result && <ResultView result={result} />}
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

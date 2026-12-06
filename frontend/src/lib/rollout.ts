import { ApiError, errorMessage } from '@/api/errors'
import type { Schemas } from '@/api/client'
import type { StatusView } from './status'

/**
 * 점진 배포(블루그린·카나리) 화면 판정 (ADR 0035, docs/api/delivery.md "점진 배포").
 * 허용 상태는 BE RolloutActionUseCase 와 같은 규칙이다. 화면 판정은 비활성·사유에만 쓰고, 실행 가능 여부는 BE 가 다시 본다(409 ROLLOUT_STATE_CONFLICT)
 */
export type Rollout = Schemas['RolloutResponse']
export type RolloutAction = 'ADVANCE' | 'PROMOTE_FULL' | 'ABORT'
export type Strategy = 'ROLLING' | 'BLUE_GREEN' | 'CANARY'

const IN_PROGRESS = new Set(['PAUSED', 'PROGRESSING'])

/** 진행 중(정지 포함). 이때 전략 변경은 409 ROLLOUT_IN_PROGRESS 다 */
export function rolloutInProgress(r: Rollout | null | undefined): boolean {
  return Boolean(r && r.phase && IN_PROGRESS.has(r.phase))
}

export function progressive(r: Rollout | null | undefined): boolean {
  return r?.strategy === 'BLUE_GREEN' || r?.strategy === 'CANARY'
}

/** 상태를 다시 읽는 간격(ms). 진행 중은 빠르게, 사람을 기다리는 정지는 느리게, 끝났으면 멈춘다(false) */
export const ROLLOUT_POLL = { progressing: 5_000, paused: 20_000, switching: 10_000, watching: 15_000, awaitingStrategy: 5_000 } as const

/** 전략 변경 커밋 뒤 Argo CD 동기화로 지금 전략이 바뀌기를 기다리는 상한(ms). 넘으면 감시를 멈추고 안내한다 (계획 fixes L5, I6) */
export const STRATEGY_WATCH_LIMIT = 180_000

/** 전략 변경 커밋 뒤 기다리는 목표. until 은 감시를 멈출 시각(epoch ms) */
export interface StrategyTarget {
  strategy: Strategy
  until: number
}

/** 목표 전략을 아직 기다리는 중. 조회 전략이 목표와 같아졌거나 상한이 지났으면 false */
export function awaitingStrategy(r: Rollout | null | undefined, target: StrategyTarget | null | undefined, now = Date.now()): boolean {
  return Boolean(target && now < target.until && r?.strategy !== target.strategy)
}

/**
 * watch: 이 환경에 아직 끝나지 않은 배포 기록(GITOPS_APPLIED)이 있어 곧 Rollout 이 시작될 수 있다.
 * target: 전략 변경 커밋의 목표 전략. 반영될 때까지(상한 STRATEGY_WATCH_LIMIT) 빠르게 다시 읽는다. 롤링·Healthy 에서도 멈추지 않는다
 */
export function rolloutPollInterval(r: Rollout | null | undefined, watch = false, target: StrategyTarget | null = null, now = Date.now()): number | false {
  if (awaitingStrategy(r, target, now)) return ROLLOUT_POLL.awaitingStrategy
  if (r?.strategySwitch) return ROLLOUT_POLL.switching
  if (r?.phase === 'PROGRESSING') return ROLLOUT_POLL.progressing
  if (r?.phase === 'PAUSED') return ROLLOUT_POLL.paused
  return watch ? ROLLOUT_POLL.watching : false
}

/** 비율 막대 폭(%). 모르면 0, 범위 밖은 자른다 */
export function weightPercent(weight: number | null | undefined): number {
  if (weight === null || weight === undefined || Number.isNaN(weight)) return 0
  return Math.min(100, Math.max(0, Math.round(weight)))
}

/**
 * 카나리 비율 단계 표기 (계획 fixes L4, FX-D3): "20% 단계 (1/3)", 끝나면 "완료 (3/3)", 시작 전 "시작 전 (0/3)".
 * BE 의 weightSteps(마지막 100 포함)·currentWeightStep(지난 비율 단계 수)를 그대로 쓴다. Rollout steps 원형은 해석하지 않는다.
 * 새 필드를 아직 내리지 않는 BE(따로 배포됨)면 옛 표기(canaryStepLabel)로 돌아간다
 */
export function canaryProgressLabel(r: Rollout): string | null {
  const steps = r.weightSteps ?? null
  const passed = r.currentWeightStep ?? null
  if (steps === null || passed === null) return canaryStepLabel(r.currentStep, r.totalSteps)
  if (steps.length === 0) return null
  const total = steps.length
  const n = Math.min(Math.max(passed, 0), total)
  if (n === total) return `완료 (${total}/${total})`
  if (n === 0) return `시작 전 (0/${total})`
  return `${steps[n - 1]}% 단계 (${n}/${total})`
}

/** 옛 카나리 단계 표기(정지 포함 단계 수). currentStep 은 0부터이고 끝나면 totalSteps 와 같다 (Argo Rollouts currentStepIndex) */
export function canaryStepLabel(currentStep: number | null, totalSteps: number | null): string | null {
  if (currentStep === null || totalSteps === null || totalSteps <= 0) return null
  const shown = Math.min(Math.max(currentStep + 1, 1), totalSteps)
  return `${shown}/${totalSteps} 단계`
}

const STRATEGY: Record<string, string> = { ROLLING: '롤링', BLUE_GREEN: '블루그린', CANARY: '카나리' }
export const strategyLabel = (s: string) => STRATEGY[s] ?? s
const STRATEGY_TO: Record<string, string> = { ROLLING: '롤링으로', BLUE_GREEN: '블루그린으로', CANARY: '카나리로' }
/** "~(으)로" 를 붙인 전략 이름 (버튼·결과 문구) */
export const strategyTo = (s: string) => STRATEGY_TO[s] ?? `${s}(으)로`

export function rolloutPhaseView(r: Rollout): StatusView {
  switch (r.phase) {
    case 'HEALTHY':
      return { label: '안정', tone: 'positive' }
    case 'PROGRESSING':
      return { label: '진행 중', tone: 'info', live: true }
    case 'PAUSED':
      return r.strategy === 'BLUE_GREEN' ? { label: '전환 대기', tone: 'warning' } : { label: '정지 · 확인 대기', tone: 'warning' }
    case 'DEGRADED':
      return r.aborted ? { label: '중단됨', tone: 'danger' } : { label: '비정상', tone: 'danger' }
    case null:
      return { label: '없음', tone: 'neutral' }
    default:
      return { label: '알 수 없음', tone: 'neutral' }
  }
}

/**
 * 동작을 지금 할 수 없는 사유. 할 수 있으면 undefined.
 * ADVANCE 카나리 PAUSED, PROMOTE_FULL 카나리 PAUSED·PROGRESSING 또는 블루그린 PAUSED, ABORT 점진 PAUSED·PROGRESSING
 */
export function rolloutActionBlocked(r: Rollout | null | undefined, action: RolloutAction): string | undefined {
  if (!r || !progressive(r)) return '점진 배포 중인 앱이 아니에요'
  const phase = r.phase ?? ''
  switch (action) {
    case 'ADVANCE':
      if (r.strategy !== 'CANARY') return '카나리에서만 단계를 나눠 진행해요'
      return phase === 'PAUSED' ? undefined : '카나리가 정지해 확인을 기다릴 때만 다음 단계로 가요'
    case 'PROMOTE_FULL':
      if (r.strategy === 'BLUE_GREEN') return phase === 'PAUSED' ? undefined : '미리보기가 준비돼 전환을 기다릴 때만 전환해요'
      return IN_PROGRESS.has(phase) ? undefined : '진행 중인 배포가 없어요'
    case 'ABORT':
      return IN_PROGRESS.has(phase) ? undefined : '진행 중인 배포가 없어요'
  }
}

/** 버튼 문구: 블루그린의 끝까지 진행은 "전환" 이다 */
export function rolloutActionLabel(strategy: string, action: RolloutAction): string {
  if (action === 'ADVANCE') return '다음 단계'
  if (action === 'ABORT') return '중단'
  return strategy === 'BLUE_GREEN' ? '전환' : '끝까지 진행'
}

/** 동작마다 필요한 IAM 액션 (BE: ADVANCE·PROMOTE_FULL 은 deploy:Advance, ABORT 는 deploy:Abort) */
export const ROLLOUT_ACTION_PERMISSION: Record<RolloutAction, string> = {
  ADVANCE: 'deploy:Advance',
  PROMOTE_FULL: 'deploy:Advance',
  ABORT: 'deploy:Abort',
}

/** 점진 → 롤링 두 단계 전환 표시 (strategySwitch.stage) */
export function strategySwitchView(stage: string): StatusView & { description: string } {
  if (stage === 'STRATEGY_SWITCH_STALLED')
    return {
      label: '롤링 전환이 멈췄어요',
      tone: 'warning',
      description: '1단계(서비스 연결 넘기기)가 10분 넘게 반영되지 않았어요. Argo CD 동기화 상태를 확인하거나 운영자에게 문의하세요.',
    }
  return {
    label: '롤링으로 전환 중',
    tone: 'info',
    live: true,
    description: '끊김이 없도록 두 단계로 바꿔요. 1단계가 반영되면 포털이 2단계를 이어서 써요.',
  }
}

type QuotaWarning = Schemas['QuotaWarningResponse']

/** 전략 변경 오류 문구. 롤링 전환 전 이전 버전 Pod 정리 대기(409 ROLLOUT_SCALE_DOWN_PENDING)는 기다리면 풀리므로 재시도 안내를 붙인다 */
export function strategyErrorMessage(error: unknown): string {
  if (error instanceof ApiError && error.code === 'ROLLOUT_SCALE_DOWN_PENDING') {
    return `${error.detail}. 보통 30초 안에 정리되니 잠시 뒤 다시 시도해 주세요.`
  }
  return errorMessage(error)
}

/** 전략 변경 경고: 쿼터 부족(INSUFFICIENT)은 경고, 확인 못함(UNVERIFIED, SCALE_DOWN_UNVERIFIED)은 안내 */
export function quotaWarningView(w: QuotaWarning): { tone: 'warning' | 'info'; text: string } {
  if (w.kind === 'SCALE_DOWN_UNVERIFIED') {
    return { tone: 'info', text: `${w.environment}: 이전 버전 Pod 가 정리됐는지 확인하지 못했어요${w.reason ? ` (${w.reason})` : ''}. 전환 직후 잠깐 이전 버전 Pod 로 요청이 갈 수 있어요.` }
  }
  if (w.kind === 'INSUFFICIENT') {
    const amount = [w.required && `필요 ${w.required}`, w.available && `여유 ${w.available}`].filter(Boolean).join(', ')
    return {
      tone: 'warning',
      text: `${w.environment}: ${w.resource ?? '자원'} 쿼터가 모자라요${amount ? ` (${amount})` : ''}. 미리보기 Pod 가 대기에 머물 수 있어요.`,
    }
  }
  return { tone: 'info', text: `${w.environment}: 쿼터 여유를 확인하지 못했어요${w.reason ? ` (${w.reason})` : ''}. 전환 중 Pod 가 두 배로 필요해요.` }
}

/**
 * 이미지 참조를 짧게 (확인 창 문구). digest 가 있으면 `sha256:` 뒤 12자, 없으면 태그, 둘 다 없으면 저장소 이름.
 * 예: harbor/t/web@sha256:abcdef0123456789… → sha256:abcdef012345, harbor/t/web:main-1a2b3c → main-1a2b3c
 */
export function shortImage(ref: string | null | undefined): string | null {
  if (!ref) return null
  const at = ref.indexOf('@')
  if (at >= 0) {
    const digest = ref.slice(at + 1)
    const [algo, hex] = digest.split(':')
    return hex ? `${algo}:${hex.slice(0, 12)}` : digest
  }
  const name = ref.slice(ref.lastIndexOf('/') + 1)
  const colon = name.lastIndexOf(':')
  return colon >= 0 ? name.slice(colon + 1) : name
}

/** 끝까지 진행·전환 확인 창 문구. 전체 트래픽을 새 버전으로 옮기는 되돌리기 어려운 동작이라 환경과 새 이미지를 밝힌다 */
export function promoteConfirmText(r: Rollout, environment: string): { title: string; description: string } {
  const image = shortImage(r.canaryImage)
  const target = image ? `새 이미지 ${image}` : '새 버전'
  if (r.strategy === 'BLUE_GREEN')
    return { title: '새 버전으로 전환할까요?', description: `${environment} 의 운영 트래픽을 모두 ${target} 쪽으로 옮겨요. 전환한 뒤 되돌리려면 롤백(Git)으로 새로 배포해야 해요.` }
  return {
    title: '끝까지 진행할까요?',
    description: `${environment} 의 남은 단계를 건너뛰고 트래픽을 모두 ${target} 쪽으로 옮겨요. 끝난 뒤 되돌리려면 롤백(Git)으로 새로 배포해야 해요.`,
  }
}

/**
 * 비율 불일치 경고 (ADR 0035 실측 함정 1·2): 포털이 읽은 Rollout 비율과 HTTPRoute weight 가 다르다. BE 판정(trafficMismatch)을 그대로 따른다.
 * 경고가 없으면 null
 */
export function trafficMismatchMessage(r: Rollout): string | null {
  if (!r.trafficMismatch) return null
  const route = r.routeCanaryWeight === null ? '알 수 없음' : `${weightPercent(r.routeCanaryWeight)}%`
  return `포털이 읽은 비율(${weightPercent(r.canaryWeight)}%)과 실제 라우트 비율(${route})이 달라요. 정지 중에 라우트 규칙을 바꾸면 Git 값으로 돌아갈 수 있어요. 운영자에게 Argo CD 동기화 설정을 확인해 달라고 하세요.`
}

/**
 * 라우트 미반영 멈춤 경고 (2026-11-30 실측): 카나리인데 HTTPRoute 에 canary backendRef 가 없어 Rollout 이 비율을 바꾸지 못하고 멈췄다.
 * Git 은 맞고 동기화가 라우트를 건너뛴 것이라 운영자가 동기화를 끝내고 다시 시작해야 풀린다. BE 판정(routeNotReady)을 그대로 따른다. 경고가 없으면 null
 */
export function routeNotReadyMessage(r: Rollout): string | null {
  if (!r.routeNotReady) return null
  return 'Git 의 라우트 변경이 아직 반영되지 않아 배포가 멈춰 있어요. 운영자에게 Argo CD 동기화 재시작을 요청하세요.'
}

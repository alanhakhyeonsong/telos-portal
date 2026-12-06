import { describe, expect, it } from 'vitest'
import { ApiError } from '@/api/errors'
import {
  awaitingStrategy,
  canaryProgressLabel,
  canaryStepLabel,
  promoteConfirmText,
  quotaWarningView,
  ROLLOUT_POLL,
  rolloutActionBlocked,
  rolloutActionLabel,
  rolloutInProgress,
  rolloutPhaseView,
  rolloutPollInterval,
  routeNotReadyMessage,
  strategyErrorMessage,
  strategySwitchView,
  shortImage,
  strategyTo,
  trafficMismatchMessage,
  weightPercent,
  type Rollout,
} from './rollout'

const rollout = (over: Partial<Rollout>): Rollout => ({
  strategy: 'CANARY',
  detached: false,
  phase: 'PAUSED',
  aborted: false,
  currentStep: 1,
  totalSteps: 5,
  weightSteps: [20, 50, 100],
  currentWeightStep: 1,
  canaryWeight: 20,
  routeCanaryWeight: 20,
  trafficMismatch: false,
  routeNotReady: false,
  activeRevision: null,
  previewRevision: null,
  previewUrl: null,
  stableImage: 'h/t/web@sha256:aa',
  canaryImage: 'h/t/web@sha256:bb',
  pausedSince: null,
  strategySwitch: null,
  ...over,
})

describe('점진 배포 동작 판정 (BE RolloutActionUseCase 와 같은 허용 상태)', () => {
  it('카나리 정지: 다음 단계·끝까지·중단 모두 할 수 있다', () => {
    const r = rollout({})
    expect(rolloutActionBlocked(r, 'ADVANCE')).toBeUndefined()
    expect(rolloutActionBlocked(r, 'PROMOTE_FULL')).toBeUndefined()
    expect(rolloutActionBlocked(r, 'ABORT')).toBeUndefined()
  })

  it('카나리 진행 중: 다음 단계는 정지일 때만이고, 끝까지·중단은 된다', () => {
    const r = rollout({ phase: 'PROGRESSING' })
    expect(rolloutActionBlocked(r, 'ADVANCE')).toContain('정지')
    expect(rolloutActionBlocked(r, 'PROMOTE_FULL')).toBeUndefined()
    expect(rolloutActionBlocked(r, 'ABORT')).toBeUndefined()
  })

  it('블루그린: 다음 단계는 없고, 전환은 정지(전환 대기)일 때만이다', () => {
    expect(rolloutActionBlocked(rollout({ strategy: 'BLUE_GREEN' }), 'ADVANCE')).toContain('카나리에서만')
    expect(rolloutActionBlocked(rollout({ strategy: 'BLUE_GREEN' }), 'PROMOTE_FULL')).toBeUndefined()
    expect(rolloutActionBlocked(rollout({ strategy: 'BLUE_GREEN', phase: 'PROGRESSING' }), 'PROMOTE_FULL')).toContain('미리보기')
    expect(rolloutActionBlocked(rollout({ strategy: 'BLUE_GREEN', phase: 'PROGRESSING' }), 'ABORT')).toBeUndefined()
  })

  it('끝났거나 중단됐거나 롤링이면 아무 동작도 할 수 없다', () => {
    for (const phase of ['HEALTHY', 'DEGRADED', 'UNKNOWN', null]) {
      const r = rollout({ phase, aborted: phase === 'DEGRADED' })
      expect(rolloutActionBlocked(r, 'ADVANCE'), String(phase)).toBeDefined()
      expect(rolloutActionBlocked(r, 'PROMOTE_FULL'), String(phase)).toBeDefined()
      expect(rolloutActionBlocked(r, 'ABORT'), String(phase)).toBeDefined()
    }
    expect(rolloutActionBlocked(rollout({ strategy: 'ROLLING', phase: null }), 'ABORT')).toBe('점진 배포 중인 앱이 아니에요')
    expect(rolloutActionBlocked(undefined, 'ABORT')).toBe('점진 배포 중인 앱이 아니에요')
  })

  it('버튼 문구: 블루그린의 끝까지 진행은 전환이다', () => {
    expect(rolloutActionLabel('BLUE_GREEN', 'PROMOTE_FULL')).toBe('전환')
    expect(rolloutActionLabel('CANARY', 'PROMOTE_FULL')).toBe('끝까지 진행')
    expect(rolloutActionLabel('CANARY', 'ADVANCE')).toBe('다음 단계')
    expect(rolloutActionLabel('BLUE_GREEN', 'ABORT')).toBe('중단')
  })
})

describe('상태 다시 읽기 간격', () => {
  it('진행 중은 빠르게, 정지는 느리게, 끝나면 멈춘다', () => {
    expect(rolloutPollInterval(rollout({ phase: 'PROGRESSING' }))).toBe(ROLLOUT_POLL.progressing)
    expect(rolloutPollInterval(rollout({ phase: 'PAUSED' }))).toBe(ROLLOUT_POLL.paused)
    expect(ROLLOUT_POLL.paused).toBeGreaterThan(ROLLOUT_POLL.progressing)
    expect(rolloutPollInterval(rollout({ phase: 'HEALTHY' }))).toBe(false)
    expect(rolloutPollInterval(rollout({ phase: 'DEGRADED', aborted: true }))).toBe(false)
    expect(rolloutPollInterval(undefined)).toBe(false)
  })

  it('롤링 전환 중이면 끝난 상태여도 읽고, 끝나지 않은 배포 기록이 있으면 천천히 지켜본다', () => {
    expect(rolloutPollInterval(rollout({ phase: 'HEALTHY', strategySwitch: { stage: 'SWITCHING_TO_ROLLING', requestedAt: null } }))).toBe(ROLLOUT_POLL.switching)
    expect(rolloutPollInterval(rollout({ strategy: 'ROLLING', phase: null }), true)).toBe(ROLLOUT_POLL.watching)
    expect(rolloutPollInterval(undefined, true)).toBe(ROLLOUT_POLL.watching)
  })

  it('전략 변경 커밋 뒤에는 목표 전략이 보일 때까지 롤링·Healthy 여도 빠르게 읽고, 보이거나 3분이 지나면 원래 규칙이다 (I6)', () => {
    const now = 1_000_000
    const target = { strategy: 'CANARY' as const, until: now + 180_000 }
    const rolling = rollout({ strategy: 'ROLLING', phase: null })
    expect(awaitingStrategy(rolling, target, now)).toBe(true)
    expect(rolloutPollInterval(rolling, false, target, now)).toBe(ROLLOUT_POLL.awaitingStrategy)
    // 조회를 아직 못 했어도 기다린다
    expect(rolloutPollInterval(undefined, false, target, now)).toBe(ROLLOUT_POLL.awaitingStrategy)
    // 반영됨
    expect(awaitingStrategy(rollout({ phase: 'HEALTHY' }), target, now)).toBe(false)
    expect(rolloutPollInterval(rollout({ phase: 'HEALTHY' }), false, target, now)).toBe(false)
    // 경계: 상한 시각이 되면 멈춘다
    expect(awaitingStrategy(rolling, target, target.until - 1)).toBe(true)
    expect(awaitingStrategy(rolling, target, target.until)).toBe(false)
    expect(rolloutPollInterval(rolling, false, target, target.until)).toBe(false)
    expect(awaitingStrategy(rolling, null, now)).toBe(false)
  })

  it('진행 중 판정은 PAUSED·PROGRESSING 뿐이다', () => {
    expect(rolloutInProgress(rollout({ phase: 'PAUSED' }))).toBe(true)
    expect(rolloutInProgress(rollout({ phase: 'PROGRESSING' }))).toBe(true)
    expect(rolloutInProgress(rollout({ phase: 'HEALTHY' }))).toBe(false)
    expect(rolloutInProgress(rollout({ phase: null }))).toBe(false)
    expect(rolloutInProgress(null)).toBe(false)
  })
})

describe('비율·단계 표기', () => {
  it('비율은 0~100 정수로 자르고 모르면 0 이다', () => {
    expect(weightPercent(20)).toBe(20)
    expect(weightPercent(0)).toBe(0)
    expect(weightPercent(100)).toBe(100)
    expect(weightPercent(37.6)).toBe(38)
    expect(weightPercent(-5)).toBe(0)
    expect(weightPercent(140)).toBe(100)
    expect(weightPercent(null)).toBe(0)
    expect(weightPercent(Number.NaN)).toBe(0)
  })

  it('카나리 단계는 비율 단계로 보인다: 표준 20% 정지 1/3, 50% 정지 2/3, 끝 3/3 (차트 실측 모양, I5)', () => {
    expect(canaryProgressLabel(rollout({}))).toBe('20% 단계 (1/3)')
    expect(canaryProgressLabel(rollout({ currentWeightStep: 2 }))).toBe('50% 단계 (2/3)')
    expect(canaryProgressLabel(rollout({ currentWeightStep: 3, phase: 'HEALTHY' }))).toBe('완료 (3/3)')
    expect(canaryProgressLabel(rollout({ currentWeightStep: 0, phase: 'PROGRESSING' }))).toBe('시작 전 (0/3)')
    expect(canaryProgressLabel(rollout({ weightSteps: [50, 100], currentWeightStep: 1 }))).toBe('50% 단계 (1/2)')
    // 범위 밖은 자른다
    expect(canaryProgressLabel(rollout({ currentWeightStep: 7 }))).toBe('완료 (3/3)')
    expect(canaryProgressLabel(rollout({ currentWeightStep: -1 }))).toBe('시작 전 (0/3)')
    expect(canaryProgressLabel(rollout({ weightSteps: [] }))).toBeNull()
  })

  it('새 필드를 내리지 않는 BE 면 옛 단계 표기로 돌아간다 (BE·FE 따로 배포)', () => {
    const old = rollout({ weightSteps: null, currentWeightStep: null })
    expect(canaryProgressLabel(old)).toBe('2/5 단계')
    // 필드 자체가 없는 응답
    const legacy: Partial<Rollout> = rollout({})
    delete legacy.weightSteps
    delete legacy.currentWeightStep
    expect(canaryProgressLabel(legacy as Rollout)).toBe('2/5 단계')
  })

  it('옛 단계 표기는 1부터 보이고 끝나면 전체 단계에서 멈춘다', () => {
    expect(canaryStepLabel(0, 5)).toBe('1/5 단계')
    expect(canaryStepLabel(1, 5)).toBe('2/5 단계')
    expect(canaryStepLabel(5, 5)).toBe('5/5 단계')
    expect(canaryStepLabel(9, 5)).toBe('5/5 단계')
    expect(canaryStepLabel(null, 5)).toBeNull()
    expect(canaryStepLabel(1, 0)).toBeNull()
  })
})

describe('상태·경고 문구', () => {
  it('정지는 전략에 따라 문구가 다르고, 중단은 비정상과 구분한다', () => {
    expect(rolloutPhaseView(rollout({ strategy: 'BLUE_GREEN' })).label).toBe('전환 대기')
    expect(rolloutPhaseView(rollout({})).label).toBe('정지 · 확인 대기')
    expect(rolloutPhaseView(rollout({ phase: 'DEGRADED', aborted: true })).label).toBe('중단됨')
    expect(rolloutPhaseView(rollout({ phase: 'DEGRADED' })).label).toBe('비정상')
    expect(rolloutPhaseView(rollout({ phase: 'SOMETHING' })).tone).toBe('neutral')
  })

  it('쿼터 부족은 경고, 확인 못함은 안내다', () => {
    const insufficient = quotaWarningView({ environment: 'alpha-kr1', kind: 'INSUFFICIENT', resource: 'pods', required: '2', available: '1', reason: null })
    expect(insufficient.tone).toBe('warning')
    expect(insufficient.text).toContain('pods 쿼터가 모자라요 (필요 2, 여유 1)')
    const unverified = quotaWarningView({ environment: 'alpha-kr1', kind: 'UNVERIFIED', resource: null, required: null, available: null, reason: '조회 권한 없음' })
    expect(unverified.tone).toBe('info')
    expect(unverified.text).toContain('(조회 권한 없음)')
    expect(quotaWarningView({ environment: 'e', kind: 'INSUFFICIENT', resource: null, required: null, available: null, reason: null }).text).toContain('자원 쿼터가 모자라요.')
  })

  it('롤링 전환 전 정리 확인 못함은 안내다', () => {
    const v = quotaWarningView({ environment: 'alpha-kr1', kind: 'SCALE_DOWN_UNVERIFIED', resource: null, required: null, available: null, reason: '런타임 조회가 꺼져 있습니다' })
    expect(v.tone).toBe('info')
    expect(v.text).toContain('이전 버전 Pod 가 정리됐는지 확인하지 못했어요 (런타임 조회가 꺼져 있습니다)')
  })

  it('이전 버전 Pod 정리 대기 오류는 30초 뒤 재시도를 안내하고, 다른 오류는 서버 문구를 쓴다', () => {
    const pending = new ApiError(409, 'ROLLOUT_SCALE_DOWN_PENDING', '이전 버전 Pod 가 아직 정리되지 않았습니다 (alpha-kr1: ReplicaSet web-aaaa)')
    const text = strategyErrorMessage(pending)
    expect(text).toContain('30초')
    expect(text).toContain('alpha-kr1: ReplicaSet web-aaaa')
    expect(text.match(/정리/g)).toHaveLength(2)
    expect(strategyErrorMessage(new ApiError(409, 'ROLLOUT_IN_PROGRESS', '배포가 진행 중입니다'))).toBe('배포가 진행 중입니다')
  })

  it('롤링 전환이 멈추면 경고, 진행 중이면 안내다', () => {
    expect(strategySwitchView('STRATEGY_SWITCH_STALLED').tone).toBe('warning')
    expect(strategySwitchView('SWITCHING_TO_ROLLING').label).toBe('롤링으로 전환 중')
  })

  it('전략 이름에 받침에 맞는 조사를 붙인다', () => {
    expect(strategyTo('CANARY')).toBe('카나리로')
    expect(strategyTo('BLUE_GREEN')).toBe('블루그린으로')
    expect(strategyTo('X')).toBe('X(으)로')
  })
})

describe('비율 불일치 경고 (trafficMismatch, 실측 함정 1·2)', () => {
  it('BE 가 불일치라고 하면 두 비율을 함께 보인다', () => {
    const text = trafficMismatchMessage(rollout({ canaryWeight: 20, routeCanaryWeight: 100, trafficMismatch: true }))
    expect(text).toContain('포털이 읽은 비율(20%)과 실제 라우트 비율(100%)이 달라요')
  })

  it('불일치가 아니면 비율이 달라 보여도 경고하지 않는다(판정은 BE 가 한다)', () => {
    expect(trafficMismatchMessage(rollout({ canaryWeight: 20, routeCanaryWeight: 20 }))).toBeNull()
    expect(trafficMismatchMessage(rollout({ canaryWeight: 20, routeCanaryWeight: 100, trafficMismatch: false }))).toBeNull()
  })

  it('경계: 라우트 비율을 읽지 못했거나 범위 밖이면 알 수 없음·잘린 값으로 보인다', () => {
    expect(trafficMismatchMessage(rollout({ canaryWeight: 20, routeCanaryWeight: null, trafficMismatch: true }))).toContain('실제 라우트 비율(알 수 없음)')
    expect(trafficMismatchMessage(rollout({ canaryWeight: null, routeCanaryWeight: 150, trafficMismatch: true }))).toContain('포털이 읽은 비율(0%)과 실제 라우트 비율(100%)')
  })
})

describe('라우트 미반영 멈춤 경고 (routeNotReady, 2026-11-30 실측)', () => {
  it('BE 가 멈춤이라고 하면 동기화 재시작을 안내한다', () => {
    const text = routeNotReadyMessage(rollout({ phase: 'PROGRESSING', canaryWeight: 0, routeCanaryWeight: null, routeNotReady: true }))
    expect(text).toContain('Git 의 라우트 변경이 아직 반영되지 않아 배포가 멈춰 있어요')
    expect(text).toContain('동기화 재시작을 요청하세요')
  })

  it('멈춤이 아니면 라우트 비율이 없어도 경고하지 않는다(판정은 BE 가 한다)', () => {
    expect(routeNotReadyMessage(rollout({ routeCanaryWeight: null }))).toBeNull()
  })
})

describe('끝까지 진행·전환 확인 문구', () => {
  const hex = '0123456789abcdef'.repeat(4)

  it('이미지는 digest 면 sha256 뒤 12자, 아니면 태그다', () => {
    expect(shortImage(`harbor.telos.internal/team-a/web@sha256:${hex}`)).toBe('sha256:0123456789ab')
    expect(shortImage('harbor.telos.internal:443/team-a/web:main-1a2b3c')).toBe('main-1a2b3c')
    expect(shortImage('harbor.telos.internal:443/team-a/web')).toBe('web')
    expect(shortImage('web@sha256')).toBe('sha256')
    expect(shortImage(null)).toBeNull()
    expect(shortImage('')).toBeNull()
  })

  it('블루그린은 전환, 카나리는 끝까지 진행이고 환경과 새 이미지를 밝힌다', () => {
    const bg = promoteConfirmText(rollout({ strategy: 'BLUE_GREEN', canaryImage: `h/t/web@sha256:${hex}` }), 'alpha-kr1')
    expect(bg.title).toBe('새 버전으로 전환할까요?')
    expect(bg.description).toContain('alpha-kr1 의 운영 트래픽을 모두 새 이미지 sha256:0123456789ab 쪽으로')
    const canary = promoteConfirmText(rollout({ canaryImage: 'h/t/web:v2' }), 'alpha-kr1')
    expect(canary.title).toBe('끝까지 진행할까요?')
    expect(canary.description).toContain('새 이미지 v2 쪽으로')
  })

  it('새 이미지를 모르면 새 버전이라고만 쓴다', () => {
    expect(promoteConfirmText(rollout({ canaryImage: null }), 'alpha-kr1').description).toContain('모두 새 버전 쪽으로')
  })
})

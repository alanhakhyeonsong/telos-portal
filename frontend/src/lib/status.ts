import type { Schemas } from '@/api/client'
import type { Tone } from '@/design/components'
import { resyncPending } from './rollback'

/** 상태 값 → 화면 문구·색. 모르는 값은 원문을 회색으로 보인다(BE 가 값을 늘려도 화면이 깨지지 않게) */
export interface StatusView {
  label: string
  tone: Tone
  live?: boolean
}

const unknown = (value: string): StatusView => ({ label: value, tone: 'neutral' })

const DELIVERY: Record<string, StatusView> = {
  BUILDING: { label: '빌드 중', tone: 'info', live: true },
  CI_FAILED: { label: '빌드 실패', tone: 'danger' },
  CI_SUCCEEDED: { label: '빌드 완료', tone: 'info' },
  GITOPS_APPLIED: { label: '배포 중', tone: 'info', live: true },
  SYNC_FAILED: { label: '동기화 실패', tone: 'danger' },
  DEGRADED: { label: '비정상', tone: 'warning' },
  DEPLOYED: { label: '배포됨', tone: 'positive' },
  SUPERSEDED: { label: '이전 배포', tone: 'neutral' },
}

/** 배포 기록 단계 순서 (진행 표시) */
export const DELIVERY_STEPS = ['빌드', '이미지', 'GitOps 반영', '배포'] as const

export function deliveryStep(status: string): { step: number; failed: boolean } {
  switch (status) {
    case 'BUILDING':
      return { step: 0, failed: false }
    case 'CI_FAILED':
      return { step: 0, failed: true }
    case 'CI_SUCCEEDED':
      return { step: 1, failed: false }
    case 'GITOPS_APPLIED':
      return { step: 2, failed: false }
    case 'SYNC_FAILED':
    case 'DEGRADED':
      return { step: 3, failed: true }
    default:
      return { step: 4, failed: false }
  }
}

const HEALTH: Record<string, StatusView> = {
  HEALTHY: { label: '정상', tone: 'positive' },
  PROGRESSING: { label: '진행 중', tone: 'info', live: true },
  DEGRADED: { label: '비정상', tone: 'danger' },
  SUSPENDED: { label: '멈춤', tone: 'neutral' },
  MISSING: { label: '없음', tone: 'neutral' },
  UNKNOWN: { label: '알 수 없음', tone: 'neutral' },
}

const SYNC: Record<string, StatusView> = {
  SYNCED: { label: '동기화됨', tone: 'positive' },
  OUT_OF_SYNC: { label: '변경 대기', tone: 'warning' },
  UNKNOWN: { label: '알 수 없음', tone: 'neutral' },
}

const BUILD: Record<string, StatusView> = {
  SUCCESS: { label: '성공', tone: 'positive' },
  FAILURE: { label: '실패', tone: 'danger' },
  ABORTED: { label: '중단됨', tone: 'neutral' },
  UNSTABLE: { label: '불안정', tone: 'warning' },
}

const CONNECTION: Record<string, StatusView> = {
  PULL_REQUEST_OPEN: { label: 'PR 검토 대기', tone: 'info', live: true },
  PULL_REQUEST_CLOSED: { label: 'PR 닫힘', tone: 'neutral' },
  WAITING_RECONCILE: { label: '연결 마무리 필요', tone: 'warning' },
  READY: { label: '연결 완료', tone: 'positive' },
}

/** 팀 등록 상태 (목록 행과 등록 상태 화면). FAILED 는 등록 상태 화면에만 온다(PR 이 병합되지 않고 닫힘) */
const TENANT: Record<string, StatusView> = {
  REGISTERING: { label: '등록 중', tone: 'info', live: true },
  PREPARING: { label: '준비 중', tone: 'warning', live: true },
  READY: { label: '운영', tone: 'positive' },
  FAILED: { label: '등록 실패', tone: 'danger' },
}

/** 등록 단계 상태 (API 계약 status) */
const REGISTRATION_STEP: Record<string, StatusView> = {
  DONE: { label: '완료', tone: 'positive' },
  WAITING: { label: '자동 진행 중', tone: 'info', live: true },
  ACTION_REQUIRED: { label: '할 일 있음', tone: 'warning' },
  FAILED: { label: '실패', tone: 'danger' },
  PENDING: { label: '대기', tone: 'neutral' },
  NOT_APPLICABLE: { label: '해당 없음', tone: 'neutral' },
  UNKNOWN: { label: '확인 불가', tone: 'neutral' },
  MANUAL: { label: '직접 확인', tone: 'special' },
}

const PULL_REQUEST: Record<string, StatusView> = {
  OPEN: { label: '열림', tone: 'info' },
  MERGED: { label: '병합됨', tone: 'positive' },
  CLOSED: { label: '닫힘', tone: 'neutral' },
}

export const tenantState = (s: string) => TENANT[s] ?? unknown(s)
export const registrationStepStatus = (s: string) => REGISTRATION_STEP[s] ?? unknown(s)
export const pullRequestState = (s: string) => PULL_REQUEST[s] ?? unknown(s)
export const deliveryStatus = (s: string) => DELIVERY[s] ?? unknown(s)

/**
 * 배포 기록 하나의 표기. 재동기화 대기(이전 빌드로 되돌린 롤백 커밋이 점진 배포 단계에 있음)는 상태가 DEPLOYED 여도 "배포됨"으로 보이지 않는다.
 * 중단(Degraded)은 경고, 진행·정지는 진행 중이다 (lessons-log 2026-12-06)
 */
export function deliveryView(d: Pick<Schemas['DeliveryResponse'], 'status' | 'sync'>): StatusView {
  if (!resyncPending(d)) return deliveryStatus(d.status)
  return d.sync?.healthStatus === 'DEGRADED' ? { label: '되돌리기 중단', tone: 'warning' } : { label: '되돌리는 중', tone: 'info', live: true }
}
export const healthStatus = (s: string) => HEALTH[s] ?? unknown(s)
export const syncStatus = (s: string) => SYNC[s] ?? unknown(s)
export const connectionState = (s: string) => CONNECTION[s] ?? unknown(s)
export const buildResult = (result: string | null): StatusView => (result === null ? { label: '실행 중', tone: 'info', live: true } : (BUILD[result] ?? unknown(result)))

/** 배포 전: GitOps 도구가 아직 한 번도 동기화하지 못한 환경(첫 빌드 전) */
export const AWAITING_FIRST_DEPLOY: StatusView = { label: '배포 전', tone: 'neutral' }

/** 앱 행의 환경 요약: 배포 전이면 그것을, 아니면 건강 상태를 우선하고 동기화가 밀려 있으면 경고 */
export function environmentView(sync: string, health: string, awaitingFirstDeploy = false): StatusView {
  if (awaitingFirstDeploy) return AWAITING_FIRST_DEPLOY
  const h = healthStatus(health)
  if (h.tone === 'danger' || h.live) return h
  if (sync === 'OUT_OF_SYNC') return syncStatus(sync)
  return h
}

/** Pod 컨테이너 상태 */
export function podView(phase: string | null, ready: boolean): StatusView {
  if (phase === 'Running' && ready) return { label: '실행 중', tone: 'positive' }
  if (phase === 'Running') return { label: '준비 중', tone: 'info', live: true }
  if (phase === 'Pending') return { label: '대기', tone: 'warning', live: true }
  if (phase === 'Succeeded') return { label: '완료', tone: 'neutral' }
  if (phase === 'Failed') return { label: '실패', tone: 'danger' }
  return { label: phase ?? '알 수 없음', tone: 'neutral' }
}

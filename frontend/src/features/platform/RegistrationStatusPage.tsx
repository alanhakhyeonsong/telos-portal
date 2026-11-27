import { Check, CircleHelp, ClipboardCheck, Copy, ExternalLink, Hand, Loader, Minus, Play, RefreshCw, Square, X } from 'lucide-react'
import { useState, type ReactNode } from 'react'
import { useNavigate, useParams } from 'react-router'
import type { Schemas } from '@/api/client'
import { ApiError } from '@/api/errors'
import { REGISTRATION_REFRESH_MS, usePermissions, usePlatformReconcile, useRegistration, type ReconcileOutcome } from '@/api/queries'
import { NotFoundPage } from '@/app/NotFoundPage'
import { Badge, Button, Card, cx, ErrorView, GuardedButton, ListSkeleton, PageHeader, Sheet, StateView, useToast } from '@/design/components'
import { any, check, trn, type Access } from '@/lib/authz'
import { pullRequestState, registrationStepStatus, tenantState } from '@/lib/status'
import { ReconcileError, reconcileResultTitle, ReportView } from './ReconcileViews'
import styles from './RegistrationStatusPage.module.css'

type Step = Schemas['RegistrationStepResponse']
type Action = Schemas['NextActionResponse']

/** 단계 이름과 기본 설명 (API 계약 순서). 서버 detail 이 있으면 그것을 보인다 */
const STEP: Record<string, { title: string; text: string }> = {
  CATALOG_PR: { title: '카탈로그 PR', text: 'telos-gitops 의 등록 PR 을 검토하고 병합해요' },
  BUILD_AREA: { title: '빌드 영역', text: 'Argo CD 가 빌드 네임스페이스와 CI 설정을 만들어요' },
  DEPLOY_PROJECT: { title: '배포 프로젝트', text: 'Argo CD 가 팀 배포 프로젝트를 만들어요' },
  GITOPS_REPOSITORY: { title: 'GitOps 저장소', text: '팀 GitOps 저장소를 만들고 App 을 설치해요' },
  RECONCILE: { title: '대조 적용', text: '프로비저너가 팀 그룹, 레지스트리, 비밀 저장소, 클러스터 오브젝트를 맞춰요' },
  TEAM_ADMINS: { title: '팀 구성원', text: '첫 team-admin 을 Keycloak 팀 그룹에 넣어요' },
}

const ICON: Record<string, ReactNode> = {
  DONE: <Check size={16} />,
  WAITING: <Loader size={16} />,
  ACTION_REQUIRED: <Hand size={16} />,
  FAILED: <X size={16} />,
  NOT_APPLICABLE: <Minus size={16} />,
  UNKNOWN: <CircleHelp size={16} />,
  MANUAL: <ClipboardCheck size={16} />,
}

// 상태별 아이콘 색 클래스. 다른 요소와 이름이 겹치지 않게 icon 접두를 붙인다 (CLAUDE.md §6)
const ICON_CLASS: Record<string, string | undefined> = {
  DONE: styles.iconDone,
  WAITING: styles.iconWaiting,
  ACTION_REQUIRED: styles.iconAction,
  FAILED: styles.iconFailed,
  MANUAL: styles.iconManual,
}

/**
 * 팀 등록 상태 (platform:Read). 서버가 원본(PR, Argo CD, GitHub, 프로비저너)에서 그때 판정한다(TR-D2).
 * 진행 중이면 30초마다 다시 읽는다(서버도 테넌트별 30초 캐시).
 * 5단계(대조)가 RECONCILE 할 일을 주면 포털 적용 버튼이다(TR-b): 확인 창 뒤 테넌트 대조 dryRun=false(platform:Reconcile).
 * 권한이 없으면 버튼은 보이되 꺼지고 사유를 보인다. 프로비저너가 없으면 서버가 버튼 대신 로컬 명령만 준다
 */
export function RegistrationStatusPage() {
  const { tenant = '' } = useParams()
  const navigate = useNavigate()
  const resource = trn.platform()
  const permissions = usePermissions([resource])
  const readable = any(permissions.data, ['platform:Read'], resource)
  const registration = useRegistration(tenant)
  const reconcile = usePlatformReconcile()
  const [confirm, setConfirm] = useState(false)
  const [result, setResult] = useState<ReconcileOutcome | null>(null)

  if (permissions.isPending) return <ListSkeleton rows={3} />
  if (!readable) return <NotFoundPage />
  if (registration.isPending) return <ListSkeleton rows={6} />
  if (registration.error instanceof ApiError && registration.error.code === 'TENANT_NOT_FOUND')
    return (
      <StateView
        emoji="🔍"
        title="등록 기록이 없는 팀이에요"
        description="카탈로그에도 없고 열린 등록 PR 도 없어요."
        action={<Button onClick={() => navigate('/platform')}>테넌트 목록</Button>}
      />
    )
  if (registration.isError) return <ErrorView error={registration.error} onRetry={() => registration.refetch()} />

  const r = registration.data
  const state = tenantState(r.state)
  const live = r.state === 'REGISTERING' || r.state === 'PREPARING'
  const registrable = check(permissions.data, 'platform:RegisterTenant', resource).allowed
  const reconcileAccess = check(permissions.data, 'platform:Reconcile', resource)
  const apply = () =>
    reconcile.mutate(
      { target: { kind: 'tenant', tenant: r.tenant }, dryRun: false },
      {
        onSuccess: (outcome) => {
          setResult(outcome)
          // 서버 등록 상태는 테넌트별 30초 캐시라 바로 바뀌지 않을 수 있다. 결과 창이 적용 결과를 먼저 보인다
          void registration.refetch()
        },
        onSettled: () => setConfirm(false),
      },
    )
  const checkedAt = new Date(registration.dataUpdatedAt).toLocaleTimeString('ko-KR', { hour: '2-digit', minute: '2-digit', second: '2-digit' })

  return (
    <>
      <PageHeader
        back={{ to: '/platform', label: '테넌트·대조' }}
        title={`${r.tenant} 등록`}
        subtitle="단계마다 원본을 다시 읽어 판정해요"
        actions={
          <Button variant="secondary" icon={<RefreshCw size={16} aria-hidden="true" />} loading={registration.isFetching} onClick={() => registration.refetch()}>
            새로 고침
          </Button>
        }
        meta={
          <div className={styles.meta}>
            {/* 상태가 바뀔 때만 읽어 준다 (확인 시각은 30초마다 바뀌어 live 영역 밖에 둔다) */}
            <span role="status" aria-live="polite" aria-atomic="true">
              <Badge tone={state.tone} dot>
                {state.label}
              </Badge>
            </span>
            <span className={styles.checked}>
              {checkedAt} 확인{live ? ` · ${REGISTRATION_REFRESH_MS / 1000}초마다 자동으로 다시 확인해요` : ''}
            </span>
          </div>
        }
      />

      {r.pullRequest && (
        <Card className={styles.pr} data-testid="registration-pr">
          <span>
            등록 PR <strong>#{r.pullRequest.number}</strong>
          </span>
          <Badge tone={pullRequestState(r.pullRequest.state).tone} size="sm">
            {pullRequestState(r.pullRequest.state).label}
          </Badge>
          <ExternalAnchor href={r.pullRequest.url}>PR 열기</ExternalAnchor>
        </Card>
      )}

      {reconcile.isError && <ReconcileError error={reconcile.error} tenant={r.tenant} />}

      <Card className={styles.card}>
        <ol className={styles.steps} aria-label="등록 단계">
          {r.steps.map((s, i) => (
            <StepItem key={s.key} step={s} index={i} reconcile={{ access: reconcileAccess, busy: reconcile.isPending, open: () => setConfirm(true) }} />
          ))}
        </ol>
      </Card>

      <Sheet
        open={confirm}
        onOpenChange={(open) => !open && setConfirm(false)}
        title="대조를 적용할까요?"
        description={`${r.tenant} 의 팀 그룹, 레지스트리, 비밀 저장소, 클러스터 오브젝트를 원하는 상태로 맞춰요. 점검(드라이런)에서 바뀔 것이 있다고 나온 단계예요.`}
        footer={
          <>
            <Button variant="secondary" onClick={() => setConfirm(false)}>
              취소
            </Button>
            <Button loading={reconcile.isPending} onClick={apply}>
              적용
            </Button>
          </>
        }
      />

      <Sheet open={result !== null} onOpenChange={(open) => !open && setResult(null)} wide title={result ? reconcileResultTitle(result) : ''} description="적용 결과예요. 등록 상태는 30초 안에 다시 확인해요.">
        {result?.kind === 'single' && <ReportView report={result.report} />}
      </Sheet>

      {r.state === 'FAILED' && registrable && (
        <div className={styles.retry}>
          <Button variant="weak" onClick={() => navigate('/platform/tenants/new')}>
            다시 등록
          </Button>
        </div>
      )}
    </>
  )
}

/** 대조 적용 버튼 상태 (RECONCILE 할 일) */
interface ReconcileControl {
  access: Access
  busy: boolean
  open: () => void
}

function StepItem({ step, index, reconcile }: { step: Step; index: number; reconcile: ReconcileControl }) {
  const view = registrationStepStatus(step.status)
  const info = STEP[step.key] ?? { title: step.key, text: '' }
  const manual = step.actions.filter((a) => a.kind === 'MANUAL')
  const others = step.actions.filter((a) => a.kind !== 'MANUAL')
  return (
    <li className={cx(styles.step, step.status === 'PENDING' && styles.stepPending)} data-testid={`step-${step.key}`} data-status={step.status}>
      <span className={cx(styles.icon, ICON_CLASS[step.status])} aria-hidden="true">
        {ICON[step.status] ?? index + 1}
      </span>
      <div className={styles.body}>
        <div className={styles.head}>
          <strong>{info.title}</strong>
          <Badge tone={view.tone} size="sm">
            {view.label}
          </Badge>
        </div>
        <p>{step.detail ?? info.text}</p>
        {manual.length > 0 && (
          <ul className={styles.checklist} aria-label={`${info.title} 직접 할 일`}>
            {manual.map((a) => (
              <li key={a.label}>
                <Square size={14} aria-hidden="true" />
                <span>{a.label}</span>
              </li>
            ))}
          </ul>
        )}
        {others.map((a) => (
          <ActionView key={`${a.kind}-${a.label}`} action={a} reconcile={reconcile} />
        ))}
      </div>
    </li>
  )
}

function ActionView({ action, reconcile }: { action: Action; reconcile: ReconcileControl }) {
  const toast = useToast()
  if (action.kind === 'LINK' && action.href) return <ExternalAnchor href={action.href}>{action.label}</ExternalAnchor>
  if (action.kind === 'RECONCILE')
    return (
      <div className={styles.reconcileAction}>
        {/* 권한이 없으면 보이되 꺼지고 사유를 보인다 (§3.13.5). 인가는 BE 가 다시 한다 */}
        <GuardedButton size="sm" access={reconcile.access} loading={reconcile.busy} icon={<Play size={12} aria-hidden="true" />} onClick={reconcile.open}>
          {action.label}
        </GuardedButton>
      </div>
    )
  if (action.kind === 'COMMAND' && action.command) {
    const command = action.command
    const copy = () =>
      navigator.clipboard.writeText(command).then(
        () => toast('명령을 복사했어요', 'success'),
        () => toast('복사하지 못했어요. 직접 선택해 복사해 주세요', 'error'),
      )
    return (
      <div className={styles.command}>
        <span className={styles.commandLabel}>{action.label}</span>
        <div className={styles.commandRow}>
          <code>{command}</code>
          <Button size="sm" variant="ghost" icon={<Copy size={14} aria-hidden="true" />} aria-label={`${action.label} 명령 복사`} onClick={copy} />
        </div>
      </div>
    )
  }
  return <p className={styles.unknownAction}>{action.label}</p>
}

/** 외부 링크(GitHub)는 새 탭, noopener·noreferrer 로 연다 */
function ExternalAnchor({ href, children }: { href: string; children: ReactNode }) {
  return (
    <a className={styles.link} href={href} target="_blank" rel="noopener noreferrer">
      {children}
      <ExternalLink size={12} aria-hidden="true" />
      <span className={styles.srOnly}>(새 탭)</span>
    </a>
  )
}

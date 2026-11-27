import { ExternalLink, Plus, X } from 'lucide-react'
import { useId, useState, type FormEvent } from 'react'
import { Link, useNavigate } from 'react-router'
import { usePermissions, useRegisterTenant, useRegistrationOptions } from '@/api/queries'
import { NotFoundPage } from '@/app/NotFoundPage'
import { Button, Card, ErrorView, ListSkeleton, PageHeader, SelectField, StateView, Switch, TextField } from '@/design/components'
import { any, check, trn } from '@/lib/authz'
import {
  gitopsRepositoryName,
  registrationRejection,
  serverFieldErrors,
  TEAM_ADMINS_MAX,
  tenantIdError,
  validateRegistration,
  type FieldErrors,
  type RegistrationForm,
  type RegistrationRejection,
} from './registration'
import styles from './TenantRegistrationPage.module.css'

type Preset = { name: string; pods: string; requestsCpu: string; requestsMemory: string; limitsMemory: string }

const presetLabel = (p: Preset) => `${p.name} · Pod ${p.pods}, CPU ${p.requestsCpu}, 메모리 ${p.requestsMemory} (상한 ${p.limitsMemory})`

/**
 * 팀 등록 (platform:RegisterTenant, ADR 0032). 입력을 받아 telos-gitops 에 카탈로그 PR 을 연다. 병합은 사람이 한다.
 * 화면 검사는 안내일 뿐이고 최종 판정은 BE 다(400 필드 오류는 같은 칸에 보인다)
 */
export function TenantRegistrationPage() {
  const resource = trn.platform()
  const permissions = usePermissions([resource])
  const readable = any(permissions.data, ['platform:Read'], resource)
  const registrable = check(permissions.data, 'platform:RegisterTenant', resource).allowed
  const options = useRegistrationOptions(readable && registrable)

  if (permissions.isPending) return <ListSkeleton rows={3} />
  if (!readable) return <NotFoundPage />
  if (!registrable)
    return <StateView emoji="🔒" title="팀을 등록할 권한이 없어요" description="플랫폼 운영자에게 platform:RegisterTenant 권한을 요청하세요." />
  if (options.isPending) return <ListSkeleton rows={4} />
  if (options.isError) return <ErrorView error={options.error} onRetry={() => options.refetch()} />
  return <RegistrationFormView idMaxLength={options.data.idMaxLength} presets={options.data.quotaPresets} targets={options.data.targetClusters} />
}

function RegistrationFormView({ idMaxLength, presets, targets }: { idMaxLength: number; presets: Preset[]; targets: string[] }) {
  const navigate = useNavigate()
  const register = useRegisterTenant()
  const [form, setForm] = useState<RegistrationForm>({
    id: '',
    displayName: '',
    quotaPreset: presets[0]?.name ?? '',
    targetClusters: [],
    gitopsRepository: true,
    teamAdmins: [''],
    reason: '',
  })
  const [touched, setTouched] = useState(false)
  const [serverErrors, setServerErrors] = useState<FieldErrors>({})
  const [rejection, setRejection] = useState<RegistrationRejection | null>(null)
  const clusterLegend = useId()
  const adminLegend = useId()
  const reasonId = useId()

  const clientErrors = validateRegistration(form, idMaxLength, presets.map((p) => p.name))
  const errorOf = (field: string) => serverErrors[field] ?? (touched ? clientErrors[field] : undefined)
  // ID 규칙은 입력하는 동안 바로 알려 준다 (빈 값은 제출할 때)
  const idLive = form.id ? tenantIdError(form.id, idMaxLength) : undefined

  const update = <K extends keyof RegistrationForm>(key: K, value: RegistrationForm[K]) => {
    setForm((f) => ({ ...f, [key]: value }))
    // 고친 칸의 서버 오류는 지운다 (목록 칸은 그 칸 전체)
    setServerErrors((e) => Object.fromEntries(Object.entries(e).filter(([field]) => field !== key && !field.startsWith(`${key}[`))))
  }
  const setAdmin = (i: number, value: string) => update('teamAdmins', form.teamAdmins.map((a, j) => (j === i ? value.trim().toLowerCase() : a)))
  const toggleTarget = (cluster: string, on: boolean) =>
    update('targetClusters', on ? targets.filter((t) => t === cluster || form.targetClusters.includes(t)) : form.targetClusters.filter((t) => t !== cluster))

  const submit = (e: FormEvent) => {
    e.preventDefault()
    setTouched(true)
    setRejection(null)
    if (Object.keys(clientErrors).length > 0) return
    register.mutate(
      { ...form, displayName: form.displayName.trim(), reason: form.reason.trim() },
      {
        onSuccess: (r) => navigate(`/platform/tenants/${encodeURIComponent(r.tenant)}/registration`),
        onError: (error) => {
          const fields = serverFieldErrors(error)
          setServerErrors(fields)
          if (Object.keys(fields).length === 0) setRejection(registrationRejection(error))
        },
      },
    )
  }

  return (
    <>
      <PageHeader back={{ to: '/platform', label: '테넌트·대조' }} title="팀 등록" subtitle="플랫폼 카탈로그(telos-gitops)에 팀을 추가하는 PR 을 열어요. 병합 전까지는 아무것도 바뀌지 않아요" />
      <form className={styles.form} onSubmit={submit} noValidate aria-label="팀 등록">
        <TextField
          label="팀 ID"
          value={form.id}
          onChange={(e) => update('id', e.target.value.trim().toLowerCase())}
          autoComplete="off"
          spellCheck={false}
          maxLength={idMaxLength + 10}
          hint={`영문 소문자로 시작, 소문자·숫자·하이픈, ${idMaxLength}자까지. platform, telos- 로 시작하는 이름은 못 써요 (${form.id.length}/${idMaxLength})`}
          error={serverErrors.id ?? idLive ?? errorOf('id')}
        />
        <Card className={styles.notice} role="note">
          <strong>팀 ID 는 나중에 바꿀 수 없어요</strong>
          <p>빌드 네임스페이스 telos-build-{form.id || '<ID>'}, 앱 네임스페이스 app-{form.id || '<ID>'}-…, Keycloak 그룹 tenant-{form.id || '<ID>'} 에 그대로 쓰여요.</p>
        </Card>

        <TextField label="표시 이름" value={form.displayName} onChange={(e) => update('displayName', e.target.value)} placeholder="주문 팀" hint="화면과 PR 에 보이는 이름이에요" error={errorOf('displayName')} />

        <SelectField
          label="빌드 쿼터"
          value={form.quotaPreset}
          onChange={(e) => update('quotaPreset', e.target.value)}
          options={presets.map((p) => ({ value: p.name, label: presetLabel(p) }))}
          hint="빌드 네임스페이스에 걸리는 상한이에요. 프리셋에 없는 값은 PR 에서 직접 고쳐요"
          error={errorOf('quotaPreset')}
        />

        <fieldset className={styles.group} aria-describedby={`${clusterLegend}-hint`}>
          <legend className={styles.legend}>배포 대상 클러스터</legend>
          <div className={styles.checks}>
            {targets.map((t, i) => (
              <label key={t} className={styles.check}>
                <input type="checkbox" checked={form.targetClusters.includes(t)} onChange={(e) => toggleTarget(t, e.target.checked)} aria-invalid={serverErrors[`targetClusters[${i}]`] ? true : undefined} />
                <span>{t}</span>
              </label>
            ))}
            {targets.length === 0 && <span className={styles.hint}>고를 수 있는 대상 클러스터가 없어요</span>}
          </div>
          <FieldMessage id={`${clusterLegend}-hint`} error={firstError(serverErrors, 'targetClusters')} hint="고르지 않으면 프로필의 모든 대상 클러스터에 배포할 수 있어요" />
        </fieldset>

        <div className={styles.group}>
          <Switch
            checked={form.gitopsRepository}
            onChange={(v) => update('gitopsRepository', v)}
            label="팀 GitOps 저장소 사용"
            description={
              form.gitopsRepository ? (
                <>
                  저장소 이름은 <code className={styles.code}>{gitopsRepositoryName(form.id || '<ID>')}</code> 로 정해져요. 병합 뒤 사람이 만들고 App 을 설치해요
                </>
              ) : (
                '저장소 없이 등록하면 앱 배포 프로젝트가 만들어지지 않아요'
              )
            }
          />
          {serverErrors.gitopsRepository && <FieldMessage error={serverErrors.gitopsRepository} />}
        </div>

        <fieldset className={styles.group} aria-describedby={`${adminLegend}-hint`}>
          <legend className={styles.legend}>첫 team-admin (Keycloak 사용자 이름)</legend>
          {form.teamAdmins.map((a, i) => (
            <div key={i} className={styles.adminRow}>
              <TextField label={`team-admin ${i + 1}`} value={a} onChange={(e) => setAdmin(i, e.target.value)} autoComplete="off" spellCheck={false} placeholder="kim" error={errorOf(`teamAdmins[${i}]`)} />
              {form.teamAdmins.length > 1 && (
                <Button variant="ghost" size="sm" className={styles.remove} icon={<X size={16} aria-hidden="true" />} aria-label={`team-admin ${i + 1} 빼기`} onClick={() => update('teamAdmins', form.teamAdmins.filter((_, j) => j !== i))} />
              )}
            </div>
          ))}
          <div>
            <Button variant="weak" size="sm" icon={<Plus size={14} aria-hidden="true" />} disabled={form.teamAdmins.length >= TEAM_ADMINS_MAX} onClick={() => update('teamAdmins', [...form.teamAdmins, ''])}>
              team-admin 추가
            </Button>
          </div>
          <FieldMessage id={`${adminLegend}-hint`} error={errorOf('teamAdmins')} hint={`1명부터 ${TEAM_ADMINS_MAX}명까지. 포털은 사용자를 조회하지 않아요. 그룹 소속은 등록 뒤 Keycloak 에서 추가해요`} />
        </fieldset>

        <div className={styles.group}>
          <label htmlFor={reasonId} className={styles.legend}>
            등록 사유
          </label>
          <textarea
            id={reasonId}
            className={styles.textarea}
            rows={3}
            value={form.reason}
            onChange={(e) => update('reason', e.target.value)}
            placeholder="주문 서비스 이관"
            aria-invalid={errorOf('reason') ? true : undefined}
            aria-describedby={`${reasonId}-hint`}
          />
          <FieldMessage id={`${reasonId}-hint`} error={errorOf('reason')} hint="PR 본문과 감사 기록에 남아요" />
        </div>

        {rejection && <Rejection rejection={rejection} tenant={form.id} />}

        <div className={styles.footer}>
          <Button variant="secondary" size="lg" onClick={() => navigate('/platform')}>
            취소
          </Button>
          <Button size="lg" type="submit" loading={register.isPending}>
            등록 PR 열기
          </Button>
        </div>
      </form>
    </>
  )
}

/** 목록 필드의 오류: 필드 전체 오류가 먼저, 없으면 첫 항목 오류 */
function firstError(errors: FieldErrors, field: string): string | undefined {
  return errors[field] ?? Object.entries(errors).find(([k]) => k.startsWith(`${field}[`))?.[1]
}

function FieldMessage({ id, error, hint }: { id?: string; error?: string; hint?: string }) {
  if (!error && !hint) return null
  return (
    <p id={id} className={error ? styles.fieldError : styles.hint} role={error ? 'alert' : undefined}>
      {error ?? hint}
    </p>
  )
}

function Rejection({ rejection, tenant }: { rejection: RegistrationRejection; tenant: string }) {
  const statusLink = (id: string, text: string) => <Link to={`/platform/tenants/${encodeURIComponent(id)}/registration`}>{text}</Link>
  return (
    <Card className={styles.rejection} role="alert" data-code={rejection.code}>
      <strong>{rejection.title}</strong>
      <p>{rejection.detail}</p>
      <div className={styles.links}>
        {rejection.pullRequestUrl && (
          <a href={rejection.pullRequestUrl} target="_blank" rel="noopener noreferrer">
            열린 등록 PR 보기 <ExternalLink size={12} aria-hidden="true" />
          </a>
        )}
        {(rejection.code === 'REGISTRATION_IN_PROGRESS' || rejection.code === 'TENANT_EXISTS') && tenant && statusLink(tenant, `${tenant} 등록 상태 보기`)}
        {rejection.conflictingTenant && statusLink(rejection.conflictingTenant, `겹치는 팀 ${rejection.conflictingTenant} 보기`)}
      </div>
      {rejection.code === 'CATALOG_WRITE_UNAVAILABLE' && <p>포털 GitHub App 을 telos-gitops 저장소에 설치하면 등록할 수 있어요 (플랫폼 운영 설정).</p>}
      {rejection.code === 'SCM_API_FAILED' && <p>만들던 브랜치는 지웠어요. 잠시 뒤 다시 시도해 주세요.</p>}
      {rejection.traceId && <span className={styles.trace}>문의 번호 {rejection.traceId}</span>}
    </Card>
  )
}

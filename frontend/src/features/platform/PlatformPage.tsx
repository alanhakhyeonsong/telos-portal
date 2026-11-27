import { ExternalLink, Play, Plus, ScanSearch } from 'lucide-react'
import { useState } from 'react'
import { Link, useNavigate } from 'react-router'
import { usePermissions, usePlatformReconcile, useTenants, type ReconcileOutcome, type ReconcileTarget } from '@/api/queries'
import { NotFoundPage } from '@/app/NotFoundPage'
import { Avatar, Badge, Button, Card, ErrorView, GuardedButton, List, ListRow, ListSkeleton, PageHeader, Section, Sheet, StateView } from '@/design/components'
import { any, check, trn } from '@/lib/authz'
import { tenantState } from '@/lib/status'
import styles from './PlatformPage.module.css'
import { ReconcileError, reconcileChanged, reconcileResultTitle, ReportView } from './ReconcileViews'

/**
 * 운영 (platform:*, 운영자만, §3.13.5): 테넌트 목록과 프로비저너 대조. 사용자 앱 화면과 섞지 않는다.
 * 대조는 먼저 점검(드라이런)으로 차이를 보고, 적용은 확인 창을 한 번 더 거친다
 */
export function PlatformPage() {
  const resource = trn.platform()
  const permissions = usePermissions([resource])
  const readable = any(permissions.data, ['platform:Read'], resource)
  const tenants = useTenants(readable)
  const reconcileAccess = check(permissions.data, 'platform:Reconcile', resource)
  const registerAccess = check(permissions.data, 'platform:RegisterTenant', resource)
  const navigate = useNavigate()
  const reconcile = usePlatformReconcile()
  const [last, setLast] = useState<{ target: ReconcileTarget; outcome: ReconcileOutcome } | null>(null)
  const [confirm, setConfirm] = useState<ReconcileTarget | null>(null)

  if (permissions.isPending) return <ListSkeleton rows={3} />
  if (!readable) return <NotFoundPage />

  const run = (target: ReconcileTarget, dryRun: boolean) =>
    reconcile.mutate({ target, dryRun }, { onSuccess: (outcome) => setLast({ target, outcome }), onSettled: () => setConfirm(null) })

  return (
    <>
      <PageHeader
        title="테넌트·대조"
        subtitle="팀별 배포 경계와 프로비저너 대조를 관리해요"
        actions={
          <>
            <GuardedButton variant="secondary" access={reconcileAccess} icon={<ScanSearch size={18} aria-hidden="true" />} loading={reconcile.isPending && reconcile.variables?.target.kind === 'all'} onClick={() => run({ kind: 'all' }, true)}>
              전체 점검
            </GuardedButton>
            {/* 권한이 없으면 보이되 비활성이고 툴팁에 사유를 보인다 (§3.13.5). 인가는 BE 가 다시 한다 */}
            <GuardedButton access={registerAccess} icon={<Plus size={18} aria-hidden="true" />} onClick={() => navigate('/platform/tenants/new')}>
              팀 등록
            </GuardedButton>
          </>
        }
      />

      {reconcile.isError && <ReconcileError error={reconcile.error} tenant={reconcile.variables?.target.kind === 'tenant' ? reconcile.variables.target.tenant : undefined} />}
      {tenants.data && !tenants.data.catalogAvailable && (
        <Card className={styles.notice} role="status">
          <strong>플랫폼 카탈로그를 읽지 못했어요</strong>
          <p>Argo CD 에 있는 팀만 보여요. 등록 중이거나 GitOps 저장소가 없는 팀은 빠졌을 수 있어요.</p>
        </Card>
      )}

      <Section title="테넌트" description={tenants.data ? `${tenants.data.items.length}개 팀` : undefined}>
        {tenants.isPending && <ListSkeleton rows={3} />}
        {tenants.isError && <ErrorView error={tenants.error} onRetry={() => tenants.refetch()} compact />}
        {tenants.data?.items.length === 0 && <StateView compact emoji="🏗️" title="등록된 테넌트가 없어요" />}
        {tenants.data && tenants.data.items.length > 0 && (
          <List inset>
            {tenants.data.items.map((t) => {
              const busy = reconcile.isPending && reconcile.variables?.target.kind === 'tenant' && reconcile.variables.target.tenant === t.tenant
              const state = tenantState(t.state)
              // 등록 중(PR 열림)인 팀은 카탈로그에 아직 없어 대조할 수 없다
              const registering = t.state === 'REGISTERING'
              return (
                <ListRow
                  key={t.tenant}
                  testId={`tenant-${t.tenant}`}
                  leading={<Avatar name={t.tenant} />}
                  title={
                    <span className={styles.rowTitle}>
                      {t.tenant}
                      <Badge tone={state.tone} size="sm" dot={state.live}>
                        {state.label}
                      </Badge>
                    </span>
                  }
                  description={`${t.gitopsRepository ?? '저장소 없음'} · 앱 ${t.apps}개 · ${t.environments.join(', ') || '환경 없음'}`}
                  trailing={
                    <span className={styles.actions}>
                      {registering && t.pullRequestUrl && (
                        <a className={styles.rowLink} href={t.pullRequestUrl} target="_blank" rel="noopener noreferrer">
                          PR <ExternalLink size={12} aria-hidden="true" />
                        </a>
                      )}
                      {t.state !== 'READY' && (
                        <Link className={styles.rowLink} to={`/platform/tenants/${encodeURIComponent(t.tenant)}/registration`}>
                          등록 상태
                        </Link>
                      )}
                      {!registering && (
                        <>
                          <GuardedButton size="sm" variant="secondary" access={reconcileAccess} loading={busy && reconcile.variables?.dryRun} onClick={() => run({ kind: 'tenant', tenant: t.tenant }, true)}>
                            점검
                          </GuardedButton>
                          <GuardedButton size="sm" variant="weak" access={reconcileAccess} icon={<Play size={12} aria-hidden="true" />} onClick={() => setConfirm({ kind: 'tenant', tenant: t.tenant })}>
                            적용
                          </GuardedButton>
                        </>
                      )}
                    </span>
                  }
                />
              )
            })}
          </List>
        )}
      </Section>

      <Sheet
        open={confirm !== null}
        onOpenChange={(open) => !open && setConfirm(null)}
        title="대조를 적용할까요?"
        description={confirm?.kind === 'tenant' ? `${confirm.tenant} 의 팀 그룹, 레지스트리, 비밀 저장소, 클러스터 오브젝트를 원하는 상태로 맞춰요. 먼저 점검으로 차이를 확인하길 권해요.` : undefined}
        footer={
          <>
            <Button variant="secondary" onClick={() => setConfirm(null)}>
              취소
            </Button>
            <Button loading={reconcile.isPending} onClick={() => confirm && run(confirm, false)}>
              적용
            </Button>
          </>
        }
      />

      <Sheet open={last !== null} onOpenChange={(open) => !open && setLast(null)} wide title={last ? reconcileResultTitle(last.outcome) : ''} description={last?.outcome.report.dryRun ? '점검 결과예요. 아직 아무것도 바꾸지 않았어요.' : '적용 결과예요.'}>
        {last?.outcome.kind === 'single' && <ReportView report={last.outcome.report} />}
        {last?.outcome.kind === 'all' && (
          <div className={styles.reports}>
            {last.outcome.report.reports.map((r) => (
              <ReportView key={r.target} report={r} titled />
            ))}
          </div>
        )}
        {last && last.outcome.report.dryRun && last.target.kind !== 'all' && reconcileChanged(last.outcome) && (
          <div className={styles.applyRow}>
            <GuardedButton access={reconcileAccess} onClick={() => { const target = last.target; setLast(null); setConfirm(target) }}>
              이대로 적용하기
            </GuardedButton>
          </div>
        )}
      </Sheet>
    </>
  )
}

import { lazy, Suspense, useMemo } from 'react'
import { useParams, useSearchParams } from 'react-router'
import { useApps, useBuildSource, useMe, usePermissions } from '@/api/queries'
import { NotFoundPage } from '@/app/NotFoundPage'
import { Avatar, Badge, ErrorView, ListSkeleton, PageHeader, Segmented, StateView, StatusDot, TabPanel, Tabs, type TabItem } from '@/design/components'
import { any, check, trn } from '@/lib/authz'
import { environmentView } from '@/lib/status'
import { BuildsTab } from './BuildsTab'
import { DeliveriesTab } from './DeliveriesTab'
import { ImagesTab } from './ImagesTab'
import { RuntimeTab } from './RuntimeTab'
import { SettingsTab } from './SettingsTab'
import styles from './AppDetailPage.module.css'

// 관측 탭은 차트 라이브러리(Recharts)를 쓰므로 탭을 열 때 받는다 (앱 상세 첫 화면을 가볍게)
const ObserveTab = lazy(() => import('./ObserveTab').then((m) => ({ default: m.ObserveTab })))

const READ = {
  deliveries: ['deploy:Read'],
  builds: ['build:Read'],
  images: ['image:Read'],
  runtime: ['runtime:Read'],
  observe: ['observe:ReadMetrics', 'observe:ReadLogs', 'observe:ReadTraces'],
  settings: ['deploy:Read', 'app:Configure'],
}

/**
 * 앱 상세 (§3.13.5): 탭은 그 제품에 허용된 액션이 있을 때만 보인다. 배포·런타임은 환경 TRN, 빌드·이미지는 Management TRN 으로 판정한다.
 * 다른 팀 앱이나 없는 앱은 목록에 없으므로 "찾을 수 없음"이다(존재를 알리지 않는다)
 */
export function AppDetailPage() {
  const { team = '', app = '' } = useParams()
  const [params, setParams] = useSearchParams()
  const apps = useApps()
  const entry = useMemo(() => apps.data?.pages.flatMap((p) => p.items).find((a) => a.tenant === team && a.app === app), [apps.data, team, app])
  const environments = entry?.environments.map((e) => e.environment) ?? []
  const stages = useMe().data?.environments
  const mgmt = trn.managementApp(team, app)
  const resources = [mgmt, ...environments.map((env) => trn.envApp(stages, env, team, app)).filter(Boolean)]
  const permissions = usePermissions(entry ? resources : [])

  const env = environments.includes(params.get('env') ?? '') ? (params.get('env') as string) : environments[0]
  const envTrn = env ? trn.envApp(stages, env, team, app) : ''
  const deployEnv = entry?.environments.find((e) => e.environment === env)?.deployEnv ?? false
  const awaitingFirstDeploy = entry?.environments.find((e) => e.environment === env)?.awaitingFirstDeploy ?? false
  const p = permissions.data
  // 배포 전략은 앱 공통이고 BE 는 CI 자동 배포 환경 TRN 으로 판정한다. 없으면 첫 환경
  const strategyEnv = entry?.environments.find((e) => e.deployEnv)?.environment ?? environments[0]
  const strategyTrn = strategyEnv ? trn.envApp(stages, strategyEnv, team, app) : ''
  // 다른 앱 빌드가 함께 게시하는 앱(alsoPublish)이면 빌드·배포 탭이 게시한 앱으로 안내한다. 빌드 조회 권한이 있을 때만 묻는다
  const buildSource = useBuildSource({ team, app }, any(p, READ.builds, mgmt))
  const publishedBy = buildSource.data?.ownJob === false ? buildSource.data.publishedBy : null
  const tabs: TabItem[] = [
    ...(env && any(p, READ.deliveries, envTrn) ? [{ value: 'deliveries', label: '배포' }] : []),
    ...(any(p, READ.builds, mgmt) ? [{ value: 'builds', label: '빌드' }] : []),
    ...(any(p, READ.images, mgmt) ? [{ value: 'images', label: '이미지' }] : []),
    ...(env && any(p, READ.runtime, envTrn) ? [{ value: 'runtime', label: '런타임' }] : []),
    ...(env && any(p, READ.observe, envTrn) ? [{ value: 'observe', label: '관측' }] : []),
    ...(strategyEnv && any(p, READ.settings, strategyTrn) ? [{ value: 'settings', label: '설정' }] : []),
  ]
  const tab = tabs.some((t) => t.value === params.get('tab')) ? (params.get('tab') as string) : tabs[0]?.value

  const update = (next: Record<string, string>) =>
    setParams(
      (prev) => {
        const merged = new URLSearchParams(prev)
        for (const [k, v] of Object.entries(next)) merged.set(k, v)
        return merged
      },
      { replace: true },
    )

  if (apps.isPending) return <ListSkeleton rows={4} />
  if (apps.isError) return <ErrorView error={apps.error} onRetry={() => apps.refetch()} />
  if (!entry) return <NotFoundPage title="앱을 찾을 수 없어요" />

  const current = entry.environments.find((e) => e.environment === env)
  const view = current && environmentView(current.syncStatus, current.healthStatus, current.awaitingFirstDeploy)
  const scope = { team, app }

  return (
    <>
      <PageHeader
        back={{ to: '/apps', label: '앱' }}
        leading={<Avatar name={app} size={56} />}
        title={app}
        subtitle={`${team} 팀`}
        meta={
          view && (
            <Badge tone={view.tone}>
              <StatusDot tone={view.tone} pulse={view.live} label={view.label} />
              {env} {view.label}
            </Badge>
          )
        }
      />

      {environments.length > 1 && (
        <div className={styles.envBar}>
          <span className={styles.envLabel}>환경</span>
          <Segmented
            label="환경 선택"
            value={env ?? ''}
            onChange={(value) => update({ env: value })}
            options={entry.environments.map((e) => {
              const v = environmentView(e.syncStatus, e.healthStatus, e.awaitingFirstDeploy)
              return { value: e.environment, label: <><StatusDot tone={v.tone} label={v.label} />{e.environment}</> }
            })}
          />
        </div>
      )}

      {permissions.isPending ? (
        <ListSkeleton rows={3} />
      ) : permissions.isError ? (
        <ErrorView error={permissions.error} onRetry={() => permissions.refetch()} />
      ) : !tab ? (
        <StateView emoji="🔒" title="볼 수 있는 정보가 없어요" description="팀 관리자에게 이 앱의 조회 권한을 요청하세요." />
      ) : (
        <Tabs label="앱 정보" value={tab} onValueChange={(value) => update({ tab: value })} items={tabs}>
          {env && (
            <TabPanel value="deliveries">
              <DeliveriesTab
                key={env}
                scope={scope}
                environment={env}
                deployEnv={deployEnv}
                awaitingFirstDeploy={awaitingFirstDeploy}
                permissions={p}
                publishedBy={publishedBy}
                onOpenBuilds={tabs.some((t) => t.value === 'builds') ? () => update({ tab: 'builds' }) : undefined}
              />
            </TabPanel>
          )}
          <TabPanel value="builds">
            <BuildsTab scope={scope} permissions={p} publishedBy={publishedBy} />
          </TabPanel>
          <TabPanel value="images">
            <ImagesTab scope={scope} />
          </TabPanel>
          {env && (
            <TabPanel value="runtime">
              <RuntimeTab scope={scope} environment={env} permissions={p} />
            </TabPanel>
          )}
          {strategyEnv && (
            <TabPanel value="settings">
              <SettingsTab scope={scope} environment={strategyEnv} configure={check(p, 'app:Configure', strategyTrn)} />
            </TabPanel>
          )}
          {env && (
            <TabPanel value="observe">
              <Suspense fallback={<ListSkeleton rows={3} />}>
                <ObserveTab scope={scope} environment={env} permissions={p} />
              </Suspense>
            </TabPanel>
          )}
        </Tabs>
      )}
    </>
  )
}

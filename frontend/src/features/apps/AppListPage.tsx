import { Plus, Search } from 'lucide-react'
import { useMemo, useState } from 'react'
import { useNavigate } from 'react-router'
import type { Schemas } from '@/api/client'
import { useApps, useMe } from '@/api/queries'
import { useNavAccess } from '@/app/AppShell'
import { Avatar, Badge, Button, ErrorView, List, ListRow, ListSkeleton, PageHeader, Section, StateView, StatusDot } from '@/design/components'
import { environmentView } from '@/lib/status'
import styles from './AppListPage.module.css'

type App = Schemas['AppResponse']

/** 앱 목록 (첫 화면, §3.13.5). 범위는 내 팀이고, BE 가 환경마다 deploy:Read 로 보이는 환경만 준다 */
export function AppListPage() {
  const apps = useApps()
  const me = useMe()
  const nav = useNavAccess()
  const navigate = useNavigate()
  const [query, setQuery] = useState('')

  const all = useMemo(() => apps.data?.pages.flatMap((p) => p.items) ?? [], [apps.data])
  const filtered = useMemo(() => {
    const q = query.trim().toLowerCase()
    return q ? all.filter((a) => a.app.includes(q) || a.tenant.includes(q)) : all
  }, [all, query])
  const byTeam = useMemo(() => {
    const groups = new Map<string, App[]>()
    for (const a of filtered) groups.set(a.tenant, [...(groups.get(a.tenant) ?? []), a])
    return [...groups.entries()]
  }, [filtered])

  const canConnect = nav.connectTeams.length > 0
  const connectButton = canConnect && (
    <Button icon={<Plus size={18} aria-hidden="true" />} onClick={() => navigate('/connect')}>
      저장소 연결
    </Button>
  )

  return (
    <>
      <PageHeader
        title="앱"
        subtitle={apps.isSuccess ? (all.length ? `내 팀의 앱 ${all.length}개` : '내 팀의 앱이 여기에 보여요') : '내 팀의 앱을 불러오고 있어요'}
        actions={connectButton}
      />

      {all.length > 5 && (
        <label className={styles.search}>
          <Search size={18} aria-hidden="true" />
          <input value={query} onChange={(e) => setQuery(e.target.value)} placeholder="앱 이름이나 팀으로 찾기" aria-label="앱 찾기" />
        </label>
      )}

      {apps.isPending && <ListSkeleton rows={5} />}
      {apps.isError && <ErrorView error={apps.error} onRetry={() => apps.refetch()} />}

      {apps.isSuccess && all.length === 0 && (
        <StateView
          emoji={me.data?.teams.length ? '🌱' : '👋'}
          title={me.data?.teams.length ? '아직 연결된 앱이 없어요' : '아직 속한 팀이 없어요'}
          description={
            me.data?.teams.length
              ? canConnect
                ? '소스 저장소를 연결하면 빌드와 배포 경로가 자동으로 만들어져요.'
                : '팀 관리자가 저장소를 연결하면 여기에 보여요.'
              : nav.platform
                ? '운영자 계정은 팀 앱 대신 운영 메뉴를 써요.'
                : '팀 관리자에게 팀 초대를 요청하세요.'
          }
          action={canConnect ? connectButton : nav.platform ? <Button variant="secondary" onClick={() => navigate('/platform')}>운영으로 가기</Button> : undefined}
        />
      )}

      {apps.isSuccess && all.length > 0 && filtered.length === 0 && (
        <StateView compact emoji="🔍" title="찾는 앱이 없어요" description={`'${query}' 와 맞는 앱이 없어요.`} />
      )}

      <div className={styles.groups}>
        {byTeam.map(([team, list]) => (
          <Section key={team} title={team} description={`앱 ${list.length}개`}>
            <List inset>
              {list.map((a) => (
                <ListRow
                  key={`${a.tenant}/${a.app}`}
                  testId={`app-row-${a.tenant}-${a.app}`}
                  to={`/apps/${a.tenant}/${a.app}`}
                  leading={<Avatar name={a.app} />}
                  title={a.app}
                  description={
                    a.environments.length === 0
                      ? '배포된 환경이 아직 없어요'
                      : a.environments.every((e) => e.awaitingFirstDeploy)
                        ? '아직 배포 전이에요. 빌드 탭에서 첫 빌드를 실행하세요'
                        : `${a.environments.length}개 환경`
                  }
                  trailing={<EnvironmentSummary app={a} />}
                  chevron
                />
              ))}
            </List>
          </Section>
        ))}
      </div>

      {apps.hasNextPage && (
        <div className={styles.more}>
          <Button variant="secondary" loading={apps.isFetchingNextPage} onClick={() => apps.fetchNextPage()}>
            더 보기
          </Button>
        </div>
      )}
    </>
  )
}

function EnvironmentSummary({ app }: { app: App }) {
  return (
    <span className={styles.envs}>
      {app.environments.map((e) => {
        const view = environmentView(e.syncStatus, e.healthStatus, e.awaitingFirstDeploy)
        return (
          <Badge key={e.environment} tone={view.tone} size="sm">
            <StatusDot tone={view.tone} pulse={view.live} label={view.label} />
            {e.environment}
          </Badge>
        )
      })}
    </span>
  )
}

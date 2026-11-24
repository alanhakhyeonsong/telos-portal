import * as Menu from '@radix-ui/react-dropdown-menu'
import { ChevronDown, LayoutGrid, LogOut, Plus, Server, Users } from 'lucide-react'
import { NavLink, Outlet, useLocation } from 'react-router'
import { useMe, usePermissions } from '@/api/queries'
import { logout } from '@/auth/session'
import { Avatar, cx } from '@/design/components'
import { any, trn } from '@/lib/authz'
import styles from './AppShell.module.css'

/**
 * 메뉴는 권한에서 계산한다 (§3.13.5): 저장소 연결은 repo:Connect, 구성원은 iam:Read 가 있는 팀이 하나라도 있을 때,
 * 운영은 platform:* 일 때만 보인다
 */
export function useNavAccess() {
  const me = useMe()
  const teams = me.data?.teams ?? []
  const resources = [...teams.map(trn.teamConnect), ...teams.map(trn.teamMembers), ...(me.data?.platformRoles.length ? [trn.platform()] : [])]
  const permissions = usePermissions(resources)
  const connectTeams = teams.filter((t) => any(permissions.data, ['repo:Connect'], trn.teamConnect(t)))
  const memberTeams = teams.filter((t) => any(permissions.data, ['iam:Read'], trn.teamMembers(t)))
  const platform = any(permissions.data, ['platform:Read', 'platform:Reconcile'], trn.platform())
  return { connectTeams, memberTeams, platform, ready: !me.isPending && (!permissions.isPending || resources.length === 0) }
}

export function AppShell() {
  const me = useMe()
  const nav = useNavAccess()
  const user = me.data
  return (
    <div className={styles.shell}>
      <header className={styles.topbar}>
        <NavLink to="/apps" className={styles.brand}>
          <span className={styles.logo} aria-hidden="true">
            T
          </span>
          <span className={styles.brandText}>Telos</span>
        </NavLink>
        <nav className={styles.mobileNav} aria-label="주 메뉴 (좁은 화면)">
          <NavItems connect={nav.connectTeams.length > 0} membersTeam={nav.memberTeams[0]} platform={nav.platform} compact />
        </nav>
        {user && (
          <Menu.Root>
            <Menu.Trigger className={styles.userButton} aria-label="내 계정">
              <Avatar name={user.username} size={30} />
              <span className={styles.userName}>{user.username}</span>
              <ChevronDown size={16} aria-hidden="true" />
            </Menu.Trigger>
            <Menu.Portal>
              <Menu.Content className={styles.menu} align="end" sideOffset={8}>
                <div className={styles.menuHead}>
                  <strong>{user.username}</strong>
                  <span>{user.teams.length ? user.teams.join(', ') : '소속 팀 없음'}</span>
                  {user.platformRoles.length > 0 && <span className={styles.role}>{user.platformRoles.join(', ')}</span>}
                </div>
                <Menu.Separator className={styles.menuSep} />
                <Menu.Item className={styles.menuItem} onSelect={() => void logout()}>
                  <LogOut size={16} aria-hidden="true" />
                  로그아웃
                </Menu.Item>
              </Menu.Content>
            </Menu.Portal>
          </Menu.Root>
        )}
      </header>
      <div className={styles.body}>
        <nav className={styles.sidebar} aria-label="주 메뉴">
          <NavItems connect={nav.connectTeams.length > 0} membersTeam={nav.memberTeams[0]} platform={nav.platform} />
        </nav>
        <main className={styles.main}>
          <Outlet />
        </main>
      </div>
    </div>
  )
}

function NavItems({ connect, membersTeam, platform, compact }: { connect: boolean; membersTeam?: string; platform: boolean; compact?: boolean }) {
  // 다른 팀 구성원 화면도 같은 메뉴로 본다 (링크는 첫 팀을 가리킨다)
  const membersActive = useLocation().pathname.endsWith('/members')
  const item = ({ isActive }: { isActive: boolean }) => cx(styles.navItem, compact && styles.navCompact, isActive && styles.active)
  return (
    <>
      <NavLink to="/apps" className={item}>
        <LayoutGrid size={18} aria-hidden="true" />
        <span>앱</span>
      </NavLink>
      {connect && (
        <NavLink to="/connect" className={item}>
          <Plus size={18} aria-hidden="true" />
          <span>저장소 연결</span>
        </NavLink>
      )}
      {membersTeam && (
        <NavLink to={`/teams/${membersTeam}/members`} className={() => item({ isActive: membersActive })}>
          <Users size={18} aria-hidden="true" />
          <span>구성원</span>
        </NavLink>
      )}
      {platform && (
        <>
          {!compact && <div className={styles.navGroup}>운영</div>}
          <NavLink to="/platform" className={item}>
            <Server size={18} aria-hidden="true" />
            <span>테넌트·대조</span>
          </NavLink>
        </>
      )}
    </>
  )
}

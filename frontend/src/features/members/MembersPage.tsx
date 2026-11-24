import { GitPullRequest, Users } from 'lucide-react'
import { useNavigate, useParams } from 'react-router'
import type { Schemas } from '@/api/client'
import { useMembers } from '@/api/queries'
import { useNavAccess } from '@/app/AppShell'
import { NotFoundPage } from '@/app/NotFoundPage'
import { Avatar, Badge, Card, ErrorView, List, ListRow, ListSkeleton, PageHeader, Section, Segmented, StateView } from '@/design/components'
import styles from './MembersPage.module.css'

type Member = Schemas['MemberResponse']

/** 역할 설명 (design.md §3.13.5 기본 역할표). 정책에 새 역할이 생기면 이름만 보인다 */
const ROLE: Record<string, { label: string; text: string }> = {
  'team-admin': { label: '팀 관리자', text: '구성원 변경과 저장소 연결까지 해요' },
  'release-manager': { label: '릴리스 관리자', text: '승격과 Prod 롤백 PR 을 만들어요' },
  developer: { label: '개발자', text: '빌드 실행·중단, Alpha·Beta 롤백, 런타임 로그를 봐요' },
  viewer: { label: '조회자', text: '팀 앱을 모두 볼 수 있어요. 로그는 빼고요' },
}

export const roleLabel = (name: string) => ROLE[name]?.label ?? name

/**
 * 팀 메뉴 > 구성원 (iam:Read, §3.13.5). 원본은 정책 바인딩(telos-gitops iam/bindings/<팀>.yaml)이라 "누가 어떤 역할인가" 를 보인다.
 * 바인딩 대상이 실제로 권한을 받으려면 Keycloak 팀 그룹에도 속해야 한다. 변경은 PR 로만 한다
 */
export function MembersPage() {
  const { team = '' } = useParams()
  const nav = useNavAccess()
  const navigate = useNavigate()
  const members = useMembers(nav.memberTeams.includes(team) ? team : undefined)

  if (!nav.ready) return <ListSkeleton rows={4} />
  if (!nav.memberTeams.includes(team)) return <NotFoundPage />

  const data = members.data
  const byRole = new Map<string, Member[]>()
  for (const m of data?.members ?? []) {
    const top = m.roles[0] ?? '-'
    byRole.set(top, [...(byRole.get(top) ?? []), m])
  }
  const order = [...(data?.roles.map((r) => r.name) ?? []), ...[...byRole.keys()].filter((k) => !data?.roles.some((r) => r.name === k))]

  return (
    <>
      <PageHeader
        title="구성원"
        subtitle={`${team} 팀에서 누가 어떤 역할인지 보여요`}
        meta={
          nav.memberTeams.length > 1 && (
            <Segmented label="팀 선택" value={team} onChange={(t) => navigate(`/teams/${t}/members`)} options={nav.memberTeams.map((t) => ({ value: t, label: t }))} />
          )
        }
      />

      {members.isPending && <ListSkeleton rows={4} />}
      {members.isError && <ErrorView error={members.error} onRetry={() => members.refetch()} />}
      {data && data.members.length === 0 && (
        <StateView emoji="🫥" title="역할을 받은 구성원이 없어요" description={data.policyRevision ? '팀 바인딩 파일에 역할을 추가하면 여기에 보여요.' : '정책을 아직 읽지 못했어요. 잠시 뒤 다시 확인해 주세요.'} />
      )}

      {data && data.members.length > 0 && (
        <div className={styles.stack}>
          {order
            .filter((role) => byRole.has(role))
            .map((role) => (
              <Section key={role} title={<span className={styles.roleTitle}>{roleLabel(role)}<Badge tone="neutral" size="sm">{role}</Badge></span>} description={ROLE[role]?.text}>
                <List inset>
                  {byRole.get(role)?.map((m) => (
                    <ListRow
                      key={`${m.kind}:${m.name}`}
                      testId={`member-${m.kind}-${m.name}`}
                      leading={
                        m.kind === 'GROUP' ? (
                          <span className={styles.groupIcon}>
                            <Users size={20} aria-hidden="true" />
                          </span>
                        ) : (
                          <Avatar name={m.name} />
                        )
                      }
                      title={m.name}
                      description={m.kind === 'GROUP' ? (m.name === data.teamGroup ? '팀 그룹 · 팀 전원' : '그룹') : m.roles.length > 1 ? `역할 ${m.roles.map(roleLabel).join(', ')}` : '사용자'}
                      trailing={
                        m.policies.length > 0 && (
                          <span className={styles.policies}>
                            {m.policies.map((p) => (
                              <Badge key={p} tone="warning" size="sm">
                                제한 {p}
                              </Badge>
                            ))}
                          </span>
                        )
                      }
                    />
                  ))}
                </List>
              </Section>
            ))}

          <Card className={styles.note}>
            <GitPullRequest size={20} aria-hidden="true" className={styles.noteIcon} />
            <div>
              <strong>구성원은 PR 로 바꿔요</strong>
              <p>
                역할은 telos-gitops 의 <code>iam/bindings/{team}.yaml</code> 에서 정해요. 사용자가 실제로 권한을 받으려면 Keycloak 그룹 <code>{data.teamGroup}</code> 에도 속해 있어야 해요. 바뀐 정책은 30초 안에 반영돼요.
              </p>
            </div>
          </Card>
        </div>
      )}
    </>
  )
}

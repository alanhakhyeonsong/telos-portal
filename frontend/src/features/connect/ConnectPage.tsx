import { Briefcase, Check, ExternalLink, Globe, Workflow } from 'lucide-react'
import { useState, type FormEvent } from 'react'
import { useNavigate } from 'react-router'
import type { Schemas } from '@/api/client'
import { ApiError, errorMessage } from '@/api/errors'
import { useConnect } from '@/api/queries'
import { useNavAccess } from '@/app/AppShell'
import { Button, Card, cx, DescriptionList, ListSkeleton, PageHeader, StateView, Switch, TextField } from '@/design/components'
import { appNameError, parseRepository, portError, suggestAppName } from './validation'
import styles from './ConnectPage.module.css'

type Step = 'team' | 'repo' | 'name' | 'workload' | 'review' | 'done'
type Workload = 'SERVICE' | 'WORKER'

const WORKLOADS: Array<{ value: Workload; title: string; text: string; icon: typeof Globe }> = [
  { value: 'SERVICE', title: '웹 서비스', text: 'HTTP 요청을 받는 앱이에요. 주소가 열려요', icon: Globe },
  { value: 'WORKER', title: '백그라운드 작업', text: '요청을 받지 않고 계속 도는 앱이에요', icon: Workflow },
]

/**
 * 저장소 연결 (repo:Connect, team-admin). 한 화면에 질문 하나씩 묻고, 마지막에 팀 GitOps 저장소 PR 을 연다.
 * 저장소 생성과 프로비저너 GitHub App 설치는 사람이 먼저 한다(ADR 0022)
 */
export function ConnectPage() {
  const nav = useNavAccess()
  const navigate = useNavigate()
  const teams = nav.connectTeams
  const [step, setStep] = useState<Step>('team')
  const [team, setTeam] = useState('')
  const [repo, setRepo] = useState('')
  const [name, setName] = useState('')
  const [workload, setWorkload] = useState<Workload>('SERVICE')
  const [port, setPort] = useState('8080')
  const [autoDeploy, setAutoDeploy] = useState(true)
  const [touched, setTouched] = useState(false)
  const chosenTeam = team || (teams.length === 1 ? (teams[0] ?? '') : '')
  const connect = useConnect(chosenTeam)
  const [result, setResult] = useState<Schemas['ConnectResponse']>()

  if (!nav.ready) return <ListSkeleton rows={3} />
  if (teams.length === 0)
    return <StateView emoji="🔒" title="저장소를 연결할 수 있는 팀이 없어요" description="저장소 연결은 팀 관리자만 할 수 있어요. 팀 관리자에게 요청하세요." />

  const current: Step = step === 'team' && teams.length === 1 ? 'repo' : step
  const parsed = parseRepository(repo)
  const nameError = appNameError(name, chosenTeam)
  const portErr = workload === 'SERVICE' ? portError(port) : undefined
  const order: Step[] = [...(teams.length > 1 ? (['team'] as Step[]) : []), 'repo', 'name', 'workload', 'review']
  const index = order.indexOf(current)

  const go = (next: Step) => {
    setTouched(false)
    setStep(next)
  }
  const submitStep = (e: FormEvent) => {
    e.preventDefault()
    setTouched(true)
    if (current === 'team' && chosenTeam) go('repo')
    else if (current === 'repo' && parsed) {
      if (!name) setName(suggestAppName(parsed.name))
      go('name')
    } else if (current === 'name' && !nameError) go('workload')
    else if (current === 'workload' && !portErr) go('review')
  }
  const request = () =>
    connect.mutate(
      {
        app: name,
        sourceRepository: `${parsed?.owner}/${parsed?.name}`,
        environments: [],
        workloadType: workload,
        containerPort: workload === 'SERVICE' ? Number(port) : null,
        autoDeploy,
      },
      {
        onSuccess: (r) => {
          setResult(r)
          setStep('done')
        },
      },
    )

  if (step === 'done' && result)
    return (
      <div className={styles.done}>
        <span className={styles.doneIcon}>
          <Check size={34} aria-hidden="true" />
        </span>
        <h1 className={styles.question}>연결 PR 을 열었어요</h1>
        <p className={styles.help}>
          팀 GitOps 저장소에 <strong>{result.app}</strong> 정의를 추가하는 PR 이에요. 검토하고 병합하면 연결을 마무리할 수 있어요.
        </p>
        <div className={styles.doneActions}>
          <Button
            variant="secondary"
            size="lg"
            full
            icon={<ExternalLink size={18} aria-hidden="true" />}
            onClick={() => window.open(result.pullRequestUrl, '_blank', 'noopener,noreferrer')}
          >
            PR 보기
          </Button>
          <Button size="lg" full onClick={() => navigate(`/apps/${chosenTeam}/${result.app}/connection`)}>
            연결 상태 보기
          </Button>
        </div>
      </div>
    )

  return (
    <>
      <PageHeader back={{ to: '/apps', label: '앱' }} title="저장소 연결" subtitle="소스 저장소를 연결하면 빌드와 배포 경로가 만들어져요" />
      <div className={styles.progress} aria-hidden="true">
        {order.map((s, i) => (
          <span key={s} className={cx(styles.bar, i <= index && styles.barOn)} />
        ))}
      </div>

      <form className={styles.form} onSubmit={submitStep} noValidate>
        {current === 'team' && (
          <>
            <h2 className={styles.question}>어느 팀에 연결할까요?</h2>
            <div className={styles.choices} role="radiogroup" aria-label="팀">
              {teams.map((t) => (
                <button key={t} type="button" role="radio" aria-checked={chosenTeam === t} className={cx(styles.choice, chosenTeam === t && styles.choiceOn)} onClick={() => setTeam(t)}>
                  <Briefcase size={20} aria-hidden="true" />
                  <span className={styles.choiceTitle}>{t}</span>
                </button>
              ))}
            </div>
            {touched && !chosenTeam && <p className={styles.error}>팀을 골라 주세요</p>}
          </>
        )}

        {current === 'repo' && (
          <>
            <h2 className={styles.question}>어떤 저장소를 연결할까요?</h2>
            <TextField
              label="GitHub 저장소"
              autoFocus
              value={repo}
              onChange={(e) => setRepo(e.target.value)}
              placeholder="owner/repository"
              autoComplete="off"
              spellCheck={false}
              hint="owner/name, https 주소, git@ 주소 모두 돼요"
              error={touched && !parsed ? 'GitHub 저장소 주소 형식이 아니에요' : undefined}
            />
            <Card className={styles.note}>
              <strong>먼저 확인해 주세요</strong>
              <ul>
                <li>저장소에 Telos 프로비저너 GitHub App 이 설치돼 있어야 해요</li>
                <li>저장소 루트에 Dockerfile 이 있어야 빌드할 수 있어요</li>
              </ul>
            </Card>
          </>
        )}

        {current === 'name' && (
          <>
            <h2 className={styles.question}>앱 이름을 정해 주세요</h2>
            <TextField
              label="앱 이름"
              autoFocus
              value={name}
              onChange={(e) => setName(e.target.value.toLowerCase())}
              autoComplete="off"
              spellCheck={false}
              hint={`영문 소문자·숫자·하이픈, 40자까지. 주소와 네임스페이스(app-${chosenTeam}-…)에 쓰여요`}
              error={touched ? nameError : undefined}
            />
          </>
        )}

        {current === 'workload' && (
          <>
            <h2 className={styles.question}>어떤 앱인가요?</h2>
            <div className={styles.choices} role="radiogroup" aria-label="앱 형태">
              {WORKLOADS.map(({ value, title, text, icon: Icon }) => (
                <button key={value} type="button" role="radio" aria-checked={workload === value} className={cx(styles.choice, workload === value && styles.choiceOn)} onClick={() => setWorkload(value)}>
                  <Icon size={22} aria-hidden="true" />
                  <span className={styles.choiceTitle}>{title}</span>
                  <span className={styles.choiceText}>{text}</span>
                </button>
              ))}
            </div>
            {workload === 'SERVICE' && (
              <TextField label="컨테이너 포트" inputMode="numeric" value={port} onChange={(e) => setPort(e.target.value)} hint="앱이 요청을 받는 포트예요" error={touched ? portErr : undefined} />
            )}
            <Switch checked={autoDeploy} onChange={setAutoDeploy} label="빌드되면 바로 배포" description="기본 브랜치 빌드가 끝나면 첫 환경에 자동으로 배포해요" />
          </>
        )}

        {current === 'review' && (
          <>
            <h2 className={styles.question}>이대로 연결할까요?</h2>
            <Card>
              <DescriptionList
                items={[
                  { label: '팀', value: chosenTeam },
                  { label: '저장소', value: `${parsed?.owner}/${parsed?.name}` },
                  { label: '앱 이름', value: name },
                  { label: '형태', value: workload === 'SERVICE' ? `웹 서비스 · 포트 ${port}` : '백그라운드 작업' },
                  { label: '자동 배포', value: autoDeploy ? '켜짐' : '꺼짐' },
                  { label: '배포 환경', value: '팀 기본 환경 (첫 환경)' },
                ]}
              />
            </Card>
            <p className={styles.help}>팀 GitOps 저장소에 앱 정의 PR 을 열어요. 병합 전까지는 아무것도 바뀌지 않아요.</p>
            {connect.isError && (
              <p className={styles.error} role="alert">
                {errorMessage(connect.error)}
                {connect.error instanceof ApiError && connect.error.traceId && <span className={styles.trace}>문의 번호 {connect.error.traceId}</span>}
              </p>
            )}
          </>
        )}

        <div className={styles.footer}>
          {index > 0 && (
            <Button variant="secondary" size="lg" onClick={() => go(order[index - 1] as Step)}>
              이전
            </Button>
          )}
          {current === 'review' ? (
            <Button size="lg" loading={connect.isPending} onClick={request}>
              연결 PR 열기
            </Button>
          ) : (
            <Button size="lg" type="submit">
              다음
            </Button>
          )}
        </div>
      </form>
    </>
  )
}

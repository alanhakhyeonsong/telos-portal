import type { Page, Route } from '@playwright/test'

/**
 * 포털 API 흉내. 권한은 design.md §3.13.5 기본 역할표대로 계산한다(BE 평가기의 단순화).
 * 화면 판정만 시험한다. 인가 자체는 BE 시험(MockMvc + 실제 정책)이 맡는다
 */
export type Role = 'viewer' | 'developer' | 'team-admin' | 'operator'

const TEAM = 'team-a'
const NOW = Date.now()
const ago = (min: number) => new Date(NOW - min * 60_000).toISOString()
const sha = (c: string) => c.repeat(40).slice(0, 40)

const READ = ['repo:Read', 'build:Read', 'deploy:Read', 'image:Read', 'runtime:Read', 'iam:Read', 'console:Read']
const OBSERVE = ['observe:ReadMetrics', 'observe:ReadLogs', 'observe:ReadTraces']
const ROLE_ACTIONS: Record<Exclude<Role, 'operator'>, string[]> = {
  // 관측은 지표만 (D7)
  viewer: [...READ, 'observe:ReadMetrics'],
  developer: [...READ, 'build:Run', 'build:Cancel', 'deploy:Rollback', 'deploy:Advance', 'deploy:Abort', 'app:Configure', 'runtime:ReadLogs', ...OBSERVE],
  'team-admin': [
    ...READ,
    'build:Run',
    'build:Cancel',
    'deploy:Rollback',
    'deploy:Promote',
    'deploy:Advance',
    'deploy:Abort',
    'app:Configure',
    'runtime:ReadLogs',
    'repo:Connect',
    'iam:ManageBinding',
    ...OBSERVE,
  ],
}

function allowed(role: Role, resource: string): string[] {
  const m = /^trn:telos:([^:]+):([^:]+):([a-z]+)\/(.+)$/.exec(resource)
  if (!m) return []
  const [, cluster, team, type] = m
  if (type === 'platform') return role === 'operator' ? ['platform:Read', 'platform:Reconcile', 'platform:RegisterTenant'] : []
  if (role === 'operator' || team !== TEAM) return []
  const actions = ROLE_ACTIONS[role]
  // developer 는 prod 롤백·점진 배포 진행·전략 변경이 없다 (§3.13.5, 점진 배포 계획 권한표). 중단은 모든 환경
  const prodDenied = ['deploy:Rollback', 'deploy:Advance', 'app:Configure']
  return role === 'developer' && cluster === 'prod' ? actions.filter((a) => !prodDenied.includes(a)) : actions
}

const apps = [
  {
    tenant: TEAM,
    app: 'web',
    environments: [
      { environment: 'alpha', syncStatus: 'SYNCED', healthStatus: 'HEALTHY', deployEnv: true, awaitingFirstDeploy: false },
      { environment: 'prod', syncStatus: 'OUT_OF_SYNC', healthStatus: 'PROGRESSING', deployEnv: false, awaitingFirstDeploy: false },
    ],
  },
  { tenant: TEAM, app: 'worker', environments: [{ environment: 'alpha', syncStatus: 'SYNCED', healthStatus: 'DEGRADED', deployEnv: true, awaitingFirstDeploy: false }] },
  // 연결은 끝났지만 첫 빌드 전이라 GitOps 도구가 한 번도 동기화하지 못한 앱 (2026-11-28 실측 결함)
  { tenant: TEAM, app: 'gopher-api', environments: [{ environment: 'alpha', syncStatus: 'UNKNOWN', healthStatus: 'HEALTHY', deployEnv: true, awaitingFirstDeploy: true }] },
  // 자기 빌드가 없고 web 빌드가 같은 이미지를 함께 게시하는 앱 (파이프라인 alsoPublish, 예: portal-api → portal-provisioner)
  { tenant: TEAM, app: 'web-sidecar', environments: [{ environment: 'alpha', syncStatus: 'SYNCED', healthStatus: 'HEALTHY', deployEnv: true, awaitingFirstDeploy: false }] },
  // 점진 배포 중인 앱 (ADR 0035): 카나리 20% 정지, 블루그린 전환 대기
  { tenant: TEAM, app: 'canary-web', environments: [{ environment: 'alpha', syncStatus: 'SYNCED', healthStatus: 'SUSPENDED', deployEnv: true, awaitingFirstDeploy: false }] },
  // 카나리 정지 중 라우트 규칙이 바뀌어 HTTPRoute weight 가 Git 값(100)으로 돌아간 앱 (ADR 0035 실측 함정, trafficMismatch)
  { tenant: TEAM, app: 'canary-drift', environments: [{ environment: 'alpha', syncStatus: 'SYNCED', healthStatus: 'SUSPENDED', deployEnv: true, awaitingFirstDeploy: false }] },
  // 롤링 → 카나리 커밋 뒤 동기화가 HTTPRoute 를 건너뛰어 canary backendRef 가 없는 앱 (2026-11-30 실측, routeNotReady)
  { tenant: TEAM, app: 'canary-stalled', environments: [{ environment: 'alpha', syncStatus: 'SYNCED', healthStatus: 'PROGRESSING', deployEnv: true, awaitingFirstDeploy: false }] },
  { tenant: TEAM, app: 'bg-web', environments: [{ environment: 'alpha', syncStatus: 'SYNCED', healthStatus: 'SUSPENDED', deployEnv: true, awaitingFirstDeploy: false }] },
  // 같은 커밋을 다시 빌드해 카나리로 내보내는 중인 앱 (2026-12-06 화면 검증 I1·I2: f515baa 빌드 #16 운영, #17 정지)
  // 카나리가 끝났지만 이전 버전 Pod 정리가 안 끝난 앱: 롤링 전환(detach)은 409 ROLLOUT_SCALE_DOWN_PENDING (2026-12-06 nhncloud 실측)
  { tenant: TEAM, app: 'canary-settling', environments: [{ environment: 'alpha', syncStatus: 'SYNCED', healthStatus: 'HEALTHY', deployEnv: true, awaitingFirstDeploy: false }] },
  { tenant: TEAM, app: 'canary-rebuild', environments: [{ environment: 'alpha', syncStatus: 'SYNCED', healthStatus: 'SUSPENDED', deployEnv: true, awaitingFirstDeploy: false }] },
]

function delivery(commit: string, status: string, minutes: number, build: number) {
  const deployed = ['DEPLOYED', 'SUPERSEDED', 'DEGRADED', 'SYNC_FAILED'].includes(status)
  return {
    tenant: TEAM,
    app: 'web',
    environment: 'alpha',
    commitSha: sha(commit),
    status,
    build: { number: build, result: status === 'BUILDING' ? null : status === 'CI_FAILED' ? 'FAILURE' : 'SUCCESS', startedAt: ago(minutes + 6), finishedAt: status === 'BUILDING' ? null : ago(minutes + 2) },
    // 배포 기록 이미지는 digest·signed 만 있다(DeliveryImageResponse). 이미지 탭 응답(tags 등)과 다르다
    image: status === 'BUILDING' || status === 'CI_FAILED' ? null : { digest: `sha256:${sha(commit)}${sha(commit)}`.slice(0, 71), signed: true },
    gitops: deployed || status === 'GITOPS_APPLIED' ? { revision: sha(commit === 'a' ? 'f' : 'e'), appliedAt: ago(minutes + 1) } : null,
    sync: deployed ? { revision: sha('e'), syncStatus: 'SYNCED', healthStatus: status === 'DEGRADED' ? 'DEGRADED' : 'HEALTHY', observedAt: ago(status === 'DEPLOYED' ? minutes : minutes + 30) } : null,
    deployedAt: deployed ? ago(minutes) : null,
    firstSeenAt: ago(minutes + 6),
    updatedAt: ago(minutes),
  }
}

const TRACE = '4bf92f3577b34da6a3ce929d0e0e4736'
const epoch = (min: number) => Math.floor((NOW - min * 60_000) / 1000)

/** 관측 API 흉내 (observe API 설계). 패널은 앱 지표가 있는 앱(web)만 앱 패널을 쓸 수 있다 */
function observe(rest: string): unknown {
  if (rest.endsWith('/observe/panels'))
    return {
      items: [
        { id: 'requests', title: '요청 수', unit: 'req/s', kind: 'APP', available: true, reason: null },
        { id: 'error-rate', title: '5xx 비율', unit: 'ratio', kind: 'APP', available: true, reason: null },
        { id: 'cpu', title: 'CPU', unit: 'cores', kind: 'RESOURCE', available: true, reason: null },
      ],
    }
  const metric = /\/observe\/metrics\/([a-z-]+)$/.exec(rest)
  if (metric)
    return {
      panel: metric[1],
      unit: metric[1] === 'cpu' ? 'cores' : metric[1] === 'error-rate' ? 'ratio' : 'req/s',
      stepSeconds: 15,
      series: [{ name: metric[1] === 'cpu' ? 'web-7d9c-abcde' : 'SUCCESS', points: [3, 2, 1, 0].map((m) => [epoch(m), m === 1 ? null : 0.2 + m / 10]) }],
    }
  if (rest.endsWith('/observe/alerts'))
    return { items: [{ fingerprint: '0123456789abcdef', alertname: 'KubePodCrashLooping', severity: 'warning', state: 'FIRING', startsAt: ago(12), endsAt: null, summary: 'Pod 재시작 반복', cluster: 'alpha', namespace: 'app-team-a-web' }], nextCursor: null }
  if (rest.includes('/observe/logs'))
    return {
      items: [
        { time: ago(1), pod: 'web-7d9c-abcde', container: 'app', level: 'error', traceId: TRACE, message: 'payment failed', truncated: false },
        { time: ago(2), pod: 'web-7d9c-abcde', container: 'app', level: 'info', traceId: null, message: 'started', truncated: false },
      ],
      nextCursor: null,
    }
  if (rest.endsWith(`/observe/traces/${TRACE}`))
    return {
      traceId: TRACE,
      hiddenSpans: 1,
      spans: [
        { spanId: 'a1', parentSpanId: null, name: 'http post /api/pay', service: 'web', start: ago(1), durationMs: 120, error: true, attributes: { status: '500' } },
        { spanId: 'b2', parentSpanId: 'a1', name: 'db select', service: 'web', start: ago(1), durationMs: 40, error: false, attributes: {} },
      ],
    }
  if (rest.includes('/observe/traces')) return { items: [{ traceId: TRACE, rootName: 'http post /api/pay', start: ago(1), durationMs: 120 }] }
  if (rest.includes('/comparison'))
    return {
      deployedAt: ago(20),
      windowMinutes: 30,
      afterComplete: false,
      signals: [
        { id: 'requests', unit: 'req/s', before: 2, after: 2.1 },
        { id: 'error-rate', unit: 'ratio', before: 0.001, after: 0.08 },
        { id: 'latency', unit: 's', before: 0.1, after: 0.11 },
        { id: 'restarts', unit: 'count', before: 0, after: 0 },
      ],
      alerts: [],
    }
  return null
}

const deliveries = [delivery('d', 'BUILDING', 1, 42), delivery('c', 'DEPLOYED', 20, 41), delivery('b', 'CI_FAILED', 90, 40), delivery('a', 'DEPLOYED', 300, 39)]
/** 점진 배포 앱: 새 커밋 d 가 Git 에 반영돼 Rollout 이 정지했다. 지금 배포는 c 라 롤백 기본 대상은 c 다(RollbackPlanner Git 앞섬 규칙) */
const progressiveDeliveries = [delivery('d', 'GITOPS_APPLIED', 2, 44), delivery('c', 'DEPLOYED', 20, 43), delivery('a', 'DEPLOYED', 300, 39)]
/** 같은 커밋 f 재빌드: #17 이 정지 중(GITOPS_APPLIED), 운영은 #16. 기록은 빌드 단위라 따로 보이고 롤백 기본 대상은 #16 이다 (FX-D1) */
const rebuildDeliveries = [delivery('f', 'GITOPS_APPLIED', 2, 17), delivery('f', 'DEPLOYED', 20, 16), delivery('f', 'DEPLOYED', 60, 15), delivery('7', 'DEPLOYED', 300, 12)]
/** 중단 응답의 롤백 대상 (BE RollbackPlanner 결과): 앱마다 지금 배포 기록의 커밋·빌드 */
const ABORT_TARGET: Record<string, { commit: string; build: number }> = { 'canary-rebuild': { commit: 'f', build: 16 } }

const IMAGE = 'harbor.telos.internal/team-a/web@sha256:'
type RolloutState = Record<string, unknown> & { strategy: string; phase: string | null; aborted: boolean }

/**
 * 카나리 표준 프리셋의 실제 모양 (차트 0.6.0, 2026-12-06 실측): steps 는 setWeight 20, pause, setWeight 50, pause 넷이고 100% 는 암묵이다.
 * currentStepIndex 는 20% 정지 1, 50% 정지 3, 끝 4. BE 는 비율 단계 [20, 50, 100] 과 지난 비율 단계 수를 함께 준다
 */
const CANARY_STANDARD = { totalSteps: 4, weightSteps: [20, 50, 100] } as const

/** Rollout 상태 흉내 (GET .../rollout). 앱마다 처음 상태이고 동작(POST .../rollout/actions)이 바꾼다 */
function initialRollout(app: string): RolloutState {
  const base = {
    detached: false,
    aborted: false,
    currentStep: null,
    totalSteps: null,
    weightSteps: null,
    currentWeightStep: null,
    canaryWeight: null,
    routeCanaryWeight: null,
    trafficMismatch: false,
    routeNotReady: false,
    activeRevision: null,
    previewRevision: null,
    previewUrl: null,
    stableImage: null,
    canaryImage: null,
    pausedSince: null,
    strategySwitch: null,
  }
  if (app === 'canary-web' || app === 'canary-rebuild')
    return { ...base, strategy: 'CANARY', phase: 'PAUSED', currentStep: 1, ...CANARY_STANDARD, currentWeightStep: 1, canaryWeight: 20, routeCanaryWeight: 20, stableImage: `${IMAGE}${sha('c')}`, canaryImage: `${IMAGE}${sha('d')}`, pausedSince: ago(2) }
  if (app === 'canary-settling')
    return { ...base, strategy: 'CANARY', phase: 'HEALTHY', currentStep: 5, ...CANARY_STANDARD, currentWeightStep: 3, canaryWeight: 100, routeCanaryWeight: 100, stableImage: `${IMAGE}${sha('d')}` }
  if (app === 'canary-drift') return { ...initialRollout('canary-web'), routeCanaryWeight: 100, trafficMismatch: true }
  if (app === 'canary-stalled')
    return { ...base, strategy: 'CANARY', phase: 'PROGRESSING', currentStep: 0, ...CANARY_STANDARD, currentWeightStep: 0, canaryWeight: 0, stableImage: `${IMAGE}${sha('c')}`, canaryImage: `${IMAGE}${sha('d')}`, routeNotReady: true }
  if (app === 'bg-web')
    return {
      ...base,
      strategy: 'BLUE_GREEN',
      phase: 'PAUSED',
      activeRevision: '7d9c5b',
      previewRevision: '84f1aa',
      previewUrl: 'https://bg-web-preview.team-a.apps.telos.internal',
      stableImage: `${IMAGE}${sha('c')}`,
      canaryImage: `${IMAGE}${sha('d')}`,
      pausedSince: ago(3),
    }
  return { ...base, strategy: 'ROLLING', phase: null }
}

/** BE RolloutActionUseCase 와 같은 허용 상태. 맞지 않으면 null (409) */
function applyAction(r: RolloutState, action: string): RolloutState | null {
  const settled = { phase: 'HEALTHY', currentStep: r.totalSteps, currentWeightStep: r.weightSteps ? (r.weightSteps as number[]).length : null, canaryWeight: r.strategy === 'CANARY' ? 100 : null, routeCanaryWeight: r.strategy === 'CANARY' ? 100 : null, pausedSince: null }
  if (action === 'ADVANCE' && r.strategy === 'CANARY' && r.phase === 'PAUSED') return { ...r, currentStep: 3, currentWeightStep: 2, canaryWeight: 50, routeCanaryWeight: 50, pausedSince: ago(0) }
  if (action === 'PROMOTE_FULL' && (r.phase === 'PAUSED' || (r.strategy === 'CANARY' && r.phase === 'PROGRESSING')))
    return { ...r, ...settled, stableImage: r.canaryImage, canaryImage: null, activeRevision: r.previewRevision }
  if (action === 'ABORT' && (r.phase === 'PAUSED' || r.phase === 'PROGRESSING'))
    return { ...r, phase: 'DEGRADED', aborted: true, canaryWeight: r.strategy === 'CANARY' ? 0 : null, routeCanaryWeight: r.strategy === 'CANARY' ? 0 : null, pausedSince: null }
  return null
}

const CATALOG_PR = 'https://github.com/o/telos-gitops/pull'

/** 팀 등록 상태 흉내 (API 계약 GET /api/platform/tenants/{id}/registration). 없는 팀은 null (404 TENANT_NOT_FOUND) */
function registration(tenant: string): unknown {
  const step = (key: string, status: string, detail: string | null, actions: unknown[] = []) => ({ key, status, detail, actions })
  const manual = (label: string) => ({ kind: 'MANUAL', label, href: null, command: null })
  const link = (label: string, href: string) => ({ kind: 'LINK', label, href, command: null })
  const command = (label: string, cmd: string) => ({ kind: 'COMMAND', label, href: null, command: cmd })
  const admins = step('TEAM_ADMINS', 'MANUAL', null, [manual(`Keycloak 그룹 tenant-${tenant} 에 kim 추가`)])
  // 원격 프로비저너가 연결된 포털 (TR-b): 점검에서 바뀔 것이 있으면 포털 적용 버튼과 로컬 명령. team-busy 는 적용이 409, team-down 은 503 이다
  if (['team-apply', 'team-busy', 'team-down'].includes(tenant))
    return {
      tenant,
      state: 'PREPARING',
      pullRequest: { number: 14, url: `${CATALOG_PR}/14`, state: 'MERGED' },
      steps: [
        step('CATALOG_PR', 'DONE', null),
        step('BUILD_AREA', 'DONE', null),
        step('DEPLOY_PROJECT', 'DONE', null),
        step('GITOPS_REPOSITORY', 'DONE', null),
        step('RECONCILE', 'ACTION_REQUIRED', '대조를 적용하면 바뀌는 것이 있습니다', [
          { kind: 'RECONCILE', label: '포털에서 대조 적용', href: null, command: null },
          command('로컬 대조 적용', `make provision TARGET=tenants/${tenant} DRY_RUN=false`),
        ]),
        admins,
      ],
    }
  if (tenant === 'team-order')
    return {
      tenant,
      state: 'REGISTERING',
      pullRequest: { number: 12, url: `${CATALOG_PR}/12`, state: 'OPEN' },
      steps: [
        step('CATALOG_PR', 'ACTION_REQUIRED', 'PR 리뷰·병합이 필요해요', [link('PR 리뷰·병합', `${CATALOG_PR}/12`)]),
        step('BUILD_AREA', 'PENDING', null),
        step('DEPLOY_PROJECT', 'PENDING', null),
        step('GITOPS_REPOSITORY', 'PENDING', null),
        step('RECONCILE', 'PENDING', null),
        admins,
      ],
    }
  if (tenant === 'team-new')
    return {
      tenant,
      state: 'PREPARING',
      pullRequest: { number: 11, url: `${CATALOG_PR}/11`, state: 'MERGED' },
      steps: [
        step('CATALOG_PR', 'DONE', null),
        step('BUILD_AREA', 'WAITING', 'Argo CD 동기화 대기'),
        step('DEPLOY_PROJECT', 'DONE', null),
        step('GITOPS_REPOSITORY', 'ACTION_REQUIRED', '저장소가 아직 없거나 포털 App 이 설치되지 않았어요', [
          manual('저장소 telos-gitops-team-new 생성 (private, README 로 main 생성)'),
          link('포털 App 설치', 'https://github.com/apps/telos-portal/installations/new'),
        ]),
        step('RECONCILE', 'UNKNOWN', '이 포털 실행에는 프로비저너가 없어요', [command('로컬 대조 적용', 'make provision TARGET=tenants/team-new DRY_RUN=false')]),
        admins,
      ],
    }
  if (tenant === 'team-closed')
    return {
      tenant,
      state: 'FAILED',
      pullRequest: { number: 9, url: `${CATALOG_PR}/9`, state: 'CLOSED' },
      steps: [
        step('CATALOG_PR', 'FAILED', 'PR 이 병합되지 않고 닫혔어요. 다시 등록하세요'),
        step('BUILD_AREA', 'PENDING', null),
        step('DEPLOY_PROJECT', 'NOT_APPLICABLE', null),
        step('GITOPS_REPOSITORY', 'NOT_APPLICABLE', null),
        step('RECONCILE', 'PENDING', null),
        admins,
      ],
    }
  return null
}

/** 팀 등록 요청 흉내. 거절 시나리오는 팀 ID 로 고른다 */
function register(body: { id?: string }): { status: number; body: Record<string, unknown> } {
  const problem = (status: number, code: string, detail: string, extra: Record<string, unknown> = {}) => ({ status, body: { status, code, detail, traceId: 'trace-e2e', ...extra } })
  switch (body.id) {
    case 'team-order':
      return problem(409, 'REGISTRATION_IN_PROGRESS', '이 팀의 등록 PR 이 이미 열려 있습니다. 병합하거나 닫은 뒤 다시 요청하세요', { pullRequestUrl: `${CATALOG_PR}/12` })
    case 'team-a-api':
      return problem(409, 'TENANT_ID_CONFLICT', '팀 ID 가 다른 팀 team-a 와 접두로 겹칩니다', { conflictingTenant: 'team-a' })
    case 'team-nogit':
      return problem(503, 'CATALOG_WRITE_UNAVAILABLE', '포털 GitHub App 이 플랫폼 카탈로그 저장소에 설치되어 있지 않아 등록 PR 을 열 수 없습니다')
    case 'team-bad':
      return problem(400, 'VALIDATION_FAILED', '입력 값이 규칙에 맞지 않습니다', {
        errors: [
          { field: 'displayName', message: '표시 이름은 64자 이하여야 합니다' },
          { field: 'teamAdmins[0]', message: 'Keycloak 사용자 이름 형식이 아닙니다' },
        ],
      })
    default:
      return { status: 201, body: { tenant: body.id, pullRequest: { number: 13, url: `${CATALOG_PR}/13`, state: 'OPEN' } } }
  }
}

export interface MockOptions {
  /** 운영자의 platform 액션을 바꾼다 (기본 Read, Reconcile, RegisterTenant) */
  platformActions?: string[]
  /** 테넌트 목록에 X-Telos-Catalog: UNAVAILABLE 을 붙이고 카탈로그 행을 뺀다 */
  catalogUnavailable?: boolean
}

export interface Recorded {
  method: string
  path: string
  body: unknown
}

/** 역할로 API 를 흉내 내고 상태를 바꾸는 요청을 기록한다. role 이 null 이면 로그인 전(401) */
export async function mockApi(page: Page, role: Role | null, options: MockOptions = {}): Promise<Recorded[]> {
  const recorded: Recorded[] = []
  const rollouts = new Map<string, RolloutState>()
  const rolloutOf = (app: string) => rollouts.get(app) ?? initialRollout(app)
  const pendingStrategy = new Map<string, { strategy: string; staleReads: number }>()
  await page.context().addCookies([{ name: 'XSRF-TOKEN', value: 'csrf-test', url: 'http://127.0.0.1:5179' }])
  // 경로가 /api/ 로 시작하는 요청만 (개발 서버의 /src/api/*.ts 모듈은 건드리지 않는다)
  await page.route((u) => u.pathname.startsWith('/api/'), async (route: Route) => {
    const req = route.request()
    const url = new URL(req.url())
    const path = url.pathname
    const json = (body: unknown, status = 200) => route.fulfill({ status, contentType: 'application/json', body: JSON.stringify(body) })
    const problem = (status: number, code: string, detail: string) =>
      route.fulfill({ status, contentType: 'application/problem+json', body: JSON.stringify({ status, code, detail, traceId: 'trace-e2e' }) })

    if (req.method() !== 'GET') {
      if (req.headers()['x-xsrf-token'] !== 'csrf-test') return problem(403, 'CSRF_INVALID', 'CSRF')
      recorded.push({ method: req.method(), path, body: req.postDataJSON?.() ?? null })
    }
    if (!role) return problem(401, 'UNAUTHENTICATED', '로그인이 필요합니다')

    const teams = role === 'operator' ? [] : [TEAM]
    if (path === '/api/me')
      return json({ subject: `sub-${role}`, username: role === 'team-admin' ? 'admin' : role, teams, platformRoles: role === 'operator' ? ['OPERATOR'] : [], environments: { mgmt: 'mgmt', alpha: 'alpha', beta: 'beta', prod: 'prod' } })
    if (path === '/api/me/permissions') {
      const resources = url.searchParams.getAll('resource')
      return json({
        subject: `sub-${role}`,
        teams,
        policyRevision: 'abc',
        ttlSeconds: 60,
        products: {},
        resources: resources.map((r) => ({ resource: r, allowed: r.includes(':platform/') && options.platformActions ? options.platformActions : allowed(role, r), denied: [] })),
      })
    }
    if (path === '/api/apps') return json({ items: role === 'operator' ? [] : apps, nextCursor: null })
    if (path.startsWith('/api/platform/') && role !== 'operator') return problem(403, 'ACCESS_DENIED', '권한 없음')
    if (path === '/api/platform/tenants' && req.method() === 'POST') {
      const result = register(req.postDataJSON() as { id?: string })
      return route.fulfill({ status: result.status, contentType: result.status >= 400 ? 'application/problem+json' : 'application/json', body: JSON.stringify(result.body) })
    }
    if (path === '/api/platform/tenants') {
      const ready = { tenant: 'team-a', gitopsRepository: 'o/telos-gitops-team-a', environments: ['alpha'], apps: 2, state: 'READY', pullRequestUrl: null }
      const catalog = [
        { tenant: 'team-new', gitopsRepository: null, environments: [], apps: 0, state: 'PREPARING', pullRequestUrl: null },
        { tenant: 'team-order', gitopsRepository: null, environments: [], apps: 0, state: 'REGISTERING', pullRequestUrl: `${CATALOG_PR}/12` },
      ]
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        headers: options.catalogUnavailable ? { 'X-Telos-Catalog': 'UNAVAILABLE' } : {},
        body: JSON.stringify({ items: options.catalogUnavailable ? [ready] : [ready, ...catalog], nextCursor: null }),
      })
    }
    if (path === '/api/platform/tenant-registration/options')
      return json({
        idMaxLength: 42,
        quotaPresets: [
          { name: 'small', pods: '2', requestsCpu: '2', requestsMemory: '3Gi', limitsMemory: '5Gi' },
          { name: 'medium', pods: '4', requestsCpu: '4', requestsMemory: '6Gi', limitsMemory: '10Gi' },
        ],
        targetClusters: ['alpha-kr1', 'beta-kr1'],
      })
    const status = /^\/api\/platform\/tenants\/([^/]+)\/registration$/.exec(path)
    if (status) {
      const body = registration(status[1] ?? '')
      return body ? json(body) : problem(404, 'TENANT_NOT_FOUND', '등록되지 않은 팀입니다')
    }
    if (path === '/api/platform/tenants/team-busy/reconcile')
      return route.fulfill({
        status: 409,
        contentType: 'application/problem+json',
        body: JSON.stringify({ status: 409, code: 'RECONCILE_IN_PROGRESS', detail: '다른 대조 적용이 진행 중입니다 (보유자 local:alice). 끝난 뒤 다시 요청하세요', holder: 'local:alice', traceId: 'trace-e2e' }),
      })
    if (path === '/api/platform/tenants/team-down/reconcile') return problem(503, 'PROVISIONER_UNAVAILABLE', '프로비저너에 닿지 않아 대조를 실행할 수 없습니다')
    if (path.startsWith('/api/platform/') && path.endsWith('/reconcile'))
      return json({
        target: 'team-a',
        dryRun: url.searchParams.get('dryRun') !== 'false',
        changed: true,
        steps: [
          { step: 'IDENTITY', outcome: 'UNCHANGED', detail: null },
          { step: 'CONTAINER_REGISTRY', outcome: 'UPDATED', detail: 'robot 권한' },
        ],
        failure: null,
      })

    const members = /^\/api\/teams\/([^/]+)\/members$/.exec(path)
    if (members) {
      if (members[1] !== TEAM) return problem(404, 'NOT_FOUND', '없음')
      if (role === 'operator') return problem(403, 'ACCESS_DENIED', '권한 없음')
      return json({
        team: TEAM,
        policyRevision: 'abc',
        teamGroup: `tenant-${TEAM}`,
        members: [
          { kind: 'USER', name: 'admin', roles: ['team-admin'], policies: [] },
          { kind: 'USER', name: 'dev', roles: ['developer'], policies: ['no-prod-logs'] },
          { kind: 'GROUP', name: `tenant-${TEAM}`, roles: ['viewer'], policies: [] },
        ],
        roles: [
          { name: 'team-admin', inherits: 'release-manager' },
          { name: 'release-manager', inherits: 'developer' },
          { name: 'developer', inherits: 'viewer' },
          { name: 'viewer', inherits: null },
        ],
      })
    }

    const m = /^\/api\/teams\/([^/]+)\/apps(?:\/([^/]+))?(\/.*)?$/.exec(path)
    if (!m) return problem(404, 'NOT_FOUND', '없음')
    const [, team, app, rest = ''] = m
    if (team !== TEAM || role === 'operator') return problem(404, 'NOT_FOUND', '없음')
    if (!app && req.method() === 'POST') {
      const body = req.postDataJSON() as { app: string }
      return json({ app: body.app, branch: `telos/connect/${body.app}`, pullRequestUrl: 'https://github.com/o/telos-gitops-team-a/pull/7' }, 202)
    }
    if (rest.includes('/observe/')) {
      const env = /^\/environments\/([^/]+)\//.exec(rest)?.[1] ?? ''
      const needed = rest.includes('/observe/logs') ? 'observe:ReadLogs' : rest.includes('/observe/traces') ? 'observe:ReadTraces' : 'observe:ReadMetrics'
      if (!allowed(role, `trn:telos:${env}:${team}:app/${app}`).includes(needed)) return problem(403, 'ACCESS_DENIED', '권한 없음')
      const body = observe(rest)
      return body ? json(body) : problem(404, 'NOT_FOUND', '없음')
    }
    if (rest === '/strategy' && req.method() === 'PUT') {
      const body = req.postDataJSON() as { strategy: string }
      // 바로 커밋한 전략은 Argo CD 동기화 뒤에 보인다: 다음 조회 한 번은 옛 전략, 그다음부터 새 전략 (I6)
      if (body.strategy === 'BLUE_GREEN') pendingStrategy.set(app ?? '', { strategy: 'BLUE_GREEN', staleReads: 1 })
      if (app === 'canary-settling' && body.strategy === 'ROLLING')
        return problem(409, 'ROLLOUT_SCALE_DOWN_PENDING', '이전 버전 Pod 가 아직 정리되지 않았습니다 (alpha-kr1: ReplicaSet canary-settling-7bd8f75748)')
      if (app === 'worker') return problem(422, 'STRATEGY_NOT_SUPPORTED', '블루그린·카나리는 service 워크로드만 쓸 수 있습니다 (지금 worker)')
      if (body.strategy === 'BLUE_GREEN')
        return json(
          {
            strategy: 'BLUE_GREEN',
            twoStep: false,
            mode: 'COMMIT',
            gitopsCommit: sha('7'),
            pullRequestUrl: null,
            warnings: [
              { environment: 'alpha', kind: 'INSUFFICIENT', resource: 'pods', required: '2', available: '1', reason: null },
              { environment: 'prod', kind: 'UNVERIFIED', resource: null, required: null, available: null, reason: '런타임 조회가 꺼져 있습니다' },
            ],
          },
          202,
        )
      return json({ strategy: body.strategy, twoStep: body.strategy === 'ROLLING', mode: 'PULL_REQUEST', gitopsCommit: null, pullRequestUrl: 'https://github.com/o/telos-gitops-team-a/pull/8', warnings: [] }, 202)
    }
    const rolloutPath = /^\/environments\/([^/]+)\/rollout(\/actions)?$/.exec(rest)
    if (rolloutPath && app) {
      if (!rolloutPath[2]) {
        const pending = pendingStrategy.get(app)
        if (pending && pending.staleReads-- <= 0) {
          pendingStrategy.delete(app)
          rollouts.set(app, { ...rolloutOf(app), strategy: pending.strategy, phase: 'HEALTHY' })
        }
        return json(rolloutOf(app))
      }
      const action = (req.postDataJSON() as { action: string }).action
      const before = rolloutOf(app)
      const after = applyAction(before, action)
      if (!after) return problem(409, 'ROLLOUT_STATE_CONFLICT', `지금 Rollout 상태(${before.phase ?? '없음'})에서는 할 수 없는 동작입니다`)
      rollouts.set(app, after)
      const target = ABORT_TARGET[app] ?? { commit: 'c', build: 43 }
      return json({
        action,
        phaseBefore: before.phase,
        phaseAfter: after.phase,
        rollbackSuggested: action === 'ABORT',
        rollbackTargetCommitSha: action === 'ABORT' ? sha(target.commit) : null,
        rollbackTargetBuildNumber: action === 'ABORT' ? target.build : null,
      })
    }
    if (rest.startsWith('/environments/alpha/deliveries'))
      return json({
        items:
          app === 'gopher-api'
            ? []
            : app === 'canary-rebuild'
              ? rebuildDeliveries
              : ['canary-web', 'canary-drift', 'canary-stalled', 'bg-web'].includes(app ?? '')
                ? progressiveDeliveries
                : deliveries,
        nextCursor: null,
      })
    if (rest.startsWith('/environments/prod/deliveries')) return json({ items: [], nextCursor: null })
    if (rest.endsWith('/rollback')) {
      const body = req.postDataJSON() as { targetCommitSha: string | null; targetBuildNumber: number | null }
      return json({ targetCommitSha: body.targetCommitSha ?? sha('a'), targetBuildNumber: body.targetBuildNumber ?? null, mode: 'COMMIT', gitopsCommit: sha('9'), pullRequestUrl: null }, 202)
    }
    if (rest === '/builds/source') return json(app === 'web-sidecar' ? { ownJob: false, publishedBy: 'web' } : { ownJob: true, publishedBy: null })
    if (rest === '/builds' && req.method() === 'GET')
      return json({ items: [{ number: 42, result: null, startedAt: ago(1), finishedAt: null }, { number: 41, result: 'SUCCESS', startedAt: ago(26), finishedAt: ago(22) }], nextCursor: null })
    if (rest === '/builds') return json({ queueId: 7 }, 202)
    if (rest.startsWith('/builds/queue/')) return json({ state: 'STARTED', buildNumber: 43 })
    if (rest.endsWith('/log'))
      return route.fulfill({ status: 200, contentType: 'text/event-stream', body: 'event:log\ndata:{"text":"Started\\n","lines":["Started"]}\n\nevent:end\ndata:{"reason":"COMPLETED","next":8}\n\n' })
    if (rest === '/images')
      return json({ items: [{ digest: `sha256:${sha('c')}${sha('c')}`.slice(0, 71), tags: ['main-ccccccc'], pushedAt: ago(22), size: 48_000_000, signed: true, sbom: true, vulnerabilities: { status: 'Success', critical: 0, high: 2, medium: 5, low: 9, total: 16 } }], nextCursor: null })
    // prod 는 포털이 런타임 조회 연결을 갖지 않은 환경이다 (백로그 5.2)
    if (rest.startsWith('/environments/prod/runtime')) return problem(404, 'ENVIRONMENT_NOT_FOUND', '조회할 수 없는 환경입니다')
    if (rest.includes('/runtime'))
      return json({
        deployments: [{ name: 'web', replicas: 2, readyReplicas: 2, updatedReplicas: 2, availableReplicas: 2, images: ['harbor.telos.internal/team-a/web@sha256:cc'], revision: '4', conditions: [] }],
        replicaSets: [],
        pods: [{ name: 'web-7d9c-abcde', phase: 'Running', node: 'alpha-agent-0', startedAt: ago(20), owner: 'web-7d9c', ready: true, restarts: 0, containers: [{ name: 'app', image: null, ready: true, restartCount: 0, state: 'running', reason: null }] }],
        events: [{ type: 'Warning', reason: 'BackOff', message: 'Back-off pulling image', objectKind: 'Pod', objectName: 'web-old', count: 3, lastSeen: ago(30) }],
      })
    if (rest === '/connection') return json({ app, state: 'WAITING_RECONCILE', pullRequestUrl: 'https://github.com/o/r/pull/7', environments: ['alpha'], ciJob: false })
    return problem(404, 'NOT_FOUND', '없음')
  })
  return recorded
}

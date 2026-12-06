import { keepPreviousData, useInfiniteQuery, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { rolloutPollInterval, type RolloutAction, type StrategyTarget } from '@/lib/rollout'
import { api, call, mutate, reconcileReport, type Schemas } from './client'

/** 조회 키. 같은 키를 무효화하면 해당 화면이 다시 읽는다 */
export const keys = {
  me: ['me'] as const,
  permissions: (resources: string[]) => ['permissions', ...resources] as const,
  apps: ['apps'] as const,
  deliveries: (team: string, app: string, env: string) => ['deliveries', team, app, env] as const,
  builds: (team: string, app: string) => ['builds', team, app] as const,
  buildSource: (team: string, app: string) => ['build-source', team, app] as const,
  images: (team: string, app: string) => ['images', team, app] as const,
  runtime: (team: string, app: string, env: string) => ['runtime', team, app, env] as const,
  connection: (team: string, app: string) => ['connection', team, app] as const,
  tenants: ['tenants'] as const,
  registrationOptions: ['registration-options'] as const,
  registration: (tenant: string) => ['registration', tenant] as const,
  members: (team: string) => ['members', team] as const,
  observe: (team: string, app: string, env: string) => ['observe', team, app, env] as const,
  rollout: (team: string, app: string, env?: string) => (env === undefined ? (['rollout', team, app] as const) : (['rollout', team, app, env] as const)),
}

type AppPath = { team: string; app: string }

export function useMe() {
  return useQuery({
    queryKey: keys.me,
    queryFn: () => call(() => api.GET('/api/me')),
    retry: false,
    staleTime: 5 * 60_000,
  })
}

/** 화면 판정 (§3.13.5). 인가는 API 가 매번 다시 하므로 이 결과는 숨김·비활성에만 쓴다. 50개씩 나눠 묻는다 */
export function usePermissions(resources: string[]) {
  const unique = [...new Set(resources)].sort()
  return useQuery({
    queryKey: keys.permissions(unique),
    enabled: unique.length > 0,
    queryFn: async () => {
      const chunks: string[][] = []
      for (let i = 0; i < unique.length; i += 50) chunks.push(unique.slice(i, i + 50))
      const pages = await Promise.all(chunks.map((c) => call(() => api.GET('/api/me/permissions', { params: { query: { resource: c } } }))))
      const first = pages[0]
      if (!first) throw new Error('권한 응답 없음')
      return { ...first, resources: pages.flatMap((p) => p.resources) }
    },
    staleTime: 60_000,
  })
}

export function useApps() {
  return useInfiniteQuery({
    queryKey: keys.apps,
    initialPageParam: undefined as string | undefined,
    queryFn: ({ pageParam }) => call(() => api.GET('/api/apps', { params: { query: { limit: 100, cursor: pageParam } } })),
    getNextPageParam: (last) => last.nextCursor ?? undefined,
    refetchInterval: 30_000,
  })
}

export function useDeliveries({ team, app }: AppPath, environment: string | undefined) {
  return useInfiniteQuery({
    queryKey: keys.deliveries(team, app, environment ?? ''),
    enabled: Boolean(environment),
    initialPageParam: undefined as string | undefined,
    queryFn: ({ pageParam }) =>
      call(() =>
        api.GET('/api/teams/{team}/apps/{app}/environments/{environment}/deliveries', {
          params: { path: { team, app, environment: environment ?? '' }, query: { limit: 20, cursor: pageParam } },
        }),
      ),
    getNextPageParam: (last) => last.nextCursor ?? undefined,
    refetchInterval: 15_000,
    placeholderData: keepPreviousData,
  })
}

export function useBuilds({ team, app }: AppPath, enabled = true) {
  return useQuery({
    queryKey: keys.builds(team, app),
    enabled,
    queryFn: () => call(() => api.GET('/api/teams/{team}/apps/{app}/builds', { params: { path: { team, app }, query: { limit: 20 } } })),
    refetchInterval: (q) => (q.state.data?.items.some((b) => b.result === null) ? 4_000 : 15_000),
  })
}

/** 빌드 출처: 자기 Job 이 없고 같은 팀 다른 앱 빌드가 함께 게시하는 앱이면 ownJob=false, publishedBy=게시한 앱 (alsoPublish) */
export function useBuildSource({ team, app }: AppPath, enabled = true) {
  return useQuery({
    queryKey: keys.buildSource(team, app),
    enabled,
    queryFn: () => call(() => api.GET('/api/teams/{team}/apps/{app}/builds/source', { params: { path: { team, app } } })),
    staleTime: 60_000,
    retry: false,
  })
}

/** 빌드 큐 상태 한 번 읽기 (빌드 실행 뒤 번호를 기다릴 때) */
export function fetchQueueStatus({ team, app }: AppPath, queueId: number) {
  return call(() => api.GET('/api/teams/{team}/apps/{app}/builds/queue/{queueId}', { params: { path: { team, app, queueId } } }))
}

export function useImages({ team, app }: AppPath, enabled = true) {
  return useInfiniteQuery({
    queryKey: keys.images(team, app),
    enabled,
    initialPageParam: undefined as string | undefined,
    queryFn: ({ pageParam }) =>
      call(() => api.GET('/api/teams/{team}/apps/{app}/images', { params: { path: { team, app }, query: { limit: 20, cursor: pageParam } } })),
    getNextPageParam: (last) => last.nextCursor ?? undefined,
  })
}

export function useRuntime({ team, app }: AppPath, environment: string | undefined, enabled = true) {
  return useQuery({
    queryKey: keys.runtime(team, app, environment ?? ''),
    enabled: enabled && Boolean(environment),
    queryFn: () =>
      call(() =>
        api.GET('/api/teams/{team}/apps/{app}/environments/{environment}/runtime', {
          params: { path: { team, app, environment: environment ?? '' } },
        }),
      ),
    refetchInterval: 10_000,
  })
}

export function useConnection({ team, app }: AppPath) {
  return useQuery({
    queryKey: keys.connection(team, app),
    queryFn: () => call(() => api.GET('/api/teams/{team}/apps/{app}/connection', { params: { path: { team, app } } })),
    refetchInterval: (q) => (q.state.data?.state === 'READY' ? false : 10_000),
    retry: false,
  })
}

/** 카탈로그를 읽지 못하면 BE 가 X-Telos-Catalog: UNAVAILABLE 을 준다. 목록은 실패시키지 않고 AppProject 행만 온다 */
const CATALOG_HEADER = 'X-Telos-Catalog'
const CATALOG_UNAVAILABLE = 'UNAVAILABLE'

export function useTenants(enabled: boolean) {
  return useQuery({
    queryKey: keys.tenants,
    enabled,
    queryFn: async () => {
      let catalogAvailable = true
      const page = await call(async () => {
        const result = await api.GET('/api/platform/tenants')
        catalogAvailable = result.response.headers.get(CATALOG_HEADER) !== CATALOG_UNAVAILABLE
        return result
      })
      return { ...page, catalogAvailable }
    },
  })
}

/** 팀 등록 폼 선택지 (platform:Read). 프리셋·대상 클러스터는 포털 설정이라 자주 바뀌지 않는다 */
export function useRegistrationOptions(enabled: boolean) {
  return useQuery({
    queryKey: keys.registrationOptions,
    enabled,
    queryFn: () => call(() => api.GET('/api/platform/tenant-registration/options')),
    staleTime: 5 * 60_000,
  })
}

/** 팀 등록 (platform:RegisterTenant). 201 이면 카탈로그 PR 이 열린 것이다 */
export function useRegisterTenant() {
  const client = useQueryClient()
  return useMutation({
    mutationFn: (body: Schemas['RegistrationRequest']) => mutate(() => api.POST('/api/platform/tenants', { body })),
    onSuccess: () => client.invalidateQueries({ queryKey: keys.tenants }),
  })
}

/** 진행 중인 등록 상태. 서버가 테넌트별로 30초 캐시하므로 같은 간격으로만 다시 읽는다 */
export const REGISTRATION_REFRESH_MS = 30_000
const REGISTRATION_IN_PROGRESS = new Set(['REGISTERING', 'PREPARING'])

/** 등록 상태 (platform:Read). 상태는 저장하지 않고 서버가 원본에서 그때 판정한다(TR-D2) */
export function useRegistration(tenant: string) {
  return useQuery({
    queryKey: keys.registration(tenant),
    queryFn: () => call(() => api.GET('/api/platform/tenants/{tenant}/registration', { params: { path: { tenant } } })),
    refetchInterval: (q) => (q.state.data && REGISTRATION_IN_PROGRESS.has(q.state.data.state) ? REGISTRATION_REFRESH_MS : false),
    staleTime: REGISTRATION_REFRESH_MS,
    retry: false,
  })
}

/** 팀 구성원 (iam:Read). 원본은 정책 바인딩이다 */
export function useMembers(team: string | undefined) {
  return useQuery({
    queryKey: keys.members(team ?? ''),
    enabled: Boolean(team),
    queryFn: () => call(() => api.GET('/api/teams/{team}/members', { params: { path: { team: team ?? '' } } })),
  })
}

export function useRunBuild({ team, app }: AppPath) {
  const client = useQueryClient()
  return useMutation({
    mutationFn: () => mutate(() => api.POST('/api/teams/{team}/apps/{app}/builds', { params: { path: { team, app } } })),
    onSuccess: () => client.invalidateQueries({ queryKey: keys.builds(team, app) }),
  })
}

export function useStopBuild({ team, app }: AppPath) {
  const client = useQueryClient()
  return useMutation({
    mutationFn: (number: number) =>
      mutate(() => api.POST('/api/teams/{team}/apps/{app}/builds/{number}/stop', { params: { path: { team, app, number } } })),
    onSuccess: () => client.invalidateQueries({ queryKey: keys.builds(team, app) }),
  })
}

export function useRollback({ team, app }: AppPath, environment: string) {
  const client = useQueryClient()
  return useMutation({
    /** 커밋만 주면 그 커밋의 후보 중 가장 최근 빌드다. 같은 커밋 재빌드를 가르려면 빌드 번호를 함께 준다(FX-D1) */
    mutationFn: ({ targetCommitSha, targetBuildNumber = null }: { targetCommitSha: string | null; targetBuildNumber?: number | null }) =>
      mutate(() =>
        api.POST('/api/teams/{team}/apps/{app}/environments/{environment}/rollback', {
          params: { path: { team, app, environment } },
          body: { targetCommitSha, targetBuildNumber },
        }),
      ),
    onSuccess: () => client.invalidateQueries({ queryKey: keys.deliveries(team, app, environment) }),
  })
}

/**
 * 점진 배포 Rollout 상태 (deploy:Read). 진행 중이면 빠르게, 정지(사람 확인 대기)면 느리게, 끝나면 멈춘다.
 * watch: 끝나지 않은 배포 기록이 있어 곧 Rollout 이 시작될 수 있으면 끝난 상태에서도 천천히 다시 읽는다.
 * target: 전략 변경 커밋의 목표 전략. 지금 전략이 그것이 될 때까지(상한 3분) 빠르게 다시 읽는다 (I6)
 */
export function useRollout(
  { team, app }: AppPath,
  environment: string | undefined,
  { enabled = true, watch = false, target = null }: { enabled?: boolean; watch?: boolean; target?: StrategyTarget | null } = {},
) {
  return useQuery({
    queryKey: keys.rollout(team, app, environment ?? ''),
    enabled: enabled && Boolean(environment),
    queryFn: () =>
      call(() =>
        api.GET('/api/teams/{team}/apps/{app}/environments/{environment}/rollout', {
          params: { path: { team, app, environment: environment ?? '' } },
        }),
      ),
    refetchInterval: (q) => rolloutPollInterval(q.state.data, watch, target),
    retry: false,
  })
}

/** 진행(ADVANCE)·끝까지(PROMOTE_FULL)·중단(ABORT). 중단은 트래픽만 되돌리고 Git 은 그대로라 응답의 롤백 제안을 화면이 보인다 */
export function useRolloutAction({ team, app }: AppPath, environment: string) {
  const client = useQueryClient()
  return useMutation({
    mutationFn: (action: RolloutAction) =>
      mutate(() =>
        api.POST('/api/teams/{team}/apps/{app}/environments/{environment}/rollout/actions', {
          params: { path: { team, app, environment } },
          body: { action },
        }),
      ),
    onSettled: () =>
      Promise.all([
        client.invalidateQueries({ queryKey: keys.rollout(team, app, environment) }),
        client.invalidateQueries({ queryKey: keys.deliveries(team, app, environment) }),
      ]),
  })
}

/** 배포 전략 변경 (app:Configure). 202 와 커밋·PR, 블루그린 쿼터 경고. 모든 환경의 Rollout 상태를 다시 읽는다 */
export function useChangeStrategy({ team, app }: AppPath) {
  const client = useQueryClient()
  return useMutation({
    mutationFn: (body: Schemas['StrategyRequest']) => mutate(() => api.PUT('/api/teams/{team}/apps/{app}/strategy', { params: { path: { team, app } }, body })),
    onSuccess: () => client.invalidateQueries({ queryKey: keys.rollout(team, app) }),
  })
}

export function useConnect(team: string) {
  const client = useQueryClient()
  return useMutation({
    mutationFn: (body: Schemas['ConnectRequest']) => mutate(() => api.POST('/api/teams/{team}/apps', { params: { path: { team } }, body })),
    onSuccess: () => client.invalidateQueries({ queryKey: keys.apps }),
  })
}

export function useAppReconcile({ team, app }: AppPath) {
  const client = useQueryClient()
  return useMutation({
    mutationFn: () => mutate(() => api.POST('/api/teams/{team}/apps/{app}/reconcile', { params: { path: { team, app } } })),
    onSuccess: () => client.invalidateQueries({ queryKey: keys.connection(team, app) }),
  })
}

/**
 * 운영 대조. 실패가 있으면 422 와 대조 보고서다(작업 보고서라 오류가 아니다). 422 본문도 결과로 돌려준다
 */
export type ReconcileTarget = { kind: 'all' } | { kind: 'tenant'; tenant: string } | { kind: 'app'; tenant: string; app: string }
export type ReconcileOutcome = { kind: 'single'; report: Schemas['ReconcileResponse'] } | { kind: 'all'; report: Schemas['ReconcileAllResponse'] }

export function usePlatformReconcile() {
  return useMutation({
    mutationFn: async ({ target, dryRun }: { target: ReconcileTarget; dryRun: boolean }): Promise<ReconcileOutcome> => {
      if (target.kind === 'all') {
        return { kind: 'all', report: await reconcileReport<Schemas['ReconcileAllResponse']>('/api/platform/reconcile', dryRun) }
      }
      const base = `/api/platform/tenants/${encodeURIComponent(target.tenant)}`
      const url = target.kind === 'tenant' ? `${base}/reconcile` : `${base}/apps/${encodeURIComponent(target.app)}/reconcile`
      return { kind: 'single', report: await reconcileReport<Schemas['ReconcileResponse']>(url, dryRun) }
    },
  })
}

/** 관측 기간: 화면은 최근 N 시간만 고른다. 끝은 서버가 지금으로 정하고 step 경계로 내린다 */
export type ObserveRange = '1h' | '6h' | '24h' | '7d'
const RANGE_HOURS: Record<ObserveRange, number> = { '1h': 1, '6h': 6, '24h': 24, '7d': 168 }

function since(range: ObserveRange): string {
  return new Date(Date.now() - RANGE_HOURS[range] * 3_600_000).toISOString()
}

type ObservePath = AppPath & { environment: string }

function observePath({ team, app, environment }: ObservePath) {
  return { team, app, environment }
}

export function useObservePanels(scope: ObservePath, enabled: boolean) {
  return useQuery({
    queryKey: [...keys.observe(scope.team, scope.app, scope.environment), 'panels'],
    enabled,
    queryFn: () =>
      call(() => api.GET('/api/teams/{team}/apps/{app}/environments/{environment}/observe/panels', { params: { path: observePath(scope) } })),
    staleTime: 60_000,
  })
}

/** 패널 하나. 패널마다 따로 읽어 한 패널의 실패(502)가 다른 패널을 막지 않는다 */
export function useObserveMetric(scope: ObservePath, panel: string, range: ObserveRange, enabled: boolean) {
  return useQuery({
    queryKey: [...keys.observe(scope.team, scope.app, scope.environment), 'metric', panel, range],
    enabled,
    queryFn: () =>
      call(() =>
        api.GET('/api/teams/{team}/apps/{app}/environments/{environment}/observe/metrics/{panel}', {
          params: { path: { ...observePath(scope), panel }, query: { from: since(range) } },
        }),
      ),
    refetchInterval: 30_000,
    placeholderData: keepPreviousData,
    retry: 1,
  })
}

export type LogSearch = { level?: string; q?: string; pod?: string; traceId?: string; range: ObserveRange }

export function useObserveLogs(scope: ObservePath, search: LogSearch, enabled: boolean) {
  return useInfiniteQuery({
    queryKey: [...keys.observe(scope.team, scope.app, scope.environment), 'logs', search],
    enabled,
    initialPageParam: undefined as string | undefined,
    queryFn: ({ pageParam }) =>
      call(() =>
        api.GET('/api/teams/{team}/apps/{app}/environments/{environment}/observe/logs', {
          params: {
            path: observePath(scope),
            query: {
              from: since(search.range),
              level: search.level || undefined,
              q: search.q || undefined,
              pod: search.pod || undefined,
              traceId: search.traceId || undefined,
              limit: 100,
              cursor: pageParam,
            },
          },
        }),
      ),
    getNextPageParam: (last) => last.nextCursor ?? undefined,
    retry: 1,
  })
}

export function useObserveTraces(scope: ObservePath, range: ObserveRange, errorsOnly: boolean, enabled: boolean) {
  return useQuery({
    queryKey: [...keys.observe(scope.team, scope.app, scope.environment), 'traces', range, errorsOnly],
    enabled,
    queryFn: () =>
      call(() =>
        api.GET('/api/teams/{team}/apps/{app}/environments/{environment}/observe/traces', {
          params: { path: observePath(scope), query: { from: since(range), errorsOnly, limit: 30 } },
        }),
      ),
    retry: 1,
  })
}

export function useTrace(scope: ObservePath, traceId: string | null) {
  return useQuery({
    queryKey: [...keys.observe(scope.team, scope.app, scope.environment), 'trace', traceId],
    enabled: Boolean(traceId),
    queryFn: () =>
      call(() =>
        api.GET('/api/teams/{team}/apps/{app}/environments/{environment}/observe/traces/{traceId}', {
          params: { path: { ...observePath(scope), traceId: traceId ?? '' } },
        }),
      ),
    retry: false,
  })
}

export function useObserveAlerts(scope: ObservePath, enabled: boolean) {
  return useQuery({
    queryKey: [...keys.observe(scope.team, scope.app, scope.environment), 'alerts'],
    enabled,
    queryFn: () =>
      call(() =>
        api.GET('/api/teams/{team}/apps/{app}/environments/{environment}/observe/alerts', {
          params: { path: observePath(scope), query: { limit: 20 } },
        }),
      ),
    refetchInterval: 60_000,
  })
}

/** 배포 전후 비교 (배포 기록 상세). 배포 시각이 없으면 409 NOT_DEPLOYED 다 */
export function useDeliveryComparison(scope: ObservePath, commitSha: string | null, enabled: boolean) {
  return useQuery({
    queryKey: [...keys.observe(scope.team, scope.app, scope.environment), 'comparison', commitSha],
    enabled: enabled && Boolean(commitSha),
    queryFn: () =>
      call(() =>
        api.GET('/api/teams/{team}/apps/{app}/environments/{environment}/observe/deliveries/{commitSha}/comparison', {
          params: { path: { ...observePath(scope), commitSha: commitSha ?? '' }, query: { window: '30m' } },
        }),
      ),
    retry: false,
  })
}

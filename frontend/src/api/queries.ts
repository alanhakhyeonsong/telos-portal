import { keepPreviousData, useInfiniteQuery, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { api, call, mutate, reconcileReport, type Schemas } from './client'

/** 조회 키. 같은 키를 무효화하면 해당 화면이 다시 읽는다 */
export const keys = {
  me: ['me'] as const,
  permissions: (resources: string[]) => ['permissions', ...resources] as const,
  apps: ['apps'] as const,
  deliveries: (team: string, app: string, env: string) => ['deliveries', team, app, env] as const,
  builds: (team: string, app: string) => ['builds', team, app] as const,
  images: (team: string, app: string) => ['images', team, app] as const,
  runtime: (team: string, app: string, env: string) => ['runtime', team, app, env] as const,
  connection: (team: string, app: string) => ['connection', team, app] as const,
  tenants: ['tenants'] as const,
  members: (team: string) => ['members', team] as const,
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

export function useTenants(enabled: boolean) {
  return useQuery({
    queryKey: keys.tenants,
    enabled,
    queryFn: () => call(() => api.GET('/api/platform/tenants')),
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
    mutationFn: (targetCommitSha: string | null) =>
      mutate(() =>
        api.POST('/api/teams/{team}/apps/{app}/environments/{environment}/rollback', {
          params: { path: { team, app, environment } },
          body: { targetCommitSha },
        }),
      ),
    onSuccess: () => client.invalidateQueries({ queryKey: keys.deliveries(team, app, environment) }),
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

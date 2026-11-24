import { MutationCache, QueryCache, QueryClient } from '@tanstack/react-query'
import { ApiError } from '@/api/errors'
import { keys } from '@/api/queries'

/** 어느 조회든 401 이면 세션이 끝난 것이다. 신원 조회를 다시 해 로그인 화면으로 바꾼다 */
export function createQueryClient(): QueryClient {
  const client: QueryClient = new QueryClient({
    queryCache: new QueryCache({ onError: (e, query) => onError(client, e, query.queryKey[0] === keys.me[0]) }),
    mutationCache: new MutationCache({ onError: (e) => onError(client, e, false) }),
    defaultOptions: {
      queries: {
        retry: (count, e) => !(e instanceof ApiError && e.status >= 400 && e.status < 500) && count < 2,
        refetchOnWindowFocus: true,
        staleTime: 10_000,
      },
    },
  })
  return client
}

function onError(client: QueryClient, e: unknown, isMe: boolean) {
  if (!isMe && e instanceof ApiError && e.unauthenticated) void client.invalidateQueries({ queryKey: keys.me })
}

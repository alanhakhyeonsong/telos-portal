import { ApiError, errorMessage } from '@/api/errors'
import { Button } from './Button'
import { StateView } from './State'

/** 조회 실패 화면. 403·404 는 권한·존재 문구로, 그 밖은 다시 시도와 문의 번호다 */
export function ErrorView({ error, onRetry, compact }: { error: unknown; onRetry?: () => void; compact?: boolean }) {
  const e = error instanceof ApiError ? error : undefined
  if (e?.status === 404)
    return <StateView compact={compact} emoji="🧭" title="찾을 수 없어요" description="없거나 볼 수 있는 권한이 없어요." />
  if (e?.status === 403) return <StateView compact={compact} emoji="🔒" title="볼 수 있는 권한이 없어요" description={e.detail} />
  if (e?.status === 503 && e.code === 'TOOLS_DISABLED')
    return <StateView compact={compact} emoji="🧰" title="이 기능이 아직 켜져 있지 않아요" description="플랫폼 운영자에게 도구 연결을 요청하세요." />
  return (
    <StateView
      compact={compact}
      emoji="⚠️"
      title="불러오지 못했어요"
      description={errorMessage(error)}
      action={onRetry && <Button variant="secondary" onClick={onRetry}>다시 시도</Button>}
      footnote={e?.traceId ? `문의 번호 ${e.traceId}` : undefined}
    />
  )
}

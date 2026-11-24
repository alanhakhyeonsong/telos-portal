import { useNavigate } from 'react-router'
import { Button, StateView } from '@/design/components'

/** 없는 화면, 또는 다른 팀 앱(존재를 알리지 않는다, §3.13.5) */
export function NotFoundPage({ title = '찾는 화면이 없어요', description }: { title?: string; description?: string }) {
  const navigate = useNavigate()
  return (
    <StateView
      emoji="🧭"
      title={title}
      description={description ?? '주소가 바뀌었거나 볼 수 있는 권한이 없어요.'}
      action={
        <Button variant="secondary" onClick={() => navigate('/apps')}>
          앱 목록으로
        </Button>
      }
    />
  )
}

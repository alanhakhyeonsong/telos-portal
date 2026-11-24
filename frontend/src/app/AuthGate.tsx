import { useEffect } from 'react'
import { Outlet, useNavigate } from 'react-router'
import { ApiError, errorMessage } from '@/api/errors'
import { useMe } from '@/api/queries'
import { takeReturnTo } from '@/auth/session'
import { Button, Spinner, StateView } from '@/design/components'
import { LoginPage } from './LoginPage'
import styles from './AuthGate.module.css'

/** 신원(/api/me)을 먼저 읽는다. 401 이면 로그인 화면, 그 밖의 오류는 다시 시도 화면이다 */
export function AuthGate() {
  const me = useMe()
  const navigate = useNavigate()

  useEffect(() => {
    if (!me.data) return
    const returnTo = takeReturnTo()
    if (returnTo) navigate(returnTo, { replace: true })
  }, [me.data, navigate])

  if (me.isPending)
    return (
      <div className={styles.center}>
        <Spinner size={28} label="불러오는 중" />
      </div>
    )
  if (me.error instanceof ApiError && me.error.unauthenticated) return <LoginPage expired={me.error.code !== 'UNAUTHENTICATED'} />
  if (me.error)
    return (
      <div className={styles.center}>
        <StateView
          emoji="🔌"
          title="포털에 연결하지 못했어요"
          description={errorMessage(me.error)}
          action={<Button onClick={() => me.refetch()}>다시 시도</Button>}
          footnote={me.error instanceof ApiError && me.error.traceId ? `문의 번호 ${me.error.traceId}` : undefined}
        />
      </div>
    )
  return <Outlet />
}

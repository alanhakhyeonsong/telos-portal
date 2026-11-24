import type { Access } from '@/lib/authz'
import { Button, type ButtonProps } from './Button'
import { Tooltip } from './Tooltip'

/**
 * 권한·상태에 묶인 버튼 (§3.13.5): 권한이 없거나 상태가 맞지 않으면 보이되 비활성이고, 툴팁에 사유를 보인다.
 * 비활성 버튼은 포인터 이벤트를 받지 않아 span 으로 감싸 툴팁을 띄운다
 */
export function GuardedButton({ access, blockedReason, ...props }: ButtonProps & { access: Access; blockedReason?: string }) {
  const reason = !access.allowed ? access.reason : blockedReason
  const disabled = Boolean(reason) || props.disabled
  if (!reason) return <Button {...props} disabled={disabled} />
  return (
    <Tooltip content={reason}>
      <span tabIndex={0} style={{ display: 'inline-flex' }} aria-label={reason} data-blocked-reason={reason}>
        <Button {...props} disabled={disabled} />
      </span>
    </Tooltip>
  )
}

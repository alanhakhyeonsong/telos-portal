import { ChevronRight } from 'lucide-react'
import type { ReactNode } from 'react'
import { Link } from 'react-router'
import styles from './ListRow.module.css'
import { cx } from './cx'

interface ListRowProps {
  leading?: ReactNode
  title: ReactNode
  description?: ReactNode
  trailing?: ReactNode
  to?: string
  onClick?: () => void
  chevron?: boolean
  selected?: boolean
  testId?: string
}

/** 목록 한 줄. to 가 있으면 링크, onClick 이 있으면 버튼, 둘 다 없으면 정적 줄이다 */
export function ListRow({ leading, title, description, trailing, to, onClick, chevron, selected, testId }: ListRowProps) {
  const body = (
    <>
      {leading && <span className={styles.leading}>{leading}</span>}
      <span className={styles.main}>
        <span className={styles.title}>{title}</span>
        {description && <span className={styles.description}>{description}</span>}
      </span>
      {trailing && <span className={styles.trailing}>{trailing}</span>}
      {chevron && <ChevronRight className={styles.chevron} size={18} aria-hidden="true" />}
    </>
  )
  const className = cx(styles.row, (to || onClick) && styles.interactive, selected && styles.selected)
  if (to)
    return (
      <Link to={to} className={className} data-testid={testId}>
        {body}
      </Link>
    )
  if (onClick)
    return (
      <button type="button" onClick={onClick} className={className} data-testid={testId} aria-pressed={selected}>
        {body}
      </button>
    )
  return (
    <div className={className} data-testid={testId}>
      {body}
    </div>
  )
}

export function List({ children, inset }: { children: ReactNode; inset?: boolean }) {
  return <div className={cx(styles.list, inset && styles.inset)}>{children}</div>
}

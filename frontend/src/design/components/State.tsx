import type { ReactNode } from 'react'
import styles from './State.module.css'

/** 빈 화면·오류 화면 공통 모양: 큰 그림 글자, 제목, 설명, 동작 */
export function StateView({
  emoji,
  title,
  description,
  action,
  footnote,
  compact,
}: {
  emoji: string
  title: ReactNode
  description?: ReactNode
  action?: ReactNode
  footnote?: ReactNode
  compact?: boolean
}) {
  return (
    <div className={compact ? `${styles.state} ${styles.compact}` : styles.state}>
      <div className={styles.emoji} aria-hidden="true">
        {emoji}
      </div>
      <h2 className={styles.title}>{title}</h2>
      {description && <p className={styles.description}>{description}</p>}
      {action && <div className={styles.action}>{action}</div>}
      {footnote && <p className={styles.footnote}>{footnote}</p>}
    </div>
  )
}

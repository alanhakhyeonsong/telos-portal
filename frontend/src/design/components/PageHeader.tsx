import { ChevronLeft } from 'lucide-react'
import type { ReactNode } from 'react'
import { Link } from 'react-router'
import styles from './PageHeader.module.css'

/** 화면 머리: 돌아가기, 큰 제목, 한 줄 설명, 오른쪽 동작 */
export function PageHeader({
  title,
  subtitle,
  back,
  leading,
  actions,
  meta,
}: {
  title: ReactNode
  subtitle?: ReactNode
  back?: { to: string; label: string }
  leading?: ReactNode
  actions?: ReactNode
  meta?: ReactNode
}) {
  return (
    <header className={styles.header}>
      {back && (
        <Link to={back.to} className={styles.back}>
          <ChevronLeft size={18} aria-hidden="true" />
          {back.label}
        </Link>
      )}
      <div className={styles.row}>
        {leading}
        <div className={styles.text}>
          <h1 className={styles.title}>{title}</h1>
          {subtitle && <p className={styles.subtitle}>{subtitle}</p>}
        </div>
        {actions && <div className={styles.actions}>{actions}</div>}
      </div>
      {meta && <div className={styles.meta}>{meta}</div>}
    </header>
  )
}

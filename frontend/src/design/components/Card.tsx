import type { HTMLAttributes, ReactNode } from 'react'
import styles from './Card.module.css'
import { cx } from './cx'

export function Card({ className, padded = true, ...rest }: HTMLAttributes<HTMLDivElement> & { padded?: boolean }) {
  return <div className={cx(styles.card, padded && styles.padded, className)} {...rest} />
}

/** 제목 줄(왼쪽 제목·설명, 오른쪽 동작)과 내용 */
export function Section({
  title,
  description,
  action,
  children,
  className,
}: {
  title: ReactNode
  description?: ReactNode
  action?: ReactNode
  children: ReactNode
  className?: string
}) {
  return (
    <section className={cx(styles.section, className)}>
      <div className={styles.sectionHead}>
        <div>
          <h2 className={styles.sectionTitle}>{title}</h2>
          {description && <p className={styles.sectionDesc}>{description}</p>}
        </div>
        {action && <div className={styles.sectionAction}>{action}</div>}
      </div>
      {children}
    </section>
  )
}

/** 항목 이름과 값 (상세 정보 표) */
export function DescriptionList({ items }: { items: Array<{ label: ReactNode; value: ReactNode; key?: string }> }) {
  return (
    <dl className={styles.dl}>
      {items.map((it, i) => (
        <div className={styles.dlRow} key={it.key ?? i}>
          <dt>{it.label}</dt>
          <dd>{it.value}</dd>
        </div>
      ))}
    </dl>
  )
}

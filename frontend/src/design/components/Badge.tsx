import type { ReactNode } from 'react'
import styles from './Badge.module.css'
import { cx } from './cx'

export type Tone = 'positive' | 'warning' | 'danger' | 'info' | 'neutral' | 'special'

export function Badge({ tone = 'neutral', dot, children, size = 'md' }: { tone?: Tone; dot?: boolean; children: ReactNode; size?: 'sm' | 'md' }) {
  return (
    <span className={cx(styles.badge, styles[tone], styles[size])}>
      {dot && <span className={styles.dot} aria-hidden="true" />}
      {children}
    </span>
  )
}

/** 상태 점 하나 (목록의 환경 표시 같은 좁은 자리) */
export function StatusDot({ tone, pulse, label }: { tone: Tone; pulse?: boolean; label: string }) {
  return <span className={cx(styles.statusDot, styles[tone], pulse && styles.pulse)} role="img" aria-label={label} title={label} />
}

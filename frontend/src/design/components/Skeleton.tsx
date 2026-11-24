import styles from './Skeleton.module.css'

export function Skeleton({ width = '100%', height = 16, radius = 8 }: { width?: number | string; height?: number | string; radius?: number }) {
  return <span className={styles.skeleton} style={{ width, height, borderRadius: radius }} aria-hidden="true" />
}

/** 목록 자리표시 (불러오는 동안) */
export function ListSkeleton({ rows = 4 }: { rows?: number }) {
  return (
    <div className={styles.list} role="status" aria-label="불러오는 중">
      {Array.from({ length: rows }, (_, i) => (
        <div className={styles.row} key={i}>
          <Skeleton width={40} height={40} radius={14} />
          <div className={styles.lines}>
            <Skeleton width="38%" height={15} />
            <Skeleton width="62%" height={12} />
          </div>
        </div>
      ))}
    </div>
  )
}

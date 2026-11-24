import styles from './Avatar.module.css'

const PALETTE = ['#3268f0', '#14a06b', '#f08a16', '#7b5cf0', '#ef4452', '#0b9bb5', '#c2559c', '#5a6b84']

function hash(value: string): number {
  let h = 0
  for (const ch of value) h = (h * 31 + ch.charCodeAt(0)) >>> 0
  return h
}

/** 이름 첫 글자 동그라미. 색은 이름에서 정해져 같은 앱은 늘 같은 색이다 */
export function Avatar({ name, size = 40 }: { name: string; size?: number }) {
  const color = PALETTE[hash(name) % PALETTE.length]
  return (
    <span className={styles.avatar} style={{ width: size, height: size, fontSize: size * 0.42, ['--avatar' as string]: color }} aria-hidden="true">
      {name.charAt(0).toUpperCase()}
    </span>
  )
}

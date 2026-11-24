/** 시각·크기·커밋 표기. 시각은 브라우저 시간대(한국어)로 보인다 */
const rtf = new Intl.RelativeTimeFormat('ko', { numeric: 'auto' })
const dateTime = new Intl.DateTimeFormat('ko', { month: 'numeric', day: 'numeric', hour: '2-digit', minute: '2-digit' })
const fullDateTime = new Intl.DateTimeFormat('ko', { dateStyle: 'medium', timeStyle: 'medium' })

const UNITS: Array<[Intl.RelativeTimeFormatUnit, number]> = [
  ['day', 86_400_000],
  ['hour', 3_600_000],
  ['minute', 60_000],
]

export function relativeTime(iso: string | null | undefined, now: number = Date.now()): string {
  if (!iso) return '-'
  const diff = new Date(iso).getTime() - now
  if (Number.isNaN(diff)) return '-'
  if (Math.abs(diff) < 45_000) return '방금'
  for (const [unit, ms] of UNITS) {
    if (Math.abs(diff) >= ms || unit === 'minute') {
      if (unit === 'day' && Math.abs(diff) >= 7 * 86_400_000) return dateTime.format(new Date(iso))
      return rtf.format(Math.round(diff / ms), unit)
    }
  }
  return dateTime.format(new Date(iso))
}

export function absoluteTime(iso: string | null | undefined): string {
  if (!iso) return '-'
  const d = new Date(iso)
  return Number.isNaN(d.getTime()) ? '-' : fullDateTime.format(d)
}

/** 걸린 시간 (빌드). 끝나지 않았으면 지금까지 */
export function duration(startIso: string | null | undefined, endIso: string | null | undefined, now: number = Date.now()): string {
  if (!startIso) return '-'
  const ms = (endIso ? new Date(endIso).getTime() : now) - new Date(startIso).getTime()
  if (!(ms >= 0)) return '-'
  const s = Math.round(ms / 1000)
  if (s < 60) return `${s}초`
  const m = Math.floor(s / 60)
  return m < 60 ? `${m}분 ${s % 60}초` : `${Math.floor(m / 60)}시간 ${m % 60}분`
}

export function shortSha(sha: string | null | undefined, length = 7): string {
  return sha ? sha.slice(0, length) : '-'
}

/** sha256:abcdef... → sha256:abcdef123456 */
export function shortDigest(digest: string): string {
  const [algo, hex] = digest.split(':')
  return hex ? `${algo}:${hex.slice(0, 12)}` : digest.slice(0, 19)
}

export function bytes(size: number): string {
  if (size < 1024) return `${size} B`
  const units = ['KB', 'MB', 'GB']
  let v = size / 1024
  let i = 0
  while (v >= 1024 && i < units.length - 1) {
    v /= 1024
    i++
  }
  return `${v.toFixed(v >= 100 ? 0 : 1)} ${units[i]}`
}

import type { Tone } from '@/design/components'

/** 관측 값 표기. 단위는 서버 패널의 unit (req/s, ratio, s, cores, bytes, count) */
export function formatMetric(unit: string, value: number | null | undefined): string {
  if (value === null || value === undefined || Number.isNaN(value)) return '-'
  switch (unit) {
    case 'ratio':
      return `${(value * 100).toFixed(value < 0.01 ? 2 : 1)}%`
    case 's':
      return value < 1 ? `${Math.round(value * 1000)}ms` : `${value.toFixed(2)}s`
    case 'bytes':
      return value >= 1024 ** 3 ? `${(value / 1024 ** 3).toFixed(2)}GiB` : `${Math.round(value / 1024 ** 2)}MiB`
    case 'cores':
      return value < 1 ? `${Math.round(value * 1000)}m` : value.toFixed(2)
    case 'req/s':
      return value < 10 ? `${value.toFixed(2)}/s` : `${Math.round(value)}/s`
    default:
      return Number.isInteger(value) ? String(value) : value.toFixed(1)
  }
}

/** 차트 축의 시각 (epoch 초 → HH:mm, 하루 넘는 기간이면 MM/DD HH:mm) */
export function tickTime(epochSec: number, long: boolean): string {
  const d = new Date(epochSec * 1000)
  const hm = `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`
  return long ? `${d.getMonth() + 1}/${d.getDate()} ${hm}` : hm
}

/** 로그 수준 색 (Loki detected_level) */
export function levelTone(level: string | null | undefined): Tone {
  switch (level) {
    case 'error':
    case 'fatal':
      return 'danger'
    case 'warn':
      return 'warning'
    case 'debug':
    case 'trace':
      return 'neutral'
    default:
      return 'info'
  }
}

/** 계열 색. 토큰 이름만 쓴다 (밝음·어두움 테마가 같은 이름을 바꾼다) */
export const SERIES_COLORS = ['var(--blue-500)', 'var(--green-500)', 'var(--orange-500)', 'var(--purple-500)', 'var(--red-500)', 'var(--grey-500)']

/**
 * 배포 전후 비교에서 나빠졌는지. 오류율은 1%p 넘게 오르거나 두 배 넘게, 지연은 50% 넘게, 재시작은 늘면 나빠짐이다.
 * 화면 강조용이고 판정은 사람이 한다
 */
export function regressed(id: string, before: number | null | undefined, after: number | null | undefined): boolean {
  if (after === null || after === undefined) return false
  const b = before ?? 0
  switch (id) {
    case 'error-rate':
      return after - b > 0.01 || (b > 0 && after > b * 2 && after > 0.001)
    case 'latency-p95':
      return b > 0 && after > b * 1.5
    case 'restarts':
      return after > b
    default:
      return false
  }
}

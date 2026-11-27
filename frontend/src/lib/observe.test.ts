import { describe, expect, it } from 'vitest'
import { formatMetric, levelTone, regressed } from './observe'

describe('formatMetric', () => {
  it('단위마다 사람이 읽는 값으로 바꾼다', () => {
    expect(formatMetric('ratio', 0.1234)).toBe('12.3%')
    expect(formatMetric('ratio', 0.0012)).toBe('0.12%')
    expect(formatMetric('s', 0.0425)).toBe('43ms')
    expect(formatMetric('s', 1.5)).toBe('1.50s')
    expect(formatMetric('bytes', 512 * 1024 ** 2)).toBe('512MiB')
    expect(formatMetric('cores', 0.25)).toBe('250m')
    expect(formatMetric('req/s', 3.14159)).toBe('3.14/s')
    expect(formatMetric('count', 2)).toBe('2')
    expect(formatMetric('ratio', null)).toBe('-')
  })
})

describe('regressed', () => {
  it('오류율 1%p 상승, 지연 1.5배, 재시작 증가를 나빠짐으로 본다', () => {
    expect(regressed('error-rate', 0.001, 0.02)).toBe(true)
    expect(regressed('error-rate', 0.01, 0.012)).toBe(false)
    expect(regressed('latency-p95', 0.1, 0.16)).toBe(true)
    expect(regressed('latency-p95', 0.1, 0.12)).toBe(false)
    expect(regressed('restarts', 0, 1)).toBe(true)
    expect(regressed('requests', 1, 100)).toBe(false)
    expect(regressed('error-rate', 0.01, null)).toBe(false)
  })
})

describe('levelTone', () => {
  it('수준 색', () => {
    expect(levelTone('error')).toBe('danger')
    expect(levelTone('warn')).toBe('warning')
    expect(levelTone(undefined)).toBe('info')
  })
})

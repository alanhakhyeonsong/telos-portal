import { CartesianGrid, Line, LineChart, ResponsiveContainer, Tooltip as ChartTooltip, XAxis, YAxis } from 'recharts'
import type { Schemas } from '@/api/client'
import { formatMetric, SERIES_COLORS, tickTime } from '@/lib/observe'
import styles from './ObserveTab.module.css'

type Metric = Schemas['MetricResponse']

/**
 * 패널 하나의 선 그래프 (D5 Recharts). 계열 이름은 서버가 정한 값(pod, outcome, p95 등)이고 데이터 키는 s0, s1 처럼 따로 둔다
 * (계열 이름이 t 같은 키와 겹치지 않게). 값이 없는 점은 끊어 그린다
 */
export function MetricChart({ metric, long }: { metric: Metric; long: boolean }) {
  const rows = new Map<number, Record<string, number | null>>()
  metric.series.forEach((s, i) => {
    for (const [t, v] of s.points) {
      if (t === undefined) continue
      const row = rows.get(t) ?? { t }
      row[`s${i}`] = v ?? null
      rows.set(t, row)
    }
  })
  const data = [...rows.values()].sort((a, b) => (a.t ?? 0) - (b.t ?? 0))
  return (
    <div className={styles.chart}>
      <ResponsiveContainer width="100%" height={168}>
        <LineChart data={data} margin={{ top: 8, right: 8, bottom: 0, left: 0 }}>
          <CartesianGrid stroke="var(--border)" vertical={false} />
          <XAxis
            dataKey="t"
            type="number"
            domain={['dataMin', 'dataMax']}
            tickFormatter={(t: number) => tickTime(t, long)}
            stroke="var(--text-faint)"
            fontSize={11}
            minTickGap={40}
          />
          <YAxis tickFormatter={(v: number) => formatMetric(metric.unit, v)} stroke="var(--text-faint)" fontSize={11} width={64} />
          <ChartTooltip
            formatter={(v, key) => [formatMetric(metric.unit, typeof v === 'number' ? v : null), metric.series[Number(String(key).slice(1))]?.name ?? '']}
            labelFormatter={(t) => tickTime(Number(t), true)}
            contentStyle={{ background: 'var(--surface-raised)', border: '1px solid var(--border)', borderRadius: 8, fontSize: 12 }}
          />
          {metric.series.map((s, i) => (
            <Line
              key={`s${i}`}
              dataKey={`s${i}`}
              name={s.name}
              stroke={SERIES_COLORS[i % SERIES_COLORS.length]}
              strokeWidth={2}
              dot={false}
              isAnimationActive={false}
              connectNulls={false}
            />
          ))}
        </LineChart>
      </ResponsiveContainer>
      <ul className={styles.legend}>
        {metric.series.map((s, i) => (
          <li key={`s${i}`}>
            <span style={{ background: SERIES_COLORS[i % SERIES_COLORS.length] }} aria-hidden="true" />
            {s.name}
          </li>
        ))}
      </ul>
    </div>
  )
}

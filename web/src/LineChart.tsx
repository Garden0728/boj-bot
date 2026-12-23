import { hhmm } from './format'

export interface Series {
  label: string
  color: string
  points: { t: number; v: number | null }[]
}

interface Props {
  series: Series[]
  from: number
  to: number
  threshold?: { value: number; label: string }
  formatY: (v: number) => string
  height?: number
  /** 값이 없는 칸을 건너뛰고 앞뒤 점을 잇는다. 띄엄띄엄 생기는 값(30초 단위 지연)에 쓴다. */
  connectGaps?: boolean
  /** y축 최솟값 상한. 개수 그래프에서 0~1 사이 눈금이 반복되지 않게 한다. */
  minTop?: number
}

const W = 640
const PAD = { top: 12, right: 12, bottom: 24, left: 52 }

/** 라이브러리 없이 그리는 선 그래프. null인 점에서는 선을 끊는다. */
export function LineChart({ series, from, to, threshold, formatY, height = 200, connectGaps, minTop = 1 }: Props) {
  const H = height
  const values = series.flatMap((s) => s.points.map((p) => p.v)).filter((v): v is number => v !== null)
  const top = Math.max(minTop, ...values, threshold ? threshold.value * 1.2 : 0)
  const span = Math.max(1, to - from)
  const x = (t: number) => PAD.left + ((t - from) / span) * (W - PAD.left - PAD.right)
  const y = (v: number) => PAD.top + (1 - v / top) * (H - PAD.top - PAD.bottom)

  const ticks = [0, 0.25, 0.5, 0.75, 1].map((r) => r * top)
  const timeTicks = [0, 0.5, 1].map((r) => from + r * span)

  const paths = series.map((s) => {
    let d = ''
    let pen = false
    for (const p of s.points) {
      if (p.v === null || p.t < from) {
        if (!connectGaps) pen = false
        continue
      }
      d += `${pen ? 'L' : 'M'}${x(p.t).toFixed(1)},${y(p.v).toFixed(1)}`
      pen = true
    }
    return { s, d }
  })

  return (
    <div className="chart">
      <div className="legend">
        {series.map((s) => (
          <span key={s.label}>
            <i style={{ background: s.color }} />
            {s.label}
          </span>
        ))}
        {threshold && (
          <span>
            <i className="dash" />
            {threshold.label}
          </span>
        )}
      </div>
      <svg viewBox={`0 0 ${W} ${H}`} role="img" aria-label={series.map((s) => s.label).join(', ')}>
        {ticks.map((v) => (
          <g key={v}>
            <line x1={PAD.left} x2={W - PAD.right} y1={y(v)} y2={y(v)} className="grid" />
            <text x={PAD.left - 8} y={y(v) + 4} textAnchor="end" className="axis">
              {formatY(v)}
            </text>
          </g>
        ))}
        {timeTicks.map((t, i) => (
          <text key={t} x={x(t)} y={H - 6} textAnchor={i === 0 ? 'start' : i === 2 ? 'end' : 'middle'} className="axis">
            {hhmm(t)}
          </text>
        ))}
        {threshold && (
          <line x1={PAD.left} x2={W - PAD.right} y1={y(threshold.value)} y2={y(threshold.value)} className="threshold" />
        )}
        {paths.map(({ s, d }) => (
          <path key={s.label} d={d} fill="none" stroke={s.color} strokeWidth={2} strokeLinejoin="round" />
        ))}
        {series.map((s) =>
          s.points
            .filter((p) => p.v !== null && p.t >= from)
            .filter((_, i, all) => connectGaps || i === all.length - 1)
            .map((p) => <circle key={`${s.label}-${p.t}`} cx={x(p.t)} cy={y(p.v as number)} r={2.5} fill={s.color} />),
        )}
      </svg>
    </div>
  )
}

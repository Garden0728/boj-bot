import { useState } from 'react'
import { records, type RecordEntry } from './recordData'

const STATUS = {
  met: { text: '달성', tone: 'ok' },
  'at-risk': { text: '경계', tone: 'warn' },
  missed: { text: '미달', tone: 'bad' },
} as const

export function Records() {
  const [selectedId, setSelectedId] = useState(records.entries[0]?.id)
  const selected = records.entries.find((e) => e.id === selectedId) ?? records.entries[0]

  return (
    <>
      <section className="section">
        <div className="section-head">
          <h2>수치</h2>
          <p>SLO 현황과 단계별로 줄인 숫자예요. 실험과 데모에서 실제로 잰 값만 적어요.</p>
        </div>
        <div className="grid">
          {records.slo.map((s) => (
            <div key={s.name} className="card stat">
              <div className="stat-head">
                <span className="stat-title">{s.name}</span>
                <span className={`badge ${STATUS[s.status].tone}`}>{STATUS[s.status].text}</span>
              </div>
              <div className="stat-value">{s.current}</div>
              <div className="muted small">{s.note}</div>
            </div>
          ))}
        </div>

        <div className="timeline">
          {records.entries.map((e) => (
            <button
              key={e.id}
              className={e.id === selected?.id ? 'entry active' : 'entry'}
              onClick={() => setSelectedId(e.id)}
            >
              <span className="entry-meta mono">
                {e.date} · {e.step}
              </span>
              <span className="entry-title">{e.title}</span>
              <span className="entry-highlights">
                {e.highlights.length
                  ? e.highlights.map((h) => (
                      <span key={h.metric}>
                        {h.metric} {h.before} → <b>{h.after}</b>
                        {h.unit}
                      </span>
                    ))
                  : <span className="muted">기준선</span>}
              </span>
            </button>
          ))}
        </div>

        {selected && <Detail entry={selected} />}
      </section>

      <section className="section">
        <div className="section-head">
          <h2>그래프</h2>
          <p>위에서 고른 기록의 방식별 비교와, 단계를 거치며 지표가 어떻게 줄었는지예요.</p>
        </div>
        <div className="charts">
          {selected && <CompareBars key={selected.id} entry={selected} />}
          <Trend />
        </div>
      </section>
    </>
  )
}

function Detail({ entry }: { entry: RecordEntry }) {
  return (
    <div className="card detail">
      <h3>{entry.title}</h3>
      <dl>
        <dt>문제</dt>
        <dd>{entry.problem}</dd>
        <dt>방법</dt>
        <dd>{entry.method}</dd>
        <dt>측정</dt>
        <dd>{entry.measurement}</dd>
      </dl>
      <table>
        <thead>
          <tr>
            <th>방식</th>
            {entry.columns.map((c) => (
              <th key={c}>{c}</th>
            ))}
          </tr>
        </thead>
        <tbody>
          {entry.rows.map((r) => (
            <tr key={r.label} className={r.highlight ? 'highlight' : ''}>
              <td>{r.label}</td>
              {r.values.map((v, i) => (
                <td key={i} className="num">
                  {v}
                </td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
      {entry.remaining.length > 0 && (
        <>
          <h4>남은 것</h4>
          <ul>
            {entry.remaining.map((r) => (
              <li key={r}>{r}</li>
            ))}
          </ul>
        </>
      )}
      <p className="muted small mono">
        원본 {entry.raw ?? '-'}
        {entry.blog ? ` · 블로그 ${entry.blog}` : ''}
      </p>
    </div>
  )
}

function CompareBars({ entry }: { entry: RecordEntry }) {
  // 처음에는 이 기록이 줄인 지표(highlights 첫 번째)를 보여준다.
  const preferred = entry.columns.indexOf(entry.highlights[0]?.metric ?? '')
  const [column, setColumn] = useState(preferred >= 0 ? preferred : 0)
  const index = Math.min(column, entry.columns.length - 1)
  const max = Math.max(1, ...entry.rows.map((r) => r.values[index]))
  return (
    <div className="card">
      <h3>방식별 비교</h3>
      <div className="chips">
        {entry.columns.map((c, i) => (
          <button key={c} className={i === index ? 'chip active' : 'chip'} onClick={() => setColumn(i)}>
            {c}
          </button>
        ))}
      </div>
      <div className="bars">
        {entry.rows.map((r) => (
          <div key={r.label} className="bar-row">
            <span className="bar-label">{r.label}</span>
            <span className="bar-track">
              <span
                className={r.highlight ? 'bar-fill highlight' : 'bar-fill'}
                style={{ width: `${(r.values[index] / max) * 100}%` }}
              />
            </span>
            <span className="bar-value num">{r.values[index]}</span>
          </div>
        ))}
      </div>
    </div>
  )
}

function Trend() {
  const [metric, setMetric] = useState(records.trends[0]?.metric)
  const trend = records.trends.find((t) => t.metric === metric) ?? records.trends[0]
  if (!trend) return null
  const W = 640
  const H = 220
  const pad = { top: 20, right: 24, bottom: 40, left: 40 }
  const max = Math.max(1, ...trend.points.map((p) => p.value))
  const x = (i: number) => pad.left + (i / Math.max(1, trend.points.length - 1)) * (W - pad.left - pad.right)
  const y = (v: number) => pad.top + (1 - v / max) * (H - pad.top - pad.bottom)
  const d = trend.points.map((p, i) => `${i ? 'L' : 'M'}${x(i)},${y(p.value)}`).join('')

  return (
    <div className="card">
      <h3>지표 추이</h3>
      <div className="chips">
        {records.trends.map((t) => (
          <button key={t.metric} className={t.metric === trend.metric ? 'chip active' : 'chip'} onClick={() => setMetric(t.metric)}>
            {t.metric}
          </button>
        ))}
      </div>
      <div className="chart">
        <svg viewBox={`0 0 ${W} ${H}`} role="img" aria-label={`${trend.metric} 추이`}>
          <line x1={pad.left} x2={W - pad.right} y1={y(0)} y2={y(0)} className="grid" />
          <path d={d} fill="none" stroke="#2F3437" strokeWidth={2} />
          {trend.points.map((p, i) => (
            <g key={p.label}>
              <circle cx={x(i)} cy={y(p.value)} r={4} fill="#2F3437" />
              <text x={x(i)} y={y(p.value) - 10} textAnchor="middle" className="point-label">
                {p.value}
                {trend.unit}
              </text>
              <text
                x={x(i)}
                y={H - 12}
                textAnchor={i === 0 ? 'start' : i === trend.points.length - 1 ? 'end' : 'middle'}
                className="axis"
              >
                {p.label}
              </text>
            </g>
          ))}
        </svg>
      </div>
    </div>
  )
}

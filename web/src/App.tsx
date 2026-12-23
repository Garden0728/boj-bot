import { useState } from 'react'
import { FaultPanel } from './FaultPanel'
import { Records } from './Records'
import { LineChart } from './LineChart'
import { clock, ms } from './format'
import type { Snapshot } from './types'
import { useDashboard, type Connection, type HistoryPoint } from './useDashboard'

type Tab = 'live' | 'records'

const COLORS = {
  ink: '#2F3437',
  blue: '#1F6C9F',
  green: '#346538',
  yellow: '#956400',
  red: '#9F2F2D',
  gray: '#9B9A97',
}

export default function App() {
  const [tab, setTab] = useState<Tab>('live')
  const { snapshot, connection, history } = useDashboard()

  return (
    <div className="page">
      <header className="header">
        <div>
          <h1>boj-bot</h1>
          <p className="muted">백준 스터디 알림 봇의 상태</p>
        </div>
        <ConnectionBadge connection={connection} updatedAt={snapshot?.generatedAt} />
      </header>

      <nav className="tabs">
        <button className={tab === 'live' ? 'active' : ''} onClick={() => setTab('live')}>
          실시간 상태
        </button>
        <button className={tab === 'records' ? 'active' : ''} onClick={() => setTab('records')}>
          개선 기록
        </button>
      </nav>

      {tab === 'live' ? (
        snapshot ? (
          <>
            <Numbers s={snapshot} />
            <Graphs s={snapshot} history={history} />
            <FaultPanel />
          </>
        ) : (
          <p className="empty">서버에 연결하는 중이에요. 서버가 켜져 있는지 확인해 주세요.</p>
        )
      ) : (
        <Records />
      )}
    </div>
  )
}

function ConnectionBadge({ connection, updatedAt }: { connection: Connection; updatedAt?: string }) {
  const label = { connecting: '연결 중', live: '실시간', lost: '연결 끊김' }[connection]
  return (
    <div className="connection">
      <span className={`badge ${connection === 'live' ? 'ok' : connection === 'lost' ? 'bad' : 'warn'}`}>{label}</span>
      <span className="muted mono">{updatedAt ? `${clock(updatedAt)} 갱신` : ''}</span>
    </div>
  )
}

/* ---------- 수치 ---------- */

function Numbers({ s }: { s: Snapshot }) {
  const p99 = s.latency.endToEndP99Ms
  const sloMet = p99 === null ? null : p99 <= s.latency.sloMs
  const solvedAcLabel = { UP: '정상', LIMITED: '한도 초과', DOWN: '장애', UNKNOWN: '모름' }[s.health.solvedAc]
  const c = s.collector

  return (
    <section className="section">
      <div className="section-head">
        <h2>수치</h2>
        <p>지연은 최근 {s.latency.windowMinutes}분, solved.ac 호출은 최근 1분 기준이에요.</p>
      </div>

      <div className="card health">
        <Light label="서버" ok={s.health.server} />
        <Light label="DB" ok={s.health.database} />
        <Light label="Redis" ok={s.health.redis} />
        <Light
          label="solved.ac"
          ok={s.health.solvedAc === 'UP'}
          warn={s.health.solvedAc === 'LIMITED' || s.health.solvedAc === 'UNKNOWN'}
          note={solvedAcLabel}
        />
        <Light label="슬랙" ok={s.health.notifier} note={s.health.notifierError ?? undefined} />
      </div>

      <div className="grid">
        <Stat
          title="알림 지연 p99"
          value={ms(p99)}
          badge={sloMet === null ? undefined : sloMet ? { text: 'SLO 충족', tone: 'ok' } : { text: 'SLO 초과', tone: 'bad' }}
          lines={[`SLO ${ms(s.latency.sloMs)}`, `p50 ${ms(s.latency.endToEndP50Ms)}`, '풀이 시각부터 슬랙 도착까지']}
          wide
        />
        <Stat
          title="발견 후 전송 p99"
          value={ms(s.latency.afterDetectP99Ms)}
          lines={[`p50 ${ms(s.latency.afterDetectP50Ms)}`, '우리가 발견한 뒤 슬랙 도착까지']}
        />
        <Stat title="보낸 알림" value={String(s.latency.count)} lines={[`최근 ${s.latency.windowMinutes}분`]} />
        <Stat
          title="아웃박스 대기"
          value={String(s.outbox.pending + s.outbox.sending)}
          badge={s.outbox.pending + s.outbox.sending > 0 ? { text: '밀림', tone: 'warn' } : undefined}
          lines={[
            `대기 ${s.outbox.pending} · 보내는 중 ${s.outbox.sending}`,
            `누적 보냄 ${s.outbox.sent}`,
            `가장 오래 기다린 알림 ${ms(s.outbox.oldestUnsentAgeMs)}`,
          ]}
        />
        <Stat
          title="solved.ac 남은 한도"
          value={s.solvedAc.rateRemaining >= 0 ? String(s.solvedAc.rateRemaining) : '-'}
          unit={s.solvedAc.rateLimit >= 0 ? `/ ${s.solvedAc.rateLimit}` : undefined}
          lines={[
            `성공 ${s.solvedAc.lastMinute.OK ?? 0} · 429 ${s.solvedAc.lastMinute.RATE_LIMITED ?? 0} · 5xx ${
              s.solvedAc.lastMinute.SERVER_ERROR ?? 0
            }`,
            `마지막 호출 ${clock(s.solvedAc.lastCallAt)}`,
          ]}
        />
        <Stat
          title="수집기 마지막 바퀴"
          value={c.members === null ? '-' : `${c.checked}`}
          unit={c.members === null ? undefined : `/ ${c.members}명`}
          badge={c.rateLimited ? { text: '한도에 걸림', tone: 'bad' } : undefined}
          lines={[`실패 ${c.failed ?? '-'} · 새 풀이 ${c.saved ?? '-'}`, `${clock(c.lastRoundAt)}`]}
        />
      </div>
    </section>
  )
}

function Light({ label, ok, warn, note }: { label: string; ok: boolean; warn?: boolean; note?: string }) {
  const tone = ok ? 'ok' : warn ? 'warn' : 'bad'
  return (
    <div className="light">
      <span className={`dot ${tone}`} />
      <span>{label}</span>
      {note && !ok && <span className="muted small">{note}</span>}
    </div>
  )
}

function Stat({
  title,
  value,
  unit,
  lines,
  badge,
  wide,
}: {
  title: string
  value: string
  unit?: string
  lines: string[]
  badge?: { text: string; tone: 'ok' | 'warn' | 'bad' }
  wide?: boolean
}) {
  return (
    <div className={wide ? 'card stat wide' : 'card stat'}>
      <div className="stat-head">
        <span className="stat-title">{title}</span>
        {badge && <span className={`badge ${badge.tone}`}>{badge.text}</span>}
      </div>
      <div className="stat-value">
        {value}
        {unit && <span className="stat-unit">{unit}</span>}
      </div>
      {lines.map((l) => (
        <div key={l} className="muted small">
          {l}
        </div>
      ))}
    </div>
  )
}

/* ---------- 그래프 ---------- */

function Graphs({ s, history }: { s: Snapshot; history: HistoryPoint[] }) {
  const to = new Date(s.generatedAt).getTime()
  const from = to - s.latency.windowMinutes * 60 * 1000
  const latencyPoints = s.latency.series.map((p) => ({ t: new Date(p.at).getTime(), p }))
  const count = (v: number) => String(Math.round(v))
  const seconds = (v: number) => `${Math.round(v / 1000)}초`

  return (
    <section className="section">
      <div className="section-head">
        <h2>그래프</h2>
        <p>지연은 서버가 30초 단위로 계산한 값이고, 나머지는 서버가 2초마다 찍어 둔 최근 10분 기록이에요.</p>
      </div>
      <div className="charts">
        <div className="card">
          <h3>알림 지연 p99</h3>
          <LineChart
            from={from}
            to={to}
            formatY={seconds}
            connectGaps
            threshold={{ value: s.latency.sloMs, label: `SLO ${ms(s.latency.sloMs)}` }}
            series={[
              { label: '풀이 → 도착', color: COLORS.ink, points: latencyPoints.map(({ t, p }) => ({ t, v: p.endToEndP99Ms })) },
              { label: '발견 → 도착', color: COLORS.blue, points: latencyPoints.map(({ t, p }) => ({ t, v: p.afterDetectP99Ms })) },
            ]}
          />
        </div>
        <div className="card">
          <h3>solved.ac 남은 한도</h3>
          <LineChart
            from={from}
            to={to}
            formatY={count}
            minTop={4}
            series={[{ label: '남은 호출', color: COLORS.green, points: history.map((h) => ({ t: h.t, v: h.rateRemaining })) }]}
          />
        </div>
        <div className="card">
          <h3>아웃박스 대기</h3>
          <LineChart
            from={from}
            to={to}
            formatY={count}
            minTop={4}
            series={[
              { label: '대기', color: COLORS.yellow, points: history.map((h) => ({ t: h.t, v: h.pending })) },
              { label: '보내는 중', color: COLORS.red, points: history.map((h) => ({ t: h.t, v: h.sending })) },
            ]}
          />
        </div>
        <div className="card">
          <h3>solved.ac 호출 결과 (최근 1분)</h3>
          <LineChart
            from={from}
            to={to}
            formatY={count}
            minTop={4}
            series={[
              { label: '성공', color: COLORS.green, points: history.map((h) => ({ t: h.t, v: h.ok })) },
              { label: '429', color: COLORS.yellow, points: history.map((h) => ({ t: h.t, v: h.rateLimited })) },
              { label: '5xx', color: COLORS.red, points: history.map((h) => ({ t: h.t, v: h.serverError })) },
            ]}
          />
        </div>
      </div>
    </section>
  )
}

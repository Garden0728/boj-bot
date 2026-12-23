import { useEffect, useRef, useState } from 'react'
import type { Snapshot } from './types'

export type Connection = 'connecting' | 'live' | 'lost'

/** 화면에서 그릴 시간축 기록. 스냅샷 하나에서 뽑은 숫자들. */
export interface HistoryPoint {
  t: number
  rateRemaining: number | null
  pending: number
  sending: number
  ok: number
  rateLimited: number
  serverError: number
}

const HISTORY_MS = 10 * 60 * 1000

interface ServerPoint {
  t: string
  rateRemaining: number | null
  pending: number
  sending: number
  ok: number
  rateLimited: number
  serverError: number
}

function fromServer(p: ServerPoint): HistoryPoint {
  return { ...p, t: new Date(p.t).getTime() }
}

/** SSE로 2초마다 스냅샷을 받는다. 끊기면 EventSource가 알아서 다시 붙고, 그동안 상태를 lost로 둔다. */
export function useDashboard() {
  const [snapshot, setSnapshot] = useState<Snapshot | null>(null)
  const [connection, setConnection] = useState<Connection>('connecting')
  const [history, setHistory] = useState<HistoryPoint[]>([])
  const lastMessageAt = useRef(0)

  useEffect(() => {
    // 서버가 기억하는 최근 10분을 먼저 받아서, 새로고침해도 그래프가 비지 않게 한다.
    fetch('/api/v1/dashboard/history')
      .then((r) => (r.ok ? r.json() : []))
      .then((points: ServerPoint[]) => {
        const loaded = points.map(fromServer)
        setHistory((prev) => {
          const firstLive = prev.length ? prev[0].t : Infinity
          return [...loaded.filter((p) => p.t < firstLive), ...prev]
        })
      })
      .catch(() => undefined)

    const source = new EventSource('/api/v1/dashboard/stream')
    source.addEventListener('snapshot', (event) => {
      const data = JSON.parse((event as MessageEvent).data) as Snapshot
      lastMessageAt.current = Date.now()
      setConnection('live')
      setSnapshot(data)
      const t = new Date(data.generatedAt).getTime()
      setHistory((prev) => {
        const next = [
          ...prev,
          {
            t,
            rateRemaining: data.solvedAc.rateRemaining >= 0 ? data.solvedAc.rateRemaining : null,
            pending: Math.max(0, data.outbox.pending),
            sending: Math.max(0, data.outbox.sending),
            ok: data.solvedAc.lastMinute.OK ?? 0,
            rateLimited: data.solvedAc.lastMinute.RATE_LIMITED ?? 0,
            serverError: data.solvedAc.lastMinute.SERVER_ERROR ?? 0,
          },
        ]
        // 같은 시각의 점이 history와 SSE로 두 번 들어올 수 있어서 시각 기준으로 하나만 남긴다.
        const seen = new Set<number>()
        return next.filter((p) => p.t >= t - HISTORY_MS && !seen.has(p.t) && seen.add(p.t) !== undefined)
      })
    })
    source.onerror = () => setConnection('lost')
    // 서버가 멈췄는데 연결은 살아 있는 경우를 잡으려고, 6초 넘게 소식이 없으면 끊긴 걸로 본다.
    const watchdog = window.setInterval(() => {
      if (lastMessageAt.current && Date.now() - lastMessageAt.current > 6000) {
        setConnection('lost')
      }
    }, 1000)
    return () => {
      source.close()
      window.clearInterval(watchdog)
    }
  }, [])

  return { snapshot, connection, history }
}

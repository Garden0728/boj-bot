// 서버의 DashboardSnapshot과 같은 모양
export type SolvedAcState = 'UP' | 'LIMITED' | 'DOWN' | 'UNKNOWN'

export interface LatencyPoint {
  at: string
  count: number
  endToEndP99Ms: number | null
  afterDetectP99Ms: number | null
}

export interface Snapshot {
  generatedAt: string
  health: {
    server: boolean
    database: boolean
    redis: boolean
    solvedAc: SolvedAcState
    notifier: boolean
    notifierError: string | null
  }
  latency: {
    windowMinutes: number
    sloMs: number
    count: number
    endToEndP50Ms: number | null
    endToEndP99Ms: number | null
    afterDetectP50Ms: number | null
    afterDetectP99Ms: number | null
    series: LatencyPoint[]
  }
  outbox: { pending: number; sending: number; sent: number; oldestUnsentAgeMs: number | null }
  solvedAc: {
    rateLimit: number
    rateRemaining: number
    lastMinute: Record<string, number>
    lastCallAt: string | null
  }
  collector: {
    members: number | null
    checked: number | null
    failed: number | null
    saved: number | null
    rateLimited: boolean | null
    lastRoundAt: string | null
  }
}

export interface DemoFaults {
  solvedAcDown: boolean
  solvedAcErrorRate: number
  solvedAcDelayMs: number
  slackDown: boolean
}

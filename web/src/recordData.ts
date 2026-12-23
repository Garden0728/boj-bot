// docs/records/records.json을 빌드할 때 그대로 가져온다. 숫자는 실험과 측정에서 나온 값만 적는다.
import data from '../../docs/records/records.json'

export type SloStatus = 'met' | 'at-risk' | 'missed'

export interface RecordRow {
  label: string
  values: number[]
  highlight?: boolean
}

export interface RecordEntry {
  id: string
  date: string
  step: string
  title: string
  problem: string
  method: string
  measurement: string
  columns: string[]
  rows: RecordRow[]
  highlights: { metric: string; before: number; after: number; unit: string }[]
  remaining: string[]
  raw: string | null
  blog: string | null
}

export interface Records {
  slo: { name: string; status: SloStatus; current: string; note: string }[]
  entries: RecordEntry[]
  trends: { metric: string; unit: string; points: { label: string; value: number }[] }[]
}

export const records = data as Records

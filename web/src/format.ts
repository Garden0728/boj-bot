export function ms(value: number | null | undefined): string {
  if (value === null || value === undefined) return '-'
  if (value < 1000) return `${Math.round(value)}ms`
  return `${(value / 1000).toFixed(1)}초`
}

export function clock(value: string | number | null | undefined): string {
  if (value === null || value === undefined) return '-'
  const d = new Date(value)
  return d.toLocaleTimeString('ko-KR', { hour12: false })
}

export function hhmm(t: number): string {
  const d = new Date(t)
  return `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`
}

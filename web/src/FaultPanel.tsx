import { useEffect, useState } from 'react'
import type { DemoFaults } from './types'

/** 데모 모드일 때만 보이는 장애 스위치. 서버에 /api/v1/demo/faults가 없으면 아무것도 그리지 않는다. */
export function FaultPanel() {
  const [faults, setFaults] = useState<DemoFaults | null>(null)
  const [busy, setBusy] = useState(false)

  useEffect(() => {
    fetch('/api/v1/demo/faults')
      .then((r) => (r.ok ? r.json() : null))
      .then(setFaults)
      .catch(() => setFaults(null))
  }, [])

  if (!faults) return null

  const apply = async (patch: Partial<DemoFaults>) => {
    setBusy(true)
    try {
      const r = await fetch('/api/v1/demo/faults', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(patch),
      })
      if (r.ok) setFaults(await r.json())
    } finally {
      setBusy(false)
    }
  }

  const switches: { label: string; on: boolean; toggle: () => void }[] = [
    { label: 'solved.ac 끄기', on: faults.solvedAcDown, toggle: () => apply({ solvedAcDown: !faults.solvedAcDown }) },
    { label: '슬랙 끄기', on: faults.slackDown, toggle: () => apply({ slackDown: !faults.slackDown }) },
    {
      label: 'solved.ac 오류 30%',
      on: faults.solvedAcErrorRate > 0,
      toggle: () => apply({ solvedAcErrorRate: faults.solvedAcErrorRate > 0 ? 0 : 0.3 }),
    },
    {
      label: 'solved.ac 응답 2초 지연',
      on: faults.solvedAcDelayMs > 0,
      toggle: () => apply({ solvedAcDelayMs: faults.solvedAcDelayMs > 0 ? 0 : 2000 }),
    },
  ]
  const anyOn = switches.some((s) => s.on)

  return (
    <section className="section">
      <div className="section-head">
        <h2>장애 스위치</h2>
        <p>데모 모드에서만 보여요. 눌러서 장애를 내고 위의 숫자와 그래프가 어떻게 바뀌는지 봐요.</p>
      </div>
      <div className="faults">
        {switches.map((s) => (
          <button key={s.label} className={s.on ? 'fault on' : 'fault'} onClick={s.toggle} disabled={busy}>
            <span className="fault-dot" />
            {s.label}
            <span className="fault-state">{s.on ? '켜짐' : '꺼짐'}</span>
          </button>
        ))}
        <button
          className="recover"
          disabled={busy || !anyOn}
          onClick={() => apply({ solvedAcDown: false, slackDown: false, solvedAcErrorRate: 0, solvedAcDelayMs: 0 })}
        >
          모두 복구
        </button>
      </div>
    </section>
  )
}

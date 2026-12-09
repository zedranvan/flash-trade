import { useEffect, useState } from 'react'
import { CheckCircle2, QrCode, ShieldAlert, Ticket as TicketIcon } from 'lucide-react'
import { formatDateTime, ticketApi } from '../api/client'
import type { Ticket } from '../types'

interface CheckInViewProps {
  initialCode: string
  myTickets: Ticket[]
  onVerified: () => void
}

const GATES = ['GATE-A1', 'GATE-A2', 'GATE-VIP', 'GATE-NORTH']

export function CheckInView({ initialCode, myTickets, onVerified }: CheckInViewProps) {
  const [ticketCode, setTicketCode] = useState(initialCode)
  const [gateId, setGateId] = useState('GATE-A1')
  const [loading, setLoading] = useState(false)
  const [result, setResult] = useState<
    | { ok: true; ticket: Ticket }
    | { ok: false; message: string }
    | null
  >(null)

  useEffect(() => {
    if (initialCode) {
      setTicketCode(initialCode)
    }
  }, [initialCode])

  const handleVerify = async (e: React.FormEvent) => {
    e.preventDefault()
    if (!ticketCode.trim()) return
    setLoading(true)
    setResult(null)
    try {
      const verified = await ticketApi.verify(ticketCode, gateId)
      setResult({ ok: true, ticket: verified })
      onVerified()
    } catch (err) {
      setResult({
        ok: false,
        message: err instanceof Error ? err.message : '核銷失敗',
      })
    } finally {
      setLoading(false)
    }
  }

  const unusedTickets = myTickets.filter((t) => t.status === 'ISSUED')

  return (
    <div className="mx-auto max-w-2xl space-y-6">
      <div>
        <h1 className="text-2xl font-bold text-white">閘機核銷終端</h1>
        <p className="mt-1 text-sm text-zinc-400">
          入口採用 Redis SETNX 防抖 + 數據庫狀態機原子更新兜底，同一張電子票僅允許核銷一次。
        </p>
      </div>

      <form
        onSubmit={handleVerify}
        className="space-y-5 rounded-3xl border border-zinc-800 bg-zinc-900/70 p-6 sm:p-8"
      >
        <div>
          <label className="mb-2 block text-xs font-semibold uppercase tracking-wider text-zinc-400">
            選擇檢票閘機
          </label>
          <div className="grid grid-cols-2 gap-2 sm:grid-cols-4">
            {GATES.map((g) => (
              <button
                key={g}
                type="button"
                onClick={() => setGateId(g)}
                className={`rounded-xl border py-2 text-xs font-mono font-semibold transition ${
                  gateId === g
                    ? 'border-emerald-400 bg-emerald-500/15 text-emerald-300'
                    : 'border-zinc-800 bg-zinc-950 text-zinc-400 hover:border-zinc-700 hover:text-zinc-200'
                }`}
              >
                {g}
              </button>
            ))}
          </div>
        </div>

        <div>
          <label className="mb-2 block text-xs font-semibold uppercase tracking-wider text-zinc-400">
            電子票碼 (Ticket Code)
          </label>
          <div className="relative">
            <QrCode className="pointer-events-none absolute left-4 top-1/2 h-5 w-5 -translate-y-1/2 text-zinc-500" />
            <input
              required
              value={ticketCode}
              onChange={(e) => setTicketCode(e.target.value)}
              placeholder="輸入或貼上電子票碼，例如 TKT-..."
              className="w-full rounded-2xl border border-zinc-800 bg-zinc-950 py-3.5 pl-12 pr-4 font-mono text-sm text-white placeholder-zinc-600 outline-none transition focus:border-emerald-500/70"
            />
          </div>
        </div>

        {unusedTickets.length > 0 && (
          <div>
            <p className="mb-2 text-xs text-zinc-500">快速填入我名下未使用的電子票：</p>
            <div className="flex flex-wrap gap-2">
              {unusedTickets.slice(0, 6).map((t) => (
                <button
                  key={t.id}
                  type="button"
                  onClick={() => setTicketCode(t.ticketCode)}
                  className="inline-flex items-center gap-1.5 rounded-lg border border-zinc-800 bg-zinc-950 px-2.5 py-1.5 font-mono text-xs text-zinc-300 transition hover:border-emerald-500/50 hover:text-emerald-300"
                >
                  <TicketIcon className="h-3.5 w-3.5 text-emerald-400" />
                  <span>{t.ticketCode}</span>
                </button>
              ))}
            </div>
          </div>
        )}

        <button
          type="submit"
          disabled={loading}
          className="w-full rounded-2xl bg-emerald-400 py-3.5 text-sm font-bold text-zinc-950 shadow-lg shadow-emerald-500/20 transition hover:bg-emerald-300 disabled:opacity-50"
        >
          {loading ? '閘機校驗中...' : '立即核銷放行'}
        </button>
      </form>

      {result && (
        <div
          className={`flex items-start gap-4 rounded-2xl border p-5 ${
            result.ok
              ? 'border-emerald-500/40 bg-emerald-500/10'
              : 'border-rose-500/40 bg-rose-500/10'
          }`}
        >
          {result.ok ? (
            <>
              <CheckCircle2 className="mt-0.5 h-7 w-7 shrink-0 text-emerald-400" />
              <div className="space-y-1">
                <h3 className="text-base font-bold text-emerald-200">核銷成功 · 允許入場</h3>
                <p className="font-mono text-xs text-emerald-300/90">
                  票碼：{result.ticket.ticketCode}
                </p>
                <p className="text-xs text-zinc-300">
                  閘機：{result.ticket.gateId} · 時間：{formatDateTime(result.ticket.verifiedAt)}
                </p>
              </div>
            </>
          ) : (
            <>
              <ShieldAlert className="mt-0.5 h-7 w-7 shrink-0 text-rose-400" />
              <div className="space-y-1">
                <h3 className="text-base font-bold text-rose-200">攔截：核銷未通過</h3>
                <p className="text-sm text-rose-300">{result.message}</p>
              </div>
            </>
          )}
        </div>
      )}
    </div>
  )
}

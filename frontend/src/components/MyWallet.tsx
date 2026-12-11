import { useEffect, useState } from 'react'
import { QRCodeSVG } from 'qrcode.react'
import {
  CheckCircle2,
  Clock,
  Copy,
  CreditCard,
  QrCode,
  RefreshCw,
  Ticket as TicketIcon,
  XCircle,
} from 'lucide-react'
import {
  formatDateTime,
  formatMoney,
  orderApi,
  waitlistApi,
} from '../api/client'
import type { EventWithTiers, Order, Ticket, WaitingQueueEntry } from '../types'

interface MyWalletProps {
  events: EventWithTiers[]
  orders: Order[]
  tickets: Ticket[]
  waitlist: WaitingQueueEntry[]
  loading: boolean
  onRefresh: () => void
  onQuickCheckIn: (ticketCode: string) => void
}

function Countdown({ expireAt }: { expireAt: string }) {
  const [remain, setRemain] = useState('')

  useEffect(() => {
    const update = () => {
      const diff = new Date(expireAt).getTime() - Date.now()
      if (diff <= 0) {
        setRemain('已超時')
        return
      }
      const mins = Math.floor(diff / 60000)
      const secs = Math.floor((diff % 60000) / 1000)
      setRemain(`${String(mins).padStart(2, '0')}:${String(secs).padStart(2, '0')}`)
    }
    update()
    const timer = setInterval(update, 1000)
    return () => clearInterval(timer)
  }, [expireAt])

  return <span className="font-mono font-semibold text-amber-300">{remain}</span>
}

export function MyWallet({
  events,
  orders,
  tickets,
  waitlist,
  loading,
  onRefresh,
  onQuickCheckIn,
}: MyWalletProps) {
  const [busyId, setBusyId] = useState<string | null>(null)
  const [toast, setToast] = useState<{ type: 'ok' | 'err'; text: string } | null>(null)

  const tierLookup = new Map<number, { eventTitle: string; tierName: string; venue: string }>()
  for (const item of events) {
    for (const t of item.tiers) {
      tierLookup.set(t.id, {
        eventTitle: item.event.title,
        tierName: t.tierName,
        venue: `${item.event.venueName || ''}${item.event.city ? ` · ${item.event.city}` : ''}`,
      })
    }
  }

  const showToast = (type: 'ok' | 'err', text: string) => {
    setToast({ type, text })
    setTimeout(() => setToast(null), 4000)
  }

  const handlePay = async (orderId: number) => {
    setBusyId(`pay-${orderId}`)
    try {
      await orderApi.pay(orderId)
      showToast('ok', `訂單 #${orderId} 支付成功，電子票已自動出票！`)
      onRefresh()
    } catch (err) {
      showToast('err', err instanceof Error ? err.message : '支付失敗')
    } finally {
      setBusyId(null)
    }
  }

  const handleCancelOrder = async (orderId: number) => {
    setBusyId(`cancel-${orderId}`)
    try {
      await orderApi.cancel(orderId)
      showToast('ok', `訂單 #${orderId} 已取消，庫存與優惠碼已回補（如有候補已自動配票）。`)
      onRefresh()
    } catch (err) {
      showToast('err', err instanceof Error ? err.message : '取消失敗')
    } finally {
      setBusyId(null)
    }
  }

  const handleCancelWaitlist = async (id: number) => {
    setBusyId(`wl-${id}`)
    try {
      await waitlistApi.cancel(id)
      showToast('ok', '已取消該候補排隊記錄。')
      onRefresh()
    } catch (err) {
      showToast('err', err instanceof Error ? err.message : '取消候補失敗')
    } finally {
      setBusyId(null)
    }
  }

  const copyCode = async (code: string) => {
    try {
      await navigator.clipboard.writeText(code)
      showToast('ok', `已複製票碼：${code}`)
    } catch {
      showToast('err', '複製失敗，請手動選取')
    }
  }

  const statusBadge = (status: string) => {
    switch (status) {
      case 'PAID':
        return 'bg-emerald-500/15 text-emerald-300 ring-1 ring-emerald-500/30'
      case 'CREATED':
        return 'bg-amber-500/15 text-amber-300 ring-1 ring-amber-500/30'
      case 'CANCELLED':
      case 'EXPIRED':
        return 'bg-zinc-800 text-zinc-400 ring-1 ring-zinc-700'
      default:
        return 'bg-zinc-800 text-zinc-300'
    }
  }

  const statusLabel = (status: string) => {
    switch (status) {
      case 'CREATED':
        return '待支付'
      case 'PAID':
        return '已支付'
      case 'CANCELLED':
        return '已取消'
      case 'EXPIRED':
        return '已超時'
      default:
        return status
    }
  }

  return (
    <div className="space-y-10">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-2xl font-bold text-white">我的票夾與訂單</h1>
          <p className="mt-1 text-sm text-zinc-400">
            管理待支付訂單、出示 QR Code 電子票，或追蹤售罄候補進度。
          </p>
        </div>
        <button
          onClick={onRefresh}
          disabled={loading}
          className="inline-flex items-center gap-2 rounded-xl border border-zinc-800 bg-zinc-900 px-3.5 py-2 text-xs font-medium text-zinc-200 transition hover:bg-zinc-800"
        >
          <RefreshCw className={`h-3.5 w-3.5 ${loading ? 'animate-spin' : ''}`} />
          <span>重新整理</span>
        </button>
      </div>

      {toast && (
        <div
          className={`rounded-xl border px-4 py-3 text-sm ${
            toast.type === 'ok'
              ? 'border-emerald-500/30 bg-emerald-500/10 text-emerald-200'
              : 'border-rose-500/30 bg-rose-500/10 text-rose-200'
          }`}
        >
          {toast.text}
        </div>
      )}

      {/* Section 1: E-Tickets with QR Code */}
      <section className="space-y-4">
        <div className="flex items-center gap-2">
          <TicketIcon className="h-5 w-5 text-emerald-400" />
          <h2 className="text-lg font-semibold text-white">電子票 ({tickets.length})</h2>
        </div>

        {tickets.length === 0 ? (
          <div className="rounded-2xl border border-dashed border-zinc-800 bg-zinc-900/30 p-8 text-center text-sm text-zinc-500">
            尚無已出票的電子票，完成訂單付款後將自動生成。
          </div>
        ) : (
          <div className="grid gap-5 md:grid-cols-2">
            {tickets.map((t) => {
              const meta = tierLookup.get(t.tierId)
              const used = t.status === 'USED'
              return (
                <div
                  key={t.id}
                  className={`relative flex flex-col justify-between gap-4 overflow-hidden rounded-2xl border p-5 sm:flex-row sm:items-center ${
                    used
                      ? 'border-zinc-800/80 bg-zinc-900/40 opacity-75'
                      : 'border-emerald-500/30 bg-gradient-to-br from-zinc-900 to-zinc-950'
                  }`}
                >
                  <div className="min-w-0 flex-1 space-y-2">
                    <div className="flex items-center gap-2">
                      <span
                        className={`rounded-full px-2.5 py-0.5 text-[11px] font-semibold ${
                          used
                            ? 'bg-zinc-800 text-zinc-400'
                            : 'bg-emerald-500/20 text-emerald-300'
                        }`}
                      >
                        {used ? '已核銷入場' : '有效電子票'}
                      </span>
                      <span className="text-xs text-zinc-500">訂單 #{t.orderId}</span>
                    </div>
                    <h3 className="truncate text-base font-bold text-white">
                      {meta?.eventTitle || `票檔 #${t.tierId}`}
                    </h3>
                    <p className="text-xs text-zinc-400">
                      {meta?.tierName || '標準票'} {meta?.venue ? `· ${meta.venue}` : ''}
                    </p>
                    <div className="flex items-center gap-2 pt-1">
                      <code className="rounded-lg bg-zinc-950 px-2.5 py-1 font-mono text-xs text-emerald-300 ring-1 ring-zinc-800">
                        {t.ticketCode}
                      </code>
                      <button
                        onClick={() => copyCode(t.ticketCode)}
                        title="複製票碼"
                        className="rounded-lg p-1.5 text-zinc-400 hover:bg-zinc-800 hover:text-white"
                      >
                        <Copy className="h-3.5 w-3.5" />
                      </button>
                      {!used && (
                        <button
                          onClick={() => onQuickCheckIn(t.ticketCode)}
                          className="inline-flex items-center gap-1 rounded-lg bg-zinc-800 px-2.5 py-1 text-xs font-medium text-zinc-200 transition hover:bg-emerald-400 hover:text-zinc-950"
                        >
                          <QrCode className="h-3 w-3" />
                          <span>去核銷</span>
                        </button>
                      )}
                    </div>
                    {used && t.verifiedAt && (
                      <p className="text-[11px] text-zinc-500">
                        核銷閘機：{t.gateId || 'N/A'} · {formatDateTime(t.verifiedAt)}
                      </p>
                    )}
                  </div>

                  <div className="flex shrink-0 flex-col items-center justify-center rounded-xl bg-white p-2.5 shadow-inner">
                    <QRCodeSVG value={t.ticketCode} size={88} level="M" />
                    <span className="mt-1 font-mono text-[9px] font-semibold tracking-wider text-zinc-800">
                      SCAN AT GATE
                    </span>
                  </div>
                </div>
              )
            })}
          </div>
        )}
      </section>

      {/* Section 2: Orders */}
      <section className="space-y-4">
        <div className="flex items-center gap-2">
          <CreditCard className="h-5 w-5 text-violet-400" />
          <h2 className="text-lg font-semibold text-white">我的訂單 ({orders.length})</h2>
        </div>

        {orders.length === 0 ? (
          <div className="rounded-2xl border border-dashed border-zinc-800 bg-zinc-900/30 p-8 text-center text-sm text-zinc-500">
            還沒有任何訂單記錄，去演出大廳挑選一場吧。
          </div>
        ) : (
          <div className="space-y-3">
            {orders.map((o) => {
              const meta = tierLookup.get(o.tierId)
              const isPending = o.status === 'CREATED'
              return (
                <div
                  key={o.id}
                  className="flex flex-col justify-between gap-4 rounded-2xl border border-zinc-800/90 bg-zinc-900/60 p-5 sm:flex-row sm:items-center"
                >
                  <div className="space-y-1.5">
                    <div className="flex flex-wrap items-center gap-2">
                      <span className="font-mono text-xs text-zinc-500">#{o.id}</span>
                      <span
                        className={`rounded-full px-2.5 py-0.5 text-[11px] font-semibold ${statusBadge(o.status)}`}
                      >
                        {statusLabel(o.status)}
                      </span>
                      {isPending && (
                        <span className="inline-flex items-center gap-1 text-xs text-zinc-400">
                          <Clock className="h-3.5 w-3.5 text-amber-400" />
                          剩餘支付時間 <Countdown expireAt={o.expireAt} />
                        </span>
                      )}
                    </div>
                    <h3 className="text-base font-semibold text-white">
                      {meta?.eventTitle || `票檔 #${o.tierId}`}
                      <span className="ml-2 text-sm font-normal text-zinc-400">
                        {meta?.tierName} × {o.quantity}
                      </span>
                    </h3>
                    <div className="flex flex-wrap gap-x-4 gap-y-1 text-xs text-zinc-500">
                      <span>建立於 {formatDateTime(o.createdAt)}</span>
                      {o.discountCents ? (
                        <span className="text-emerald-400">
                          已優惠 -{formatMoney(o.discountCents)}
                        </span>
                      ) : null}
                      {o.paymentNo && <span className="font-mono">流水號 {o.paymentNo}</span>}
                    </div>
                  </div>

                  <div className="flex flex-wrap items-center gap-3 sm:flex-nowrap">
                    <div className="mr-2 text-right">
                      <div className="text-xs text-zinc-500">實付金額</div>
                      <div className="text-lg font-bold text-white">
                        {formatMoney(o.totalCents)}
                      </div>
                    </div>
                    {isPending && (
                      <>
                        <button
                          disabled={busyId !== null}
                          onClick={() => handlePay(o.id)}
                          className="inline-flex items-center gap-1.5 rounded-xl bg-emerald-400 px-4 py-2 text-xs font-bold text-zinc-950 transition hover:bg-emerald-300 disabled:opacity-50"
                        >
                          <CheckCircle2 className="h-3.5 w-3.5" />
                          <span>{busyId === `pay-${o.id}` ? '支付中...' : '模擬支付'}</span>
                        </button>
                        <button
                          disabled={busyId !== null}
                          onClick={() => handleCancelOrder(o.id)}
                          className="inline-flex items-center gap-1.5 rounded-xl border border-zinc-700 bg-zinc-900 px-3.5 py-2 text-xs font-medium text-zinc-300 transition hover:border-rose-500/50 hover:text-rose-300 disabled:opacity-50"
                        >
                          <XCircle className="h-3.5 w-3.5" />
                          <span>取消</span>
                        </button>
                      </>
                    )}
                  </div>
                </div>
              )
            })}
          </div>
        )}
      </section>

      {/* Section 3: Waitlist */}
      <section className="space-y-4">
        <div className="flex items-center gap-2">
          <Clock className="h-5 w-5 text-amber-400" />
          <h2 className="text-lg font-semibold text-white">候補隊列 ({waitlist.length})</h2>
        </div>

        {waitlist.length === 0 ? (
          <div className="rounded-2xl border border-dashed border-zinc-800 bg-zinc-900/30 p-6 text-center text-sm text-zinc-500">
            目前沒有排隊中的候補記錄。
          </div>
        ) : (
          <div className="space-y-2.5">
            {waitlist.map((w) => {
              const meta = tierLookup.get(w.tierId)
              return (
                <div
                  key={w.id}
                  className="flex flex-wrap items-center justify-between gap-3 rounded-2xl border border-zinc-800 bg-zinc-900/50 px-5 py-4"
                >
                  <div>
                    <div className="flex items-center gap-2">
                      <span
                        className={`rounded-full px-2.5 py-0.5 text-[11px] font-semibold ${
                          w.status === 'ALLOCATED'
                            ? 'bg-emerald-500/20 text-emerald-300'
                            : w.status === 'WAITING'
                              ? 'bg-amber-500/20 text-amber-300'
                              : 'bg-zinc-800 text-zinc-400'
                        }`}
                      >
                        {w.status}
                      </span>
                      <span className="text-sm font-semibold text-white">
                        {meta?.eventTitle || `票檔 #${w.tierId}`} · {meta?.tierName || ''} ×{' '}
                        {w.quantity}
                      </span>
                    </div>
                    <p className="mt-1 text-xs text-zinc-500">
                      加入時間：{formatDateTime(w.createdAt)}
                      {w.allocatedOrderId ? ` · 已自動生成訂單 #${w.allocatedOrderId}` : ''}
                    </p>
                  </div>
                  {w.status === 'WAITING' && (
                    <button
                      disabled={busyId !== null}
                      onClick={() => handleCancelWaitlist(w.id)}
                      className="rounded-xl border border-zinc-700 px-3 py-1.5 text-xs text-zinc-300 hover:border-rose-500/50 hover:text-rose-300"
                    >
                      退出排隊
                    </button>
                  )}
                </div>
              )
            })}
          </div>
        )}
      </section>
    </div>
  )
}

import { useEffect, useMemo, useState } from 'react'
import {
  Calendar,
  CheckCircle2,
  Clock,
  MapPin,
  Minus,
  Plus,
  Sparkles,
  Tag,
  X,
} from 'lucide-react'
import { formatDateTime, formatMoney, orderApi, waitlistApi } from '../api/client'
import type { AuthUser, EventWithTiers, Order, PromoCode } from '../types'

interface CheckoutDrawerProps {
  eventItem: EventWithTiers | null
  promos: PromoCode[]
  user: AuthUser | null
  onClose: () => void
  onRequireAuth: () => void
  onOrderCreated: (order: Order) => void
  onWaitlistJoined: () => void
}

export function CheckoutDrawer({
  eventItem,
  promos,
  user,
  onClose,
  onRequireAuth,
  onOrderCreated,
  onWaitlistJoined,
}: CheckoutDrawerProps) {
  const [selectedTierId, setSelectedTierId] = useState<number | null>(null)
  const [quantity, setQuantity] = useState(1)
  const [promoCode, setPromoCode] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [successMsg, setSuccessMsg] = useState<string | null>(null)

  useEffect(() => {
    if (eventItem) {
      const firstAvailable =
        eventItem.tiers.find((t) => t.stock > 0) || eventItem.tiers[0] || null
      setSelectedTierId(firstAvailable ? firstAvailable.id : null)
      setQuantity(1)
      setPromoCode('')
      setError(null)
      setSuccessMsg(null)
    }
  }, [eventItem])

  const selectedTier = useMemo(
    () => eventItem?.tiers.find((t) => t.id === selectedTierId) || null,
    [eventItem, selectedTierId]
  )

  const activePromo = useMemo(() => {
    const code = promoCode.trim().toUpperCase()
    if (!code) return null
    return promos.find((p) => p.code.toUpperCase() === code && p.active) || null
  }, [promoCode, promos])

  if (!eventItem) return null

  const { event, tiers } = eventItem
  const isSoldOut = selectedTier ? selectedTier.stock <= 0 : true
  const maxQty = selectedTier
    ? isSoldOut
      ? Math.max(1, selectedTier.limitPerUser)
      : Math.max(1, Math.min(selectedTier.stock, selectedTier.limitPerUser))
    : 1

  const subtotalCents = selectedTier ? selectedTier.priceCents * quantity : 0
  const estimatedDiscountCents = (() => {
    if (!activePromo || !subtotalCents) return 0
    if (activePromo.discountType === 'PERCENT') {
      return Math.floor((subtotalCents * activePromo.discountValue) / 100)
    }
    return Math.min(subtotalCents, activePromo.discountValue)
  })()
  const finalCents = Math.max(0, subtotalCents - estimatedDiscountCents)

  const handleCheckout = async () => {
    if (!user) {
      onRequireAuth()
      return
    }
    if (!selectedTier) return
    setError(null)
    setSuccessMsg(null)
    setSubmitting(true)
    try {
      if (isSoldOut) {
        await waitlistApi.join(selectedTier.id, quantity)
        setSuccessMsg('已加入候補隊列！有釋放庫存時系統將自動為你鎖定訂單。')
        onWaitlistJoined()
      } else {
        const order = await orderApi.place(selectedTier.id, quantity, promoCode)
        onOrderCreated(order)
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : '操作失敗')
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <div className="fixed inset-0 z-50 flex justify-end bg-black/75 backdrop-blur-sm">
      <div className="flex h-full w-full max-w-lg flex-col border-l border-zinc-800 bg-zinc-950 shadow-2xl">
        {/* Header */}
        <div className="flex items-start justify-between border-b border-zinc-800/90 p-5 sm:p-6">
          <div className="pr-4">
            <span className="text-[11px] font-semibold uppercase tracking-wider text-emerald-400">
              {event.performer || event.eventType || 'LIVE EVENT'}
            </span>
            <h2 className="mt-1 text-lg font-bold text-white">{event.title}</h2>
            <div className="mt-2 flex flex-wrap gap-x-4 gap-y-1 text-xs text-zinc-400">
              <span className="inline-flex items-center gap-1">
                <Calendar className="h-3.5 w-3.5 text-zinc-500" />
                {formatDateTime(event.eventTime)}
              </span>
              <span className="inline-flex items-center gap-1">
                <MapPin className="h-3.5 w-3.5 text-zinc-500" />
                {event.venueName} · {event.city}
              </span>
            </div>
          </div>
          <button
            onClick={onClose}
            className="rounded-full p-2 text-zinc-400 transition hover:bg-zinc-900 hover:text-white"
          >
            <X className="h-5 w-5" />
          </button>
        </div>

        {/* Scrollable Body */}
        <div className="flex-1 space-y-6 overflow-y-auto p-5 sm:p-6">
          {/* Tier Selector */}
          <div>
            <h3 className="mb-3 text-xs font-semibold uppercase tracking-wider text-zinc-400">
              選擇票檔
            </h3>
            <div className="space-y-2.5">
              {tiers.map((tier) => {
                const active = tier.id === selectedTierId
                const soldOut = tier.stock <= 0
                return (
                  <button
                    key={tier.id}
                    type="button"
                    onClick={() => {
                      setSelectedTierId(tier.id)
                      setQuantity(1)
                      setError(null)
                      setSuccessMsg(null)
                    }}
                    className={`flex w-full items-center justify-between rounded-2xl border p-4 text-left transition ${
                      active
                        ? 'border-emerald-400/80 bg-emerald-500/10'
                        : 'border-zinc-800 bg-zinc-900/60 hover:border-zinc-700'
                    }`}
                  >
                    <div>
                      <div className="flex items-center gap-2">
                        <span className="font-semibold text-white">{tier.tierName}</span>
                        <span className="rounded bg-zinc-800 px-1.5 py-0.5 text-[10px] font-mono text-zinc-400">
                          {tier.tierCode}
                        </span>
                      </div>
                      <p className="mt-1 text-xs text-zinc-400">
                        {soldOut ? (
                          <span className="text-amber-400">已售罄 · 支援候補排隊</span>
                        ) : (
                          <span>
                            剩餘 <strong className="text-zinc-200">{tier.stock}</strong> 張 · 每人限購{' '}
                            {tier.limitPerUser} 張
                          </span>
                        )}
                      </p>
                    </div>
                    <div className="text-right">
                      <div className="text-base font-bold text-white">
                        {formatMoney(tier.priceCents)}
                      </div>
                    </div>
                  </button>
                )
              })}
            </div>
          </div>

          {/* Quantity */}
          {selectedTier && (
            <div className="flex items-center justify-between rounded-2xl border border-zinc-800 bg-zinc-900/50 p-4">
              <div>
                <p className="text-sm font-medium text-white">
                  {isSoldOut ? '候補數量' : '購買數量'}
                </p>
                <p className="text-xs text-zinc-500">
                  單用戶上限 {selectedTier.limitPerUser} 張
                </p>
              </div>
              <div className="flex items-center gap-3">
                <button
                  type="button"
                  onClick={() => setQuantity((q) => Math.max(1, q - 1))}
                  className="flex h-8 w-8 items-center justify-center rounded-full border border-zinc-700 bg-zinc-900 text-zinc-200 transition hover:bg-zinc-800"
                >
                  <Minus className="h-3.5 w-3.5" />
                </button>
                <span className="w-6 text-center text-sm font-bold text-white">{quantity}</span>
                <button
                  type="button"
                  onClick={() => setQuantity((q) => Math.min(maxQty, q + 1))}
                  className="flex h-8 w-8 items-center justify-center rounded-full border border-zinc-700 bg-zinc-900 text-zinc-200 transition hover:bg-zinc-800"
                >
                  <Plus className="h-3.5 w-3.5" />
                </button>
              </div>
            </div>
          )}

          {/* Promo Code (Only when in stock) */}
          {selectedTier && !isSoldOut && (
            <div>
              <label className="mb-2 flex items-center gap-1.5 text-xs font-semibold uppercase tracking-wider text-zinc-400">
                <Tag className="h-3.5 w-3.5 text-emerald-400" />
                <span>優惠碼（選填）</span>
              </label>
              <input
                value={promoCode}
                onChange={(e) => setPromoCode(e.target.value.toUpperCase())}
                placeholder="輸入優惠碼，例如 EARLY20"
                className="w-full rounded-xl border border-zinc-800 bg-zinc-900 px-3.5 py-2.5 text-sm font-mono uppercase text-white placeholder-zinc-600 outline-none transition focus:border-emerald-500/70"
              />
              {promos.filter((p) => p.active && p.usedCount < p.maxUses).length > 0 && (
                <div className="mt-2.5 flex flex-wrap gap-1.5">
                  {promos
                    .filter((p) => p.active && p.usedCount < p.maxUses)
                    .map((p) => (
                      <button
                        key={p.id}
                        type="button"
                        onClick={() => setPromoCode(p.code)}
                        className={`rounded-lg border px-2.5 py-1 text-[11px] font-mono transition ${
                          promoCode === p.code
                            ? 'border-emerald-400 bg-emerald-500/20 text-emerald-300'
                            : 'border-zinc-800 bg-zinc-900 text-zinc-400 hover:border-zinc-700 hover:text-zinc-200'
                        }`}
                      >
                        {p.code} (
                        {p.discountType === 'PERCENT'
                          ? `-${p.discountValue}%`
                          : `-${formatMoney(p.discountValue)}`}
                        , 餘 {p.maxUses - p.usedCount})
                      </button>
                    ))}
                </div>
              )}
            </div>
          )}

          {error && (
            <div className="rounded-xl border border-rose-500/30 bg-rose-500/10 p-3.5 text-xs text-rose-300">
              {error}
            </div>
          )}

          {successMsg && (
            <div className="flex items-start gap-2 rounded-xl border border-emerald-500/30 bg-emerald-500/10 p-3.5 text-xs text-emerald-300">
              <CheckCircle2 className="mt-0.5 h-4 w-4 shrink-0" />
              <span>{successMsg}</span>
            </div>
          )}
        </div>

        {/* Sticky Footer Summary */}
        <div className="border-t border-zinc-800/90 bg-zinc-900/80 p-5 sm:p-6">
          {!isSoldOut ? (
            <div className="mb-4 space-y-1.5 text-sm">
              <div className="flex justify-between text-zinc-400">
                <span>票面小計</span>
                <span>{formatMoney(subtotalCents)}</span>
              </div>
              {estimatedDiscountCents > 0 && (
                <div className="flex justify-between text-emerald-400">
                  <span>優惠碼折抵 ({activePromo?.code})</span>
                  <span>-{formatMoney(estimatedDiscountCents)}</span>
                </div>
              )}
              <div className="flex justify-between border-t border-zinc-800 pt-2 text-base font-bold text-white">
                <span>應付總計</span>
                <span>{formatMoney(finalCents)}</span>
              </div>
            </div>
          ) : (
            <div className="mb-4 flex items-center gap-2 rounded-xl border border-amber-500/20 bg-amber-500/10 px-3 py-2 text-xs text-amber-300">
              <Clock className="h-4 w-4 shrink-0" />
              <span>採用 PostgreSQL SKIP LOCKED 排隊機制，有人取消或超時將自動配票。</span>
            </div>
          )}

          <button
            type="button"
            disabled={submitting || !selectedTier}
            onClick={handleCheckout}
            className={`flex w-full items-center justify-center gap-2 rounded-2xl py-3.5 text-sm font-bold transition disabled:opacity-50 ${
              isSoldOut
                ? 'bg-amber-400 text-zinc-950 hover:bg-amber-300'
                : 'bg-emerald-400 text-zinc-950 shadow-lg shadow-emerald-500/20 hover:bg-emerald-300'
            }`}
          >
            <Sparkles className="h-4 w-4" />
            <span>
              {submitting
                ? '正在提交...'
                : !user
                  ? '請先登入後操作'
                  : isSoldOut
                    ? `加入候補隊列 (${quantity} 張)`
                    : `立即鎖票下單 · ${formatMoney(finalCents)}`}
            </span>
          </button>
        </div>
      </div>
    </div>
  )
}

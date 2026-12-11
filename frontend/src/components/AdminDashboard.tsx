import { useState } from 'react'
import {
  BarChart3,
  PlusCircle,
  RefreshCw,
  Save,
  Tag,
} from 'lucide-react'
import { adminApi, formatMoney, promoApi } from '../api/client'
import type { DashboardStats, EventWithTiers, PromoCode, TicketTier } from '../types'

interface AdminDashboardProps {
  stats: DashboardStats | null
  events: EventWithTiers[]
  promos: PromoCode[]
  onRefresh: () => void
}

export function AdminDashboard({
  stats,
  events,
  promos,
  onRefresh,
}: AdminDashboardProps) {
  const [notice, setNotice] = useState<{ type: 'ok' | 'err'; text: string } | null>(null)
  const [tierEdits, setTierEdits] = useState<
    Record<number, { stock: string; limitPerUser: string; priceDollars: string }>
  >({})

  // Create Event Form
  const [evTitle, setEvTitle] = useState('')
  const [evPerformer, setEvPerformer] = useState('')
  const [evVenue, setEvVenue] = useState('')
  const [evCity, setEvCity] = useState('Guangzhou')
  const [evTierName, setEvTierName] = useState('VIP Standing')
  const [evPriceDollars, setEvPriceDollars] = useState('88')
  const [evStock, setEvStock] = useState('50')

  // Create Promo Form
  const [promoCode, setPromoCode] = useState('')
  const [promoType, setPromoType] = useState<'PERCENT' | 'FIXED_CENTS'>('PERCENT')
  const [promoVal, setPromoVal] = useState('15')
  const [promoMaxUses, setPromoMaxUses] = useState('20')

  const flash = (type: 'ok' | 'err', text: string) => {
    setNotice({ type, text })
    setTimeout(() => setNotice(null), 4000)
  }

  const getTierDraft = (t: TicketTier) =>
    tierEdits[t.id] || {
      stock: String(t.stock),
      limitPerUser: String(t.limitPerUser),
      priceDollars: (t.priceCents / 100).toFixed(2),
    }

  const updateTierDraft = (
    t: TicketTier,
    field: 'stock' | 'limitPerUser' | 'priceDollars',
    val: string
  ) => {
    const cur = getTierDraft(t)
    setTierEdits((prev) => ({
      ...prev,
      [t.id]: { ...cur, [field]: val },
    }))
  }

  const saveTier = async (t: TicketTier) => {
    const draft = getTierDraft(t)
    try {
      await adminApi.updateTier(t.id, {
        stock: Number(draft.stock),
        limitPerUser: Number(draft.limitPerUser),
        priceCents: Math.round(Number(draft.priceDollars) * 100),
      })
      flash('ok', `已更新票檔「${t.tierName}」庫存與價格`)
      onRefresh()
    } catch (err) {
      flash('err', err instanceof Error ? err.message : '更新失敗')
    }
  }

  const handleCreateEvent = async (e: React.FormEvent) => {
    e.preventDefault()
    try {
      await adminApi.createEvent({
        externalId: `custom-${Date.now()}`,
        title: evTitle.trim(),
        eventType: 'concert',
        performer: evPerformer.trim() || evTitle.trim(),
        venueName: evVenue.trim() || 'Live House',
        city: evCity.trim() || 'Guangzhou',
        eventTime: new Date(Date.now() + 7 * 86400_000).toISOString(),
        sourceUrl: '',
        accentColor: '#8b5cf6',
        tiers: [
          {
            tierCode: 'VIP',
            tierName: evTierName.trim() || 'Standard',
            priceCents: Math.round(Number(evPriceDollars) * 100),
            stock: Number(evStock),
            limitPerUser: 2,
          },
        ],
      })
      setEvTitle('')
      setEvPerformer('')
      setEvVenue('')
      flash('ok', '新演出已上架並同步至演出大廳！')
      onRefresh()
    } catch (err) {
      flash('err', err instanceof Error ? err.message : '建立演出失敗')
    }
  }

  const handleCreatePromo = async (e: React.FormEvent) => {
    e.preventDefault()
    try {
      await promoApi.create({
        code: promoCode.trim().toUpperCase(),
        discountType: promoType,
        discountValue:
          promoType === 'PERCENT' ? Number(promoVal) : Math.round(Number(promoVal) * 100),
        maxUses: Number(promoMaxUses),
        expireAt: new Date(Date.now() + 30 * 86400_000).toISOString(),
      })
      setPromoCode('')
      flash('ok', '限量優惠碼建立成功！')
      onRefresh()
    } catch (err) {
      flash('err', err instanceof Error ? err.message : '建立優惠碼失敗')
    }
  }

  const kpis = [
    { label: '上架演出數', value: stats?.totalEvents ?? 0 },
    { label: '全站剩餘庫存', value: stats?.totalRemainingStock ?? 0 },
    { label: '已支付訂單', value: stats?.totalPaidOrders ?? 0 },
    { label: '累計營收', value: formatMoney(stats?.totalRevenueCents ?? 0), accent: true },
    { label: '已發行電子票', value: stats?.totalIssuedTickets ?? 0 },
    { label: '已核銷入場', value: stats?.totalVerifiedTickets ?? 0 },
  ]

  return (
    <div className="space-y-8">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-2.5">
          <BarChart3 className="h-6 w-6 text-violet-400" />
          <div>
            <h1 className="text-2xl font-bold text-white">營運管理後台</h1>
            <p className="text-xs text-zinc-400">即時監控營收與核銷、調整庫存、發布新演出與優惠碼</p>
          </div>
        </div>
        <button
          onClick={onRefresh}
          className="inline-flex items-center gap-1.5 rounded-xl border border-zinc-800 bg-zinc-900 px-3.5 py-2 text-xs font-medium text-zinc-200 hover:bg-zinc-800"
        >
          <RefreshCw className="h-3.5 w-3.5" />
          <span>刷新數據</span>
        </button>
      </div>

      {notice && (
        <div
          className={`rounded-xl border px-4 py-3 text-sm ${
            notice.type === 'ok'
              ? 'border-emerald-500/30 bg-emerald-500/10 text-emerald-200'
              : 'border-rose-500/30 bg-rose-500/10 text-rose-200'
          }`}
        >
          {notice.text}
        </div>
      )}

      {/* KPI Grid */}
      <div className="grid grid-cols-2 gap-4 lg:grid-cols-6">
        {kpis.map((k) => (
          <div
            key={k.label}
            className="rounded-2xl border border-zinc-800/90 bg-zinc-900/60 p-4"
          >
            <p className="text-xs text-zinc-500">{k.label}</p>
            <p
              className={`mt-2 text-xl font-bold ${
                k.accent ? 'text-emerald-400' : 'text-white'
              }`}
            >
              {k.value}
            </p>
          </div>
        ))}
      </div>

      {/* Tier Stock & Price Quick Editor */}
      <section className="rounded-2xl border border-zinc-800 bg-zinc-900/50 p-5 sm:p-6">
        <h2 className="mb-4 text-base font-semibold text-white">票檔庫存與限購即時調整</h2>
        <div className="overflow-x-auto">
          <table className="w-full min-w-[640px] text-left text-xs">
            <thead>
              <tr className="border-b border-zinc-800 text-zinc-500">
                <th className="pb-3 font-medium">演出 / 票檔</th>
                <th className="pb-3 font-medium">單價 ($)</th>
                <th className="pb-3 font-medium">剩餘庫存</th>
                <th className="pb-3 font-medium">每人限購</th>
                <th className="pb-3 text-right font-medium">操作</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-zinc-800/70">
              {events.flatMap((ev) =>
                ev.tiers.map((t) => {
                  const d = getTierDraft(t)
                  return (
                    <tr key={t.id} className="hover:bg-zinc-900/80">
                      <td className="py-3 pr-4">
                        <div className="font-medium text-zinc-100">{ev.event.title}</div>
                        <div className="text-[11px] text-zinc-500">
                          {t.tierName} ({t.tierCode})
                        </div>
                      </td>
                      <td className="py-3 pr-3">
                        <input
                          type="number"
                          step="0.01"
                          value={d.priceDollars}
                          onChange={(e) => updateTierDraft(t, 'priceDollars', e.target.value)}
                          className="w-24 rounded-lg border border-zinc-800 bg-zinc-950 px-2.5 py-1.5 text-white outline-none focus:border-emerald-500/60"
                        />
                      </td>
                      <td className="py-3 pr-3">
                        <input
                          type="number"
                          value={d.stock}
                          onChange={(e) => updateTierDraft(t, 'stock', e.target.value)}
                          className="w-20 rounded-lg border border-zinc-800 bg-zinc-950 px-2.5 py-1.5 text-white outline-none focus:border-emerald-500/60"
                        />
                      </td>
                      <td className="py-3 pr-3">
                        <input
                          type="number"
                          value={d.limitPerUser}
                          onChange={(e) => updateTierDraft(t, 'limitPerUser', e.target.value)}
                          className="w-20 rounded-lg border border-zinc-800 bg-zinc-950 px-2.5 py-1.5 text-white outline-none focus:border-emerald-500/60"
                        />
                      </td>
                      <td className="py-3 text-right">
                        <button
                          onClick={() => saveTier(t)}
                          className="inline-flex items-center gap-1 rounded-lg bg-zinc-800 px-3 py-1.5 text-xs font-medium text-zinc-200 transition hover:bg-emerald-400 hover:text-zinc-950"
                        >
                          <Save className="h-3.5 w-3.5" />
                          <span>儲存</span>
                        </button>
                      </td>
                    </tr>
                  )
                })
              )}
            </tbody>
          </table>
        </div>
      </section>

      {/* Forms Row: Create Event + Create Promo */}
      <div className="grid gap-6 lg:grid-cols-2">
        <form
          onSubmit={handleCreateEvent}
          className="space-y-4 rounded-2xl border border-zinc-800 bg-zinc-900/50 p-5 sm:p-6"
        >
          <div className="flex items-center gap-2">
            <PlusCircle className="h-5 w-5 text-emerald-400" />
            <h2 className="text-base font-semibold text-white">上架新演出</h2>
          </div>

          <div className="grid gap-3 sm:grid-cols-2">
            <input
              required
              value={evTitle}
              onChange={(e) => setEvTitle(e.target.value)}
              placeholder="演出名稱"
              className="rounded-xl border border-zinc-800 bg-zinc-950 px-3 py-2 text-sm text-white outline-none focus:border-emerald-500/60 sm:col-span-2"
            />
            <input
              value={evPerformer}
              onChange={(e) => setEvPerformer(e.target.value)}
              placeholder="藝人 / 樂團"
              className="rounded-xl border border-zinc-800 bg-zinc-950 px-3 py-2 text-sm text-white outline-none focus:border-emerald-500/60"
            />
            <input
              value={evCity}
              onChange={(e) => setEvCity(e.target.value)}
              placeholder="城市"
              className="rounded-xl border border-zinc-800 bg-zinc-950 px-3 py-2 text-sm text-white outline-none focus:border-emerald-500/60"
            />
            <input
              value={evVenue}
              onChange={(e) => setEvVenue(e.target.value)}
              placeholder="場館名稱"
              className="rounded-xl border border-zinc-800 bg-zinc-950 px-3 py-2 text-sm text-white outline-none focus:border-emerald-500/60 sm:col-span-2"
            />
            <input
              value={evTierName}
              onChange={(e) => setEvTierName(e.target.value)}
              placeholder="預設票檔名"
              className="rounded-xl border border-zinc-800 bg-zinc-950 px-3 py-2 text-sm text-white outline-none focus:border-emerald-500/60"
            />
            <div className="grid grid-cols-2 gap-2">
              <input
                type="number"
                value={evPriceDollars}
                onChange={(e) => setEvPriceDollars(e.target.value)}
                placeholder="票價 ($)"
                className="rounded-xl border border-zinc-800 bg-zinc-950 px-3 py-2 text-sm text-white outline-none focus:border-emerald-500/60"
              />
              <input
                type="number"
                value={evStock}
                onChange={(e) => setEvStock(e.target.value)}
                placeholder="庫存"
                className="rounded-xl border border-zinc-800 bg-zinc-950 px-3 py-2 text-sm text-white outline-none focus:border-emerald-500/60"
              />
            </div>
          </div>

          <button
            type="submit"
            className="w-full rounded-xl bg-emerald-400 py-2.5 text-sm font-bold text-zinc-950 transition hover:bg-emerald-300"
          >
            發布演出
          </button>
        </form>

        <div className="space-y-4 rounded-2xl border border-zinc-800 bg-zinc-900/50 p-5 sm:p-6">
          <div className="flex items-center gap-2">
            <Tag className="h-5 w-5 text-violet-400" />
            <h2 className="text-base font-semibold text-white">優惠碼管理</h2>
          </div>

          <form onSubmit={handleCreatePromo} className="grid gap-3 sm:grid-cols-2">
            <input
              required
              value={promoCode}
              onChange={(e) => setPromoCode(e.target.value.toUpperCase())}
              placeholder="優惠碼 (如 VIP20)"
              className="rounded-xl border border-zinc-800 bg-zinc-950 px-3 py-2 font-mono text-sm uppercase text-white outline-none focus:border-violet-500/60"
            />
            <select
              value={promoType}
              onChange={(e) => setPromoType(e.target.value as 'PERCENT' | 'FIXED_CENTS')}
              className="rounded-xl border border-zinc-800 bg-zinc-950 px-3 py-2 text-sm text-white outline-none"
            >
              <option value="PERCENT">百分比折扣 (%)</option>
              <option value="FIXED_CENTS">固定減免 ($)</option>
            </select>
            <input
              type="number"
              required
              value={promoVal}
              onChange={(e) => setPromoVal(e.target.value)}
              placeholder={promoType === 'PERCENT' ? '折扣百分比 (1-90)' : '減免金額 ($)'}
              className="rounded-xl border border-zinc-800 bg-zinc-950 px-3 py-2 text-sm text-white outline-none focus:border-violet-500/60"
            />
            <input
              type="number"
              required
              value={promoMaxUses}
              onChange={(e) => setPromoMaxUses(e.target.value)}
              placeholder="總發放名額"
              className="rounded-xl border border-zinc-800 bg-zinc-950 px-3 py-2 text-sm text-white outline-none focus:border-violet-500/60"
            />
            <button
              type="submit"
              className="rounded-xl bg-violet-500 py-2.5 text-sm font-bold text-white transition hover:bg-violet-400 sm:col-span-2"
            >
              建立限量優惠碼
            </button>
          </form>

          <div className="space-y-2 border-t border-zinc-800 pt-3">
            {promos.map((p) => (
              <div
                key={p.id}
                className="flex items-center justify-between rounded-xl border border-zinc-800/80 bg-zinc-950 px-3.5 py-2 text-xs"
              >
                <div>
                  <span className="font-mono font-bold text-emerald-300">{p.code}</span>
                  <span className="ml-2 text-zinc-400">
                    {p.discountType === 'PERCENT'
                      ? `${p.discountValue}% OFF`
                      : `減 ${formatMoney(p.discountValue)}`}
                  </span>
                </div>
                <span className="font-mono text-zinc-400">
                  已用 {p.usedCount} / {p.maxUses}
                </span>
              </div>
            ))}
          </div>
        </div>
      </div>
    </div>
  )
}

import { Calendar, Flame, MapPin, Music2, Search, Ticket as TicketIcon, Users } from 'lucide-react'
import { formatDateTime, formatMoney } from '../api/client'
import type { EventWithTiers } from '../types'

interface EventGridProps {
  events: EventWithTiers[]
  cities: string[]
  keyword: string
  selectedCity: string
  loading: boolean
  onKeywordChange: (val: string) => void
  onCityChange: (city: string) => void
  onSelectEvent: (item: EventWithTiers) => void
}

export function EventGrid({
  events,
  cities,
  keyword,
  selectedCity,
  loading,
  onKeywordChange,
  onCityChange,
  onSelectEvent,
}: EventGridProps) {
  return (
    <div className="space-y-8">
      {/* Hero + Search */}
      <section className="relative overflow-hidden rounded-3xl border border-zinc-800/90 bg-gradient-to-br from-zinc-900 via-zinc-950 to-zinc-950 p-6 sm:p-10">
        <div className="pointer-events-none absolute -right-24 -top-24 h-72 w-72 rounded-full bg-emerald-500/10 blur-3xl" />
        <div className="pointer-events-none absolute -bottom-24 left-1/3 h-64 w-64 rounded-full bg-violet-500/10 blur-3xl" />

        <div className="relative max-w-2xl">
          <div className="inline-flex items-center gap-2 rounded-full border border-emerald-500/30 bg-emerald-500/10 px-3 py-1 text-xs font-medium text-emerald-300">
            <Flame className="h-3.5 w-3.5" />
            <span>原子扣庫存 · 限購校驗 · 候補自動配票 · QR 閘機核銷</span>
          </div>
          <h1 className="mt-4 text-3xl font-bold tracking-tight text-white sm:text-4xl">
            探索現場演出，
            <span className="bg-gradient-to-r from-emerald-300 to-teal-400 bg-clip-text text-transparent">
              毫秒級鎖票
            </span>
          </h1>
          <p className="mt-2.5 text-sm leading-relaxed text-zinc-400 sm:text-base">
            接入真實 SeatGeek 演出數據，支援限量優惠碼、售罄自動候補隊列與獨立電子票核銷。
          </p>
        </div>

        {/* Search & City Filters */}
        <div className="relative mt-7 flex flex-col gap-3 sm:flex-row sm:items-center">
          <div className="relative flex-1">
            <Search className="pointer-events-none absolute left-4 top-1/2 h-4 w-4 -translate-y-1/2 text-zinc-500" />
            <input
              value={keyword}
              onChange={(e) => onKeywordChange(e.target.value)}
              placeholder="搜尋演出名稱、藝人或場館..."
              className="w-full rounded-2xl border border-zinc-800 bg-zinc-900/90 py-3 pl-11 pr-4 text-sm text-white placeholder-zinc-500 outline-none transition focus:border-emerald-500/60 focus:bg-zinc-900"
            />
          </div>

          <div className="flex flex-wrap items-center gap-2">
            <button
              onClick={() => onCityChange('')}
              className={`rounded-full px-3.5 py-2 text-xs font-medium transition ${
                selectedCity === ''
                  ? 'bg-white text-zinc-950'
                  : 'border border-zinc-800 bg-zinc-900 text-zinc-400 hover:border-zinc-700 hover:text-white'
              }`}
            >
              全部城市
            </button>
            {cities.map((c) => (
              <button
                key={c}
                onClick={() => onCityChange(c)}
                className={`rounded-full px-3.5 py-2 text-xs font-medium transition ${
                  selectedCity === c
                    ? 'bg-emerald-400 text-zinc-950'
                    : 'border border-zinc-800 bg-zinc-900 text-zinc-400 hover:border-zinc-700 hover:text-white'
                }`}
              >
                {c}
              </button>
            ))}
          </div>
        </div>
      </section>

      {/* Event Cards */}
      {loading ? (
        <div className="grid gap-6 sm:grid-cols-2 lg:grid-cols-3">
          {[1, 2, 3].map((i) => (
            <div
              key={i}
              className="h-80 animate-pulse rounded-2xl border border-zinc-800/80 bg-zinc-900/50"
            />
          ))}
        </div>
      ) : events.length === 0 ? (
        <div className="rounded-2xl border border-dashed border-zinc-800 bg-zinc-900/30 py-16 text-center">
          <Music2 className="mx-auto h-10 w-10 text-zinc-600" />
          <p className="mt-3 text-sm font-medium text-zinc-300">沒有找到符合條件的演出</p>
          <p className="mt-1 text-xs text-zinc-500">試著清除關鍵字或切換其他城市看看</p>
        </div>
      ) : (
        <div className="grid gap-6 sm:grid-cols-2 lg:grid-cols-3">
          {events.map((item) => {
            const { event, tiers } = item
            const totalStock = tiers.reduce((acc, t) => acc + t.stock, 0)
            const minPrice = tiers.length
              ? Math.min(...tiers.map((t) => t.priceCents))
              : 0
            const accent = event.accentColor || '#10b981'
            const isSoldOut = totalStock === 0

            return (
              <article
                key={event.id}
                onClick={() => onSelectEvent(item)}
                className="group flex cursor-pointer flex-col overflow-hidden rounded-2xl border border-zinc-800/90 bg-zinc-900/60 transition duration-200 hover:-translate-y-1 hover:border-zinc-700 hover:bg-zinc-900 hover:shadow-2xl hover:shadow-black/50"
              >
                {/* Dynamic Visual Header */}
                <div
                  className="relative flex h-40 flex-col justify-between p-5"
                  style={{
                    background: `radial-gradient(circle at 85% 15%, ${accent}55 0%, transparent 55%), linear-gradient(135deg, ${accent}26 0%, #18181b 75%)`,
                  }}
                >
                  <div className="flex items-start justify-between gap-2">
                    <span className="rounded-full border border-white/10 bg-black/40 px-2.5 py-1 text-[11px] font-medium text-zinc-200 backdrop-blur-md">
                      {event.eventType || 'LIVE'}
                    </span>
                    {isSoldOut ? (
                      <span className="rounded-full bg-amber-500/20 px-2.5 py-1 text-[11px] font-semibold text-amber-300 ring-1 ring-amber-500/40">
                        已售罄 · 可候補
                      </span>
                    ) : totalStock <= 10 ? (
                      <span className="rounded-full bg-rose-500/20 px-2.5 py-1 text-[11px] font-semibold text-rose-300 ring-1 ring-rose-500/40">
                        僅剩 {totalStock} 張
                      </span>
                    ) : (
                      <span className="rounded-full bg-emerald-500/20 px-2.5 py-1 text-[11px] font-semibold text-emerald-300 ring-1 ring-emerald-500/30">
                        熱售中 · 餘 {totalStock}
                      </span>
                    )}
                  </div>

                  <div>
                    {event.performer && (
                      <p className="text-xs font-medium uppercase tracking-wider text-zinc-300/80">
                        {event.performer}
                      </p>
                    )}
                    <h3 className="mt-0.5 line-clamp-2 text-lg font-bold leading-snug text-white group-hover:text-emerald-300 transition">
                      {event.title}
                    </h3>
                  </div>
                </div>

                {/* Card Body */}
                <div className="flex flex-1 flex-col justify-between p-5">
                  <div className="space-y-2 text-xs text-zinc-400">
                    <div className="flex items-center gap-2">
                      <Calendar className="h-3.5 w-3.5 shrink-0 text-zinc-500" />
                      <span>{formatDateTime(event.eventTime)}</span>
                    </div>
                    <div className="flex items-center gap-2">
                      <MapPin className="h-3.5 w-3.5 shrink-0 text-zinc-500" />
                      <span className="truncate">
                        {event.venueName || '待定場館'}
                        {event.city ? ` · ${event.city}` : ''}
                      </span>
                    </div>
                    <div className="flex items-center gap-2">
                      <Users className="h-3.5 w-3.5 shrink-0 text-zinc-500" />
                      <span>{tiers.length} 個票檔可選</span>
                    </div>
                  </div>

                  <div className="mt-5 flex items-center justify-between border-t border-zinc-800/80 pt-4">
                    <div>
                      <span className="text-[11px] text-zinc-500">票價起</span>
                      <div className="text-lg font-bold text-white">
                        {formatMoney(minPrice)}
                      </div>
                    </div>
                    <span
                      className={`inline-flex items-center gap-1.5 rounded-xl px-3.5 py-2 text-xs font-semibold transition ${
                        isSoldOut
                          ? 'border border-amber-500/40 bg-amber-500/10 text-amber-300 group-hover:bg-amber-500/20'
                          : 'bg-zinc-100 text-zinc-950 group-hover:bg-emerald-400'
                      }`}
                    >
                      <TicketIcon className="h-3.5 w-3.5" />
                      <span>{isSoldOut ? '加入候補' : '立即選票'}</span>
                    </span>
                  </div>
                </div>
              </article>
            )
          })}
        </div>
      )}
    </div>
  )
}

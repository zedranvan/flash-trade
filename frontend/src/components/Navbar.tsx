import {
  Compass,
  LogIn,
  LogOut,
  QrCode,
  ShieldCheck,
  Sparkles,
  Ticket as TicketIcon,
} from 'lucide-react'
import type { ActiveTab, AuthUser } from '../types'

interface NavbarProps {
  activeTab: ActiveTab
  onTabChange: (tab: ActiveTab) => void
  user: AuthUser | null
  onOpenAuth: () => void
  onLogout: () => void
  pendingOrdersCount: number
}

export function Navbar({
  activeTab,
  onTabChange,
  user,
  onOpenAuth,
  onLogout,
  pendingOrdersCount,
}: NavbarProps) {
  const tabs: Array<{
    id: ActiveTab
    label: string
    icon: typeof Compass
    badge?: number
    adminOnly?: boolean
  }> = [
    { id: 'discover', label: '演出大廳', icon: Compass },
    { id: 'wallet', label: '我的票夾', icon: TicketIcon, badge: pendingOrdersCount },
    { id: 'checkin', label: '閘機核銷', icon: QrCode },
    { id: 'admin', label: '管理後台', icon: ShieldCheck, adminOnly: true },
  ]

  return (
    <header className="sticky top-0 z-40 border-b border-zinc-800/80 bg-zinc-950/80 backdrop-blur-xl">
      <div className="mx-auto flex h-16 max-w-7xl items-center justify-between px-4 sm:px-6 lg:px-8">
        <button
          onClick={() => onTabChange('discover')}
          className="flex items-center gap-2.5 text-left transition hover:opacity-90"
        >
          <div className="flex h-9 w-9 items-center justify-center rounded-xl bg-gradient-to-br from-emerald-400 to-teal-600 text-zinc-950 shadow-lg shadow-emerald-500/20">
            <Sparkles className="h-5 w-5 stroke-[2.2]" />
          </div>
          <div>
            <div className="flex items-center gap-1.5">
              <span className="text-base font-bold tracking-tight text-white">FlashTrade</span>
              <span className="rounded-full border border-emerald-500/30 bg-emerald-500/10 px-1.5 py-0.5 text-[10px] font-semibold uppercase tracking-wider text-emerald-400">
                Live
              </span>
            </div>
            <p className="hidden text-[11px] text-zinc-500 sm:block">高併發演藝票務系統</p>
          </div>
        </button>

        <nav className="hidden items-center gap-1 rounded-full border border-zinc-800/90 bg-zinc-900/70 p-1 md:flex">
          {tabs
            .filter((t) => !t.adminOnly || user?.role === 'ADMIN')
            .map((tab) => {
              const Icon = tab.icon
              const active = activeTab === tab.id
              return (
                <button
                  key={tab.id}
                  onClick={() => onTabChange(tab.id)}
                  className={`relative flex items-center gap-2 rounded-full px-4 py-1.5 text-sm font-medium transition ${
                    active
                      ? 'bg-zinc-100 text-zinc-950 shadow-sm'
                      : 'text-zinc-400 hover:text-zinc-100'
                  }`}
                >
                  <Icon className="h-4 w-4" />
                  <span>{tab.label}</span>
                  {tab.badge ? (
                    <span className="ml-0.5 flex h-4 min-w-4 items-center justify-center rounded-full bg-amber-500 px-1 text-[10px] font-bold text-zinc-950">
                      {tab.badge}
                    </span>
                  ) : null}
                </button>
              )
            })}
        </nav>

        <div className="flex items-center gap-2.5">
          {user ? (
            <div className="flex items-center gap-2">
              <div className="hidden items-center gap-2 rounded-full border border-zinc-800 bg-zinc-900/80 py-1 pl-2 pr-3 sm:flex">
                <div className="flex h-6 w-6 items-center justify-center rounded-full bg-emerald-500/20 text-xs font-bold text-emerald-300">
                  {(user.displayName || user.username).slice(0, 1).toUpperCase()}
                </div>
                <span className="text-xs font-medium text-zinc-200">
                  {user.displayName || user.username}
                </span>
                {user.role === 'ADMIN' && (
                  <span className="rounded bg-violet-500/20 px-1.5 py-0.5 text-[10px] font-semibold text-violet-300">
                    ADMIN
                  </span>
                )}
              </div>
              <button
                onClick={onLogout}
                title="登出"
                className="flex items-center gap-1.5 rounded-full border border-zinc-800 bg-zinc-900 px-3 py-1.5 text-xs font-medium text-zinc-300 transition hover:border-zinc-700 hover:bg-zinc-800 hover:text-white"
              >
                <LogOut className="h-3.5 w-3.5" />
                <span>登出</span>
              </button>
            </div>
          ) : (
            <button
              onClick={onOpenAuth}
              className="flex items-center gap-1.5 rounded-full bg-emerald-400 px-4 py-1.5 text-sm font-semibold text-zinc-950 shadow-lg shadow-emerald-500/20 transition hover:bg-emerald-300"
            >
              <LogIn className="h-4 w-4" />
              <span>登入 / 註冊</span>
            </button>
          )}
        </div>
      </div>

      {/* Mobile bottom-style tab strip */}
      <div className="flex items-center gap-1 overflow-x-auto border-t border-zinc-800/70 px-3 py-2 md:hidden">
        {tabs
          .filter((t) => !t.adminOnly || user?.role === 'ADMIN')
          .map((tab) => {
            const Icon = tab.icon
            const active = activeTab === tab.id
            return (
              <button
                key={tab.id}
                onClick={() => onTabChange(tab.id)}
                className={`flex shrink-0 items-center gap-1.5 rounded-full px-3 py-1.5 text-xs font-medium transition ${
                  active
                    ? 'bg-zinc-100 text-zinc-950'
                    : 'bg-zinc-900 text-zinc-400 hover:text-zinc-200'
                }`}
              >
                <Icon className="h-3.5 w-3.5" />
                <span>{tab.label}</span>
                {tab.badge ? (
                  <span className="rounded-full bg-amber-500 px-1.5 text-[10px] font-bold text-zinc-950">
                    {tab.badge}
                  </span>
                ) : null}
              </button>
            )
          })}
      </div>
    </header>
  )
}

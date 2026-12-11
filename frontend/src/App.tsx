import { useCallback, useEffect, useState } from 'react'
import {
  adminApi,
  authApi,
  eventApi,
  getToken,
  orderApi,
  promoApi,
  setToken,
  ticketApi,
  waitlistApi,
} from './api/client'
import { AdminDashboard } from './components/AdminDashboard'
import { AuthModal } from './components/AuthModal'
import { CheckInView } from './components/CheckInView'
import { CheckoutDrawer } from './components/CheckoutDrawer'
import { EventGrid } from './components/EventGrid'
import { MyWallet } from './components/MyWallet'
import { Navbar } from './components/Navbar'
import type {
  ActiveTab,
  AuthResponse,
  AuthUser,
  DashboardStats,
  EventWithTiers,
  Order,
  PromoCode,
  Ticket,
  WaitingQueueEntry,
} from './types'

export default function App() {
  const [activeTab, setActiveTab] = useState<ActiveTab>('discover')
  const [user, setUser] = useState<AuthUser | null>(null)
  const [authModalOpen, setAuthModalOpen] = useState(false)

  const [events, setEvents] = useState<EventWithTiers[]>([])
  const [cities, setCities] = useState<string[]>([])
  const [promos, setPromos] = useState<PromoCode[]>([])
  const [keyword, setKeyword] = useState('')
  const [selectedCity, setSelectedCity] = useState('')
  const [loadingEvents, setLoadingEvents] = useState(true)

  const [selectedEvent, setSelectedEvent] = useState<EventWithTiers | null>(null)

  const [orders, setOrders] = useState<Order[]>([])
  const [tickets, setTickets] = useState<Ticket[]>([])
  const [waitlist, setWaitlist] = useState<WaitingQueueEntry[]>([])
  const [loadingWallet, setLoadingWallet] = useState(false)

  const [adminStats, setAdminStats] = useState<DashboardStats | null>(null)
  const [checkInCode, setCheckInCode] = useState('')

  const loadEvents = useCallback(async () => {
    setLoadingEvents(true)
    try {
      const [evList, cityList, promoList] = await Promise.all([
        eventApi.list(keyword, selectedCity),
        eventApi.cities(),
        promoApi.list().catch(() => [] as PromoCode[]),
      ])
      setEvents(evList)
      setCities(cityList)
      setPromos(promoList)
    } catch {
      // keep existing state on transient error
    } finally {
      setLoadingEvents(false)
    }
  }, [keyword, selectedCity])

  const loadWallet = useCallback(async () => {
    if (!getToken()) return
    setLoadingWallet(true)
    try {
      const [ord, tkt, wl] = await Promise.all([
        orderApi.listMine(),
        ticketApi.listMine(),
        waitlistApi.listMine(),
      ])
      setOrders(ord)
      setTickets(tkt)
      setWaitlist(wl)
    } catch {
      // ignore if token expired
    } finally {
      setLoadingWallet(false)
    }
  }, [])

  const loadAdmin = useCallback(async () => {
    if (user?.role !== 'ADMIN') return
    try {
      const st = await adminApi.stats()
      setAdminStats(st)
    } catch {
      // ignore
    }
  }, [user])

  // Restore session on mount
  useEffect(() => {
    if (getToken()) {
      authApi
        .me()
        .then((u) => setUser(u))
        .catch(() => {
          setToken(null)
          setUser(null)
        })
    }
  }, [])

  // Debounced event loading
  useEffect(() => {
    const timer = setTimeout(() => {
      loadEvents()
    }, 180)
    return () => clearTimeout(timer)
  }, [loadEvents])

  // Load user wallet & admin stats when user changes
  useEffect(() => {
    if (user) {
      loadWallet()
      if (user.role === 'ADMIN') {
        loadAdmin()
      }
    } else {
      setOrders([])
      setTickets([])
      setWaitlist([])
      setAdminStats(null)
    }
  }, [user, loadWallet, loadAdmin])

  const handleAuthSuccess = (auth: AuthResponse) => {
    setToken(auth.token)
    setUser({
      userId: auth.userId,
      username: auth.username,
      displayName: auth.displayName,
      role: auth.role,
    })
  }

  const handleLogout = () => {
    setToken(null)
    setUser(null)
    if (activeTab === 'admin') {
      setActiveTab('discover')
    }
  }

  const handleOrderCreated = () => {
    setSelectedEvent(null)
    loadEvents()
    loadWallet()
    loadAdmin()
    setActiveTab('wallet')
  }

  const handleQuickCheckIn = (code: string) => {
    setCheckInCode(code)
    setActiveTab('checkin')
  }

  const pendingOrdersCount = orders.filter((o) => o.status === 'CREATED').length

  return (
    <div className="min-h-screen bg-zinc-950 text-zinc-100">
      <Navbar
        activeTab={activeTab}
        onTabChange={(tab) => {
          if ((tab === 'wallet' || tab === 'checkin') && !user) {
            setAuthModalOpen(true)
            return
          }
          setActiveTab(tab)
        }}
        user={user}
        onOpenAuth={() => setAuthModalOpen(true)}
        onLogout={handleLogout}
        pendingOrdersCount={pendingOrdersCount}
      />

      <main className="mx-auto max-w-7xl px-4 py-8 sm:px-6 lg:px-8">
        {activeTab === 'discover' && (
          <EventGrid
            events={events}
            cities={cities}
            keyword={keyword}
            selectedCity={selectedCity}
            loading={loadingEvents}
            onKeywordChange={setKeyword}
            onCityChange={setSelectedCity}
            onSelectEvent={(item) => setSelectedEvent(item)}
          />
        )}

        {activeTab === 'wallet' && (
          <MyWallet
            events={events}
            orders={orders}
            tickets={tickets}
            waitlist={waitlist}
            loading={loadingWallet}
            onRefresh={() => {
              loadWallet()
              loadEvents()
              loadAdmin()
            }}
            onQuickCheckIn={handleQuickCheckIn}
          />
        )}

        {activeTab === 'checkin' && (
          <CheckInView
            initialCode={checkInCode}
            myTickets={tickets}
            onVerified={() => {
              loadWallet()
              loadAdmin()
            }}
          />
        )}

        {activeTab === 'admin' && user?.role === 'ADMIN' && (
          <AdminDashboard
            stats={adminStats}
            events={events}
            promos={promos}
            onRefresh={() => {
              loadEvents()
              loadAdmin()
            }}
          />
        )}
      </main>

      <footer className="mt-16 border-t border-zinc-900 py-8 text-center text-xs text-zinc-600">
        FlashTrade · Spring Boot 3 + PostgreSQL + Redis + React / Tailwind CSS
      </footer>

      <AuthModal
        open={authModalOpen}
        onClose={() => setAuthModalOpen(false)}
        onSuccess={handleAuthSuccess}
      />

      <CheckoutDrawer
        eventItem={selectedEvent}
        promos={promos}
        user={user}
        onClose={() => setSelectedEvent(null)}
        onRequireAuth={() => setAuthModalOpen(true)}
        onOrderCreated={handleOrderCreated}
        onWaitlistJoined={() => {
          loadWallet()
        }}
      />
    </div>
  )
}

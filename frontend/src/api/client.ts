import type {
  ApiResponse,
  AuthResponse,
  AuthUser,
  DashboardStats,
  EventWithTiers,
  Order,
  PromoCode,
  Ticket,
  TicketTier,
  WaitingQueueEntry,
} from '../types'

const TOKEN_KEY = 'flashtrade_token'

export function getToken(): string | null {
  return localStorage.getItem(TOKEN_KEY)
}

export function setToken(token: string | null) {
  if (token) {
    localStorage.setItem(TOKEN_KEY, token)
  } else {
    localStorage.removeItem(TOKEN_KEY)
  }
}

async function request<T>(path: string, options: RequestInit = {}): Promise<T> {
  const token = getToken()
  const headers: Record<string, string> = {
    'Content-Type': 'application/json',
    ...(options.headers as Record<string, string> | undefined),
  }
  if (token) {
    headers['Authorization'] = `Bearer ${token}`
  }

  const res = await fetch(path, { ...options, headers })
  const text = await res.text()
  let parsed: ApiResponse<T>
  try {
    parsed = JSON.parse(text)
  } catch {
    throw new Error(`伺服器返回異常 (${res.status})`)
  }

  if (!res.ok || parsed.code !== 200) {
    throw new Error(parsed.message || `請求失敗 (${res.status})`)
  }
  return parsed.data
}

export const authApi = {
  login: (username: string, password: string) =>
    request<AuthResponse>('/api/auth/login', {
      method: 'POST',
      body: JSON.stringify({ username, password }),
    }),
  register: (username: string, password: string, displayName: string) =>
    request<AuthResponse>('/api/auth/register', {
      method: 'POST',
      body: JSON.stringify({ username, password, displayName }),
    }),
  me: () => request<AuthUser>('/api/auth/me'),
}

export const eventApi = {
  list: (keyword?: string, city?: string) => {
    const params = new URLSearchParams()
    if (keyword?.trim()) params.set('keyword', keyword.trim())
    if (city?.trim()) params.set('city', city.trim())
    const qs = params.toString()
    return request<EventWithTiers[]>(`/api/events${qs ? `?${qs}` : ''}`)
  },
  cities: () => request<string[]>('/api/events/cities'),
  detail: (id: number) => request<EventWithTiers>(`/api/events/${id}`),
}

export const orderApi = {
  listMine: () => request<Order[]>('/api/orders'),
  place: (tierId: number, quantity: number, promoCode?: string) =>
    request<Order>('/api/orders', {
      method: 'POST',
      body: JSON.stringify({
        tierId,
        quantity,
        idempotencyKey: `web-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`,
        promoCode: promoCode?.trim() || null,
      }),
    }),
  pay: (orderId: number) =>
    request<Order>(`/api/orders/${orderId}/pay`, {
      method: 'POST',
      body: JSON.stringify({
        paymentNo: `PAY-${Date.now()}-${Math.random().toString(36).slice(2, 7).toUpperCase()}`,
      }),
    }),
  cancel: (orderId: number) =>
    request<Order>(`/api/orders/${orderId}/cancel`, {
      method: 'POST',
    }),
}

export const ticketApi = {
  listMine: () => request<Ticket[]>('/api/tickets'),
  verify: (ticketCode: string, gateId: string) =>
    request<Ticket>('/api/checkin/verify', {
      method: 'POST',
      body: JSON.stringify({ ticketCode: ticketCode.trim(), gateId }),
    }),
}

export const promoApi = {
  list: () => request<PromoCode[]>('/api/promos'),
  create: (payload: {
    code: string
    discountType: string
    discountValue: number
    maxUses: number
    expireAt: string
  }) =>
    request<PromoCode>('/api/admin/promos', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
}

export const waitlistApi = {
  listMine: () => request<WaitingQueueEntry[]>('/api/waitlist'),
  join: (tierId: number, quantity: number) =>
    request<WaitingQueueEntry>('/api/waitlist', {
      method: 'POST',
      body: JSON.stringify({ tierId, quantity }),
    }),
  cancel: (id: number) =>
    request<string>(`/api/waitlist/${id}/cancel`, {
      method: 'POST',
    }),
}

export const adminApi = {
  stats: () => request<DashboardStats>('/api/admin/stats'),
  createEvent: (payload: {
    externalId: string
    title: string
    eventType: string
    performer: string
    venueName: string
    city: string
    eventTime: string
    sourceUrl: string
    accentColor: string
    tiers: Array<{
      tierCode: string
      tierName: string
      priceCents: number
      stock: number
      limitPerUser: number
    }>
  }) =>
    request<EventWithTiers>('/api/admin/events', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
  updateTier: (
    tierId: number,
    payload: { stock?: number; limitPerUser?: number; priceCents?: number }
  ) =>
    request<TicketTier>(`/api/admin/tiers/${tierId}`, {
      method: 'PATCH',
      body: JSON.stringify(payload),
    }),
}

export function formatMoney(cents: number | null | undefined): string {
  if (cents == null) return '$0.00'
  return `$${(cents / 100).toFixed(2)}`
}

export function formatDateTime(iso: string | null | undefined): string {
  if (!iso) return '待定'
  const d = new Date(iso)
  if (Number.isNaN(d.getTime())) return iso
  return d.toLocaleString('zh-TW', {
    year: 'numeric',
    month: 'short',
    day: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  })
}

import type {
  AdminAuditLog,
  ApiResponse,
  AuthResponse,
  AuthUser,
  DashboardStats,
  EventWithTiers,
  FxRate,
  FxSyncResult,
  ImportBatch,
  ImportRowError,
  LedgerSnapshot,
  Order,
  OutboxEvent,
  PageResult,
  PaymentWebhookLog,
  PromoCode,
  RateLimitSnapshot,
  RetryImportRowRequest,
  SlowSqlSnapshot,
  Ticket,
  TicketTier,
  WaitingQueueEntry,
  WebhookResult,
  Organization,
  Venue,
  Category,
  OrganizerEvent,
  OrganizerEventSummary,
  OrganizerAttendeeRow,
  PricingLineInput,
  PricingQuote,
  OrderCheckoutDetail,
  PaymentChannelInfo,
  PaymentSessionResult,
} from '../types'

const TOKEN_KEY = 'flashtrade_token'
const LOCALE_KEY = 'flashtrade_locale'
const CURRENCY_KEY = 'flashtrade_currency'

export function getActiveLocale(): 'en' | 'zh' {
  const saved = localStorage.getItem(LOCALE_KEY)
  if (saved === 'zh' || saved === 'en') {
    return saved
  }
  const cur = (localStorage.getItem(CURRENCY_KEY) || 'USD').toUpperCase()
  return cur === 'CNY' || cur === 'HKD' ? 'zh' : 'en'
}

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
    'Accept-Language': getActiveLocale(),
    ...(options.body instanceof FormData ? {} : { 'Content-Type': 'application/json' }),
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
    throw new Error(`服务器返回异常 (${res.status})`)
  }

  if (!res.ok || parsed.code !== 200) {
    throw new Error(parsed.message || `请求失败 (${res.status})`)
  }
  return parsed.data
}

export const authApi = {
  login: (username: string, password: string) =>
    request<AuthResponse>('/api/auth/login', {
      method: 'POST',
      body: JSON.stringify({ username, password }),
    }),
  register: (username: string, password: string, displayName: string, email?: string) =>
    request<AuthResponse>('/api/auth/register', {
      method: 'POST',
      body: JSON.stringify({ username, password, displayName, email: email || undefined }),
    }),
  me: () => request<AuthUser>('/api/auth/me'),
  getProfile: () => request<import('../types').UserProfile>('/api/auth/profile'),
  updateProfile: (payload: {
    displayName: string
    email?: string
    avatarUrl?: string
    bio?: string
  }) =>
    request<import('../types').UserProfile>('/api/auth/profile', {
      method: 'PATCH',
      body: JSON.stringify(payload),
    }),
  changePassword: (payload: { currentPassword?: string; newPassword: string }) =>
    request<string>('/api/auth/change-password', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
  oauthProviders: () => request<import('../types').OAuthProviderInfo[]>('/api/auth/oauth/providers'),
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
  suggest: (q = '') =>
    request<import('../types').SearchSuggestionResponse>(
      `/api/events/suggest${q.trim() ? `?q=${encodeURIComponent(q.trim())}` : ''}`
    ),
  detail: (id: number) => request<EventWithTiers>(`/api/events/${id}`),
  related: (id: number, limit = 4) =>
    request<EventWithTiers[]>(`/api/events/${id}/related?limit=${limit}`),
  seats: (id: number) => request<import('../types').EventSeat[]>(`/api/events/${id}/seats`),
  checkoutSeats: (
    eventId: number,
    payload: {
      seatIds: number[]
      promoCode?: string
      currency?: string
      idempotencyKey: string
      buyerName?: string
      buyerEmail?: string
    }
  ) =>
    request<OrderCheckoutDetail>(`/api/events/${eventId}/seats/checkout`, {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
}

export const orderApi = {
  listMine: () => request<Order[]>('/api/orders'),
  place: (tierId: number, quantity: number, promoCode?: string, currency?: string) =>
    request<Order>('/api/orders', {
      method: 'POST',
      body: JSON.stringify({
        tierId,
        quantity,
        idempotencyKey: `web-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`,
        promoCode: promoCode?.trim() || null,
        currency: currency?.trim().toUpperCase() || 'USD',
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
  refund: (orderId: number, reason?: string) =>
    request<Order>(`/api/orders/${orderId}/refund`, {
      method: 'POST',
      body: JSON.stringify({ reason: reason?.trim() || 'USER_REQUESTED' }),
    }),
}

export const ticketApi = {
  listMine: () => request<Ticket[]>('/api/tickets'),
  listByOrder: (orderId: number) => request<Ticket[]>(`/api/orders/${orderId}/tickets`),
  verify: (ticketCode: string, gateId: string) =>
    request<Ticket>('/api/checkin/verify', {
      method: 'POST',
      body: JSON.stringify({ ticketCode: ticketCode.trim(), gateId }),
    }),
  transfer: (ticketId: number, payload: { recipient: string; note?: string }) =>
    request<import('../types').TicketTransferResult>(`/api/tickets/${ticketId}/transfer`, {
      method: 'POST',
      body: JSON.stringify(payload),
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
    imageUrl?: string
    description?: string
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
  orders: (params: { status?: string; keyword?: string; page?: number; size?: number }) => {
    const qs = new URLSearchParams()
    if (params.status) qs.set('status', params.status)
    if (params.keyword?.trim()) qs.set('keyword', params.keyword.trim())
    qs.set('page', String(params.page ?? 1))
    qs.set('size', String(params.size ?? 15))
    return request<PageResult<Order>>(`/api/admin/orders?${qs.toString()}`)
  },
  exportOrdersCsv: async (status?: string) => {
    const token = getToken()
    const qs = status ? `?status=${encodeURIComponent(status)}` : ''
    const res = await fetch(`/api/admin/orders/export${qs}`, {
      headers: token ? { Authorization: `Bearer ${token}` } : {},
    })
    if (!res.ok) {
      throw new Error(`导出失败 (${res.status})`)
    }
    return res.blob()
  },
  auditLogs: (page = 1, size = 20) =>
    request<PageResult<AdminAuditLog>>(`/api/admin/audit-logs?page=${page}&size=${size}`),
  slowSqls: () => request<SlowSqlSnapshot>('/api/admin/ops/slow-sqls'),
  rateLimits: () => request<RateLimitSnapshot>('/api/admin/ops/rate-limits'),
  uploadEventsCsv: (file: File) => {
    const form = new FormData()
    form.append('file', file)
    return request<ImportBatch>('/api/admin/imports/events', {
      method: 'POST',
      body: form,
    })
  },
  listImports: (page = 1, size = 15) =>
    request<PageResult<ImportBatch>>(`/api/admin/imports?page=${page}&size=${size}`),
  listImportErrors: (batchId: number, status?: string) => {
    const qs = status ? `?status=${encodeURIComponent(status)}` : ''
    return request<ImportRowError[]>(`/api/admin/imports/${batchId}/errors${qs}`)
  },
  retryImportError: (errorId: number, payload: RetryImportRowRequest) =>
    request<ImportRowError>(`/api/admin/imports/errors/${errorId}/retry`, {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
  refundOrder: (orderId: number, reason?: string) =>
    request<Order>(`/api/admin/orders/${orderId}/refund`, {
      method: 'POST',
      body: JSON.stringify({ reason: reason?.trim() || 'ADMIN_REFUND' }),
    }),
  ledger: (page = 1, size = 15) =>
    request<LedgerSnapshot>(`/api/admin/ledger?page=${page}&size=${size}`),
}

export const fxApi = {
  listRates: () => request<FxRate[]>('/api/fx/rates'),
  syncRates: () =>
    request<FxSyncResult>('/api/admin/fx/sync', {
      method: 'POST',
    }),
}

export const localeApi = {
  detect: () => request<import('../types').LocaleDetectResponse>('/api/locale/detect'),
}

export const outboxApi = {
  listEvents: (status?: string, page = 1, size = 15) => {
    const qs = new URLSearchParams()
    if (status) qs.set('status', status)
    qs.set('page', String(page))
    qs.set('size', String(size))
    return request<PageResult<OutboxEvent>>(`/api/admin/outbox/events?${qs.toString()}`)
  },
  retryEvent: (id: number) =>
    request<OutboxEvent>(`/api/admin/outbox/events/${id}/retry`, { method: 'POST' }),
  processNow: () =>
    request<{ processed: number }>('/api/admin/outbox/process-now', { method: 'POST' }),
  listWebhookLogs: (limit = 20) =>
    request<PaymentWebhookLog[]>(`/api/admin/webhooks/logs?limit=${limit}`),
  simulateWebhook: (payload: { orderId: number; paymentNo?: string; simulateFail?: boolean }) =>
    request<WebhookResult>('/api/admin/webhooks/simulate', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
}

export const organizerApi = {
  listCategories: () => request<Category[]>('/api/categories'),
  listMyOrganizations: () => request<Organization[]>('/api/organizations/mine'),
  createOrganization: (payload: { name: string; description?: string }) =>
    request<Organization>('/api/organizations', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
  listVenues: (orgId: number) => request<Venue[]>(`/api/organizations/${orgId}/venues`),
  createVenue: (
    orgId: number,
    payload: { name: string; city: string; address?: string; capacity?: number | null; timezone?: string }
  ) =>
    request<Venue>(`/api/organizations/${orgId}/venues`, {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
  listEvents: (orgId: number) => request<OrganizerEvent[]>(`/api/organizations/${orgId}/events`),
  createDraftEvent: (
    orgId: number,
    payload: {
      venueId?: number | null
      title: string
      eventType: string
      performer?: string
      venueName?: string
      city?: string
      eventTime: string
      listed?: boolean
      imageUrl?: string
      description?: string
    }
  ) =>
    request<OrganizerEvent>(`/api/organizations/${orgId}/events`, {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
  addTier: (
    orgId: number,
    eventId: number,
    payload: { tierCode: string; tierName: string; priceCents: number; stock: number; limitPerUser: number }
  ) =>
    request<string>(`/api/organizations/${orgId}/events/${eventId}/tiers`, {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
  publishEvent: (orgId: number, eventId: number) =>
    request<OrganizerEvent>(`/api/organizations/${orgId}/events/${eventId}/publish`, { method: 'POST' }),
  unpublishEvent: (orgId: number, eventId: number) =>
    request<OrganizerEvent>(`/api/organizations/${orgId}/events/${eventId}/unpublish`, { method: 'POST' }),
  cancelEvent: (orgId: number, eventId: number) =>
    request<OrganizerEvent>(`/api/organizations/${orgId}/events/${eventId}/cancel`, { method: 'POST' }),
  getEventSummary: (orgId: number, eventId: number) =>
    request<OrganizerEventSummary>(`/api/organizations/${orgId}/events/${eventId}/summary`),
  listEventOrders: (orgId: number, eventId: number) =>
    request<Order[]>(`/api/organizations/${orgId}/events/${eventId}/orders`),
  listEventAttendees: (orgId: number, eventId: number) =>
    request<OrganizerAttendeeRow[]>(`/api/organizations/${orgId}/events/${eventId}/attendees`),
}

export const checkoutApi = {
  calculate: (payload: { items: PricingLineInput[]; promoCode?: string; currency?: string }) =>
    request<PricingQuote>('/api/pricing/calculate', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
  createOrder: (payload: {
    items: PricingLineInput[]
    promoCode?: string
    currency?: string
    idempotencyKey: string
    buyerName?: string
    buyerEmail?: string
  }) =>
    request<OrderCheckoutDetail>('/api/checkout/orders', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
  getDetail: (orderId: number) => request<OrderCheckoutDetail>(`/api/checkout/orders/${orderId}`),
  updateBuyer: (orderId: number, payload: { buyerName: string; buyerEmail: string }) =>
    request<OrderCheckoutDetail>(`/api/checkout/orders/${orderId}/buyer`, {
      method: 'PATCH',
      body: JSON.stringify(payload),
    }),
}

export const paymentGatewayApi = {
  listChannels: () => request<PaymentChannelInfo[]>('/api/payments/channels'),
  createSession: (payload: { orderId: number; channel: string; returnUrl?: string }) =>
    request<PaymentSessionResult>('/api/payments/create', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
  confirmStripeSession: (orderId: number, sessionId: string) =>
    request<{ confirmed: boolean; status: string }>(
      `/api/payments/stripe/confirm?orderId=${encodeURIComponent(String(orderId))}&sessionId=${encodeURIComponent(sessionId)}`,
      { method: 'POST' }
    ),
}

const CURRENCY_SYMBOLS: Record<string, string> = {
  USD: '$',
  CNY: '¥',
  HKD: 'HK$',
  JPY: '¥',
  EUR: '€',
  SGD: 'S$',
  GBP: '£',
}

export function formatMoney(cents: number | null | undefined): string {
  if (cents == null) return '$0.00'
  return `$${(cents / 100).toFixed(2)}`
}

export function formatCurrencyMinor(
  amountMinor: number | null | undefined,
  currency?: string | null,
  minorUnitScale?: number
): string {
  const code = (currency || 'USD').toUpperCase()
  const sym = CURRENCY_SYMBOLS[code] ?? `${code} `
  const val = amountMinor ?? 0
  const scale = minorUnitScale ?? (code === 'JPY' || code === 'KRW' ? 1 : 100)
  if (scale <= 1) {
    return `${sym}${Math.round(val).toLocaleString('en-US')}`
  }
  return `${sym}${(val / scale).toFixed(2)}`
}

export function formatOrderPayAmount(order: Order): string {
  const code = (order.currency || 'USD').toUpperCase()
  const minor = order.payAmountMinor != null ? order.payAmountMinor : order.totalCents
  return formatCurrencyMinor(minor, code)
}

export function formatEventDate(iso: string | null | undefined): string {
  if (!iso) return 'Date TBA'
  const d = new Date(iso)
  if (Number.isNaN(d.getTime())) return iso
  return d.toLocaleString('en-US', {
    weekday: 'short',
    month: 'short',
    day: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
    hour12: false,
  })
}

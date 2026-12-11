export interface ApiResponse<T> {
  code: number
  message: string
  data: T
}

export interface AuthUser {
  userId: number
  username: string
  displayName: string
  role: 'USER' | 'ADMIN' | string
}

export interface AuthResponse extends AuthUser {
  token: string
}

export interface EventItem {
  id: number
  externalId: string | null
  title: string
  eventType: string | null
  performer: string | null
  venueName: string | null
  city: string | null
  eventTime: string | null
  sourceUrl: string | null
  accentColor: string | null
}

export interface TicketTier {
  id: number
  eventId: number
  tierCode: string
  tierName: string
  priceCents: number
  stock: number
  limitPerUser: number
}

export interface EventWithTiers {
  event: EventItem
  tiers: TicketTier[]
}

export interface Order {
  id: number
  userId: number
  tierId: number
  quantity: number
  totalCents: number
  promoCodeId: number | null
  discountCents: number | null
  status: 'CREATED' | 'PAID' | 'CANCELLED' | 'EXPIRED' | string
  idempotencyKey: string | null
  paymentNo: string | null
  createdAt: string
  expireAt: string
  paidAt: string | null
}

export interface Ticket {
  id: number
  orderId: number
  userId: number
  tierId: number
  ticketCode: string
  status: 'UNUSED' | 'USED' | string
  gateId: string | null
  createdAt: string
  verifiedAt: string | null
}

export interface PromoCode {
  id: number
  code: string
  discountType: 'PERCENT' | 'FIXED_CENTS' | string
  discountValue: number
  maxUses: number
  usedCount: number
  expireAt: string | null
  active: boolean
}

export interface WaitingQueueEntry {
  id: number
  tierId: number
  userId: number
  quantity: number
  status: 'WAITING' | 'ALLOCATED' | 'CANCELLED' | string
  allocatedOrderId: number | null
  createdAt: string
}

export interface DashboardStats {
  totalEvents: number
  totalRemainingStock: number
  totalPaidOrders: number
  totalRevenueCents: number
  totalIssuedTickets: number
  totalVerifiedTickets: number
}

export type ActiveTab = 'discover' | 'wallet' | 'checkin' | 'admin'

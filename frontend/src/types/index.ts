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
  email?: string | null
  avatarUrl?: string | null
}

export interface AuthResponse extends AuthUser {
  token: string
}

export interface UserProfile {
  userId: number
  username: string
  displayName: string
  email: string | null
  avatarUrl: string | null
  bio: string | null
  role: string
  emailVerified: boolean
  hasPassword: boolean
  linkedProviders: string[]
  createdAt: string
}

export interface OAuthProviderInfo {
  provider: 'GOOGLE' | 'GITHUB' | string
  displayName: string
  enabled: boolean
  authorizeUrl: string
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
  imageUrl: string | null
  description: string | null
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

export interface EventSuggestionItem {
  id: number
  title: string
  city: string | null
  venueName: string | null
  eventType: string | null
  imageUrl: string | null
}

export interface SearchSuggestionResponse {
  hotKeywords: string[]
  matchedCities: string[]
  matchedEvents: EventSuggestionItem[]
}

export interface LocaleDetectResponse {
  countryCode: string
  locale: 'en' | 'zh' | string
  suggestedCurrency: string
  source: string
}

export interface EventSeat {
  id: number
  eventId: number
  tierId: number
  sectionName: string
  rowLabel: string
  seatNumber: number
  seatLabel: string
  status: 'AVAILABLE' | 'LOCKED' | 'SOLD' | string
  lockedOrderId: number | null
  lockedByUserId: number | null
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
  currency?: string | null
  fxRate?: number | null
  payAmountMinor?: number | null
}

export interface Ticket {
  id: number
  orderId: number
  userId: number
  tierId: number
  ticketCode: string
  status: 'UNUSED' | 'USED' | 'VOID' | 'TRANSFERRED' | string
  gateId: string | null
  createdAt: string
  verifiedAt: string | null
}

export interface TicketTransferResult {
  sourceTicketId: number
  sourceTicketCode: string
  newTicketId: number
  newTicketCode: string
  recipientUsername: string
  recipientDisplayName: string
  recipientEmail: string | null
  status: string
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

export interface PageResult<T> {
  items: T[]
  total: number
  page: number
  size: number
}

export interface AdminAuditLog {
  id: number
  operatorId: number
  operatorName: string
  action: string
  targetType: string | null
  targetId: string | null
  detail: string | null
  durationMs: number
  createdAt: string
}

export interface SlowSqlRecord {
  sql: string
  elapsedMs: number
  capturedAt: string
}

export interface SlowSqlSnapshot {
  thresholdMs: number
  totalQueries: number
  slowQueries: number
  recent: SlowSqlRecord[]
}

export interface EndpointMetrics {
  allowed: number
  blocked: number
}

export interface RateLimitSnapshot {
  redisFallbackCount: number
  endpoints: Record<string, EndpointMetrics>
}

export interface ImportBatch {
  id: number
  fileName: string
  uploaderId: number
  totalRows: number
  successRows: number
  duplicateRows: number
  errorRows: number
  status: 'PROCESSING' | 'COMPLETED' | 'COMPLETED_WITH_ERRORS' | 'FAILED' | string
  createdAt: string
}

export interface ImportRowError {
  id: number
  batchId: number
  rowNum: number
  externalId: string | null
  rawLine: string
  errorMessage: string
  status: 'PENDING' | 'RESOLVED' | string
  resolvedAt: string | null
  createdAt: string
}

export interface RetryImportRowRequest {
  externalId: string
  title: string
  eventType: string
  performer: string
  venueName: string
  city: string
  eventTime: string
  tierCode: string
  tierName: string
  priceCents: number
  stock: number
  limitPerUser: number
  imageUrl?: string | null
  description?: string | null
}

export interface FxRate {
  currency: string
  baseCurrency: string
  rateFromBase: number
  minorUnitScale: number
  source: string
  rateDate: string | null
  updatedAt: string | null
}

export interface FxSyncResult {
  updatedCount: number
  source: string
  rateDate: string | null
  fallbackUsed: boolean
  message: string
}

export interface OutboxEvent {
  id: number
  aggregateType: string
  aggregateId: string
  eventType: string
  payload: string
  status: 'PENDING' | 'PROCESSED' | 'DEAD_LETTER' | string
  retryCount: number
  maxRetries: number
  nextRetryAt: string | null
  lastError: string | null
  createdAt: string
  processedAt: string | null
}

export interface PaymentWebhookLog {
  id: number
  webhookId: string
  orderId: number
  paymentNo: string
  eventType: string
  handlingResult: string
  rawPayload: string | null
  createdAt: string
}

export interface WebhookResult {
  webhookId: string
  orderId: number
  paymentNo: string
  handlingResult: string
  outboxEventId: number | null
  message: string
}

export interface LedgerEntry {
  id: number
  orderId: number
  userId: number
  entryType: 'PAYMENT_IN' | 'REFUND_OUT' | string
  usdCents: number
  currency: string
  fxRate: number
  amountMinor: number
  referenceNo: string | null
  note: string | null
  createdAt: string
}

export interface LedgerSnapshot {
  page: PageResult<LedgerEntry>
  netUsdCents: number
}

export interface Organization {
  id: number
  name: string
  slug: string
  description: string | null
  ownerUserId: number
  createdAt: string
}

export interface Venue {
  id: number
  organizationId: number
  name: string
  city: string
  address: string | null
  capacity: number | null
  timezone: string
  createdAt: string
}

export interface Category {
  id: number
  code: string
  nameEn: string
  nameZh: string
  sortOrder: number
}

export interface OrganizerEvent {
  id: number
  organizationId: number
  venueId: number | null
  categoryId: number | null
  externalId: string
  title: string
  eventType: string
  performer: string
  venueName: string
  city: string
  eventTime: string
  status: 'DRAFT' | 'LIVE' | 'UNPUBLISHED' | 'ENDED' | 'CANCELED'
  publishedAt: string | null
  listed: boolean
  imageUrl: string | null
  description: string | null
}

export interface PricingLineInput {
  tierId: number
  quantity: number
}

export interface PricingLineQuote {
  tierId: number
  tierName: string
  quantity: number
  unitPriceCents: number
  serviceFeeCents: number
  lineTotalCents: number
}

export interface PricingQuote {
  lines: PricingLineQuote[]
  subtotalCents: number
  serviceFeeCents: number
  discountCents: number
  totalUsdCents: number
  currency: string
  fxRate: number
  payAmountMinor: number
}

export interface OrderItem {
  id: number
  orderId: number
  tierId: number
  quantity: number
  unitPriceCents: number
  serviceFeeCents: number
  lineTotalCents: number
}

export interface OrderCheckoutDetail {
  order: Order
  items: OrderItem[]
  subtotalCents: number
  serviceFeeCents: number
  buyerName: string | null
  buyerEmail: string | null
  remainingSeconds: number
}

export interface OrganizerEventSummary {
  eventId: number
  paidOrderCount: number
  ticketsIssued: number
  ticketsCheckedIn: number
  grossUsdCents: number
  refundedUsdCents: number
  netUsdCents: number
}

export interface OrganizerAttendeeRow {
  ticketId: number
  orderId: number
  tierId: number
  ticketCode: string
  status: string
  buyerName: string | null
  buyerEmail: string | null
  gateId: string | null
  verifiedAt: string | null
  createdAt: string
}

export interface PaymentChannelInfo {
  channelCode: string
  displayName: string
  enabled: boolean
  hint: string
}

export interface PaymentSessionResult {
  orderId: number
  channel: string
  mode: 'INSTANT' | 'REDIRECT'
  paymentUrl: string | null
  outTradeNo: string | null
  status: string
  message: string
}

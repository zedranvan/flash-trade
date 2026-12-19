<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Calendar, Clock, Location, Share, Ticket } from '@element-plus/icons-vue'
import {
  checkoutApi,
  eventApi,
  formatEventDate,
  formatMoney,
  formatOrderPayAmount,
  orderApi,
  promoApi,
  waitlistApi,
} from '../api/client'
import { useAuthStore } from '../stores/auth'
import { useCurrencyStore } from '../stores/currency'
import { useI18n } from '../stores/i18n'
import VenueMapCard from '../components/VenueMapCard.vue'
import SeatMapPicker from '../components/SeatMapPicker.vue'
import type { EventSeat, EventWithTiers, Order, PromoCode, TicketTier } from '../types'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const currencyStore = useCurrencyStore()
const { t, locale } = useI18n()

const detail = ref<EventWithTiers | null>(null)
const relatedEvents = ref<EventWithTiers[]>([])
const seats = ref<EventSeat[]>([])
const promos = ref<PromoCode[]>([])
const loading = ref(true)
const selectedTierId = ref<number | null>(null)
const quantity = ref(1)
const tierQuantities = ref<Record<number, number>>({})
const promoCodeInput = ref('')
const showPromoInput = ref(false)
const submitting = ref(false)
const createdOrder = ref<Order | null>(null)
const orderDialogVisible = ref(false)
const paying = ref(false)
const followingOrganizer = ref(false)

const selectedTier = computed<TicketTier | undefined>(() =>
  detail.value?.tiers.find((t) => t.id === selectedTierId.value)
)

const selectedLines = computed(() => {
  if (!detail.value) return []
  return detail.value.tiers
    .filter((tier) => tier.stock > 0 && (tierQuantities.value[tier.id] || 0) > 0)
    .map((tier) => ({
      tier,
      quantity: tierQuantities.value[tier.id] || 0,
    }))
})

const rawSubtotalCents = computed(() =>
  selectedLines.value.reduce((sum, line) => sum + line.tier.priceCents * line.quantity, 0)
)

const estimatedServiceFeeCents = computed(() =>
  selectedLines.value.reduce((sum, line) => sum + Math.round((line.tier.priceCents * line.quantity * 600) / 10000), 0)
)

const matchedPromo = computed(() => {
  const code = promoCodeInput.value.trim().toUpperCase()
  if (!code) return null
  return promos.value.find((p) => p.active && p.code.toUpperCase() === code) || null
})

const estimatedDiscountCents = computed(() => {
  const promo = matchedPromo.value
  if (!promo || rawSubtotalCents.value <= 0) return 0
  if (promo.discountType === 'PERCENT') {
    return Math.min(rawSubtotalCents.value, Math.round((rawSubtotalCents.value * promo.discountValue) / 100))
  }
  if (promo.discountType === 'FIXED_CENTS') {
    return Math.min(rawSubtotalCents.value, promo.discountValue)
  }
  return 0
})

const estimatedTotalCents = computed(() =>
  Math.max(0, rawSubtotalCents.value + estimatedServiceFeeCents.value - estimatedDiscountCents.value)
)

function adjustTierQty(tier: TicketTier, delta: number) {
  const cur = tierQuantities.value[tier.id] || 0
  const maxAllowed = Math.min(tier.limitPerUser, tier.stock)
  const next = Math.max(0, Math.min(maxAllowed, cur + delta))
  tierQuantities.value = { ...tierQuantities.value, [tier.id]: next }
  selectedTierId.value = tier.id
}

const organizerInitials = computed(() => {
  const name = detail.value?.event.performer || 'FT'
  return name
    .split(/\s+/)
    .slice(0, 2)
    .map((w) => w[0]?.toUpperCase() || '')
    .join('')
})

const longDateEyebrow = computed(() => {
  const iso = detail.value?.event.eventTime
  if (!iso) return 'Upcoming Event'
  const d = new Date(iso)
  if (Number.isNaN(d.getTime())) return iso
  return d.toLocaleDateString('en-US', { weekday: 'long', month: 'short', day: 'numeric' })
})

async function loadDetail() {
  loading.value = true
  try {
    const id = Number(route.params.id)
    const [ev, promoList, relatedList, seatList] = await Promise.all([
      eventApi.detail(id),
      promoApi.list().catch(() => [] as PromoCode[]),
      eventApi.related(id, 4).catch(() => [] as EventWithTiers[]),
      eventApi.seats(id).catch(() => [] as EventSeat[]),
    ])
    detail.value = ev
    promos.value = promoList.filter((p) => p.active)
    relatedEvents.value = relatedList
    seats.value = seatList
    if (ev.tiers.length) {
      const available = ev.tiers.find((t) => t.stock > 0) || ev.tiers[0]
      selectedTierId.value = available.id
      quantity.value = 1
      const initMap: Record<number, number> = {}
      for (const tItem of ev.tiers) {
        initMap[tItem.id] = tItem.id === available.id && tItem.stock > 0 ? 1 : 0
      }
      tierQuantities.value = initMap
    }
    const followKey = `flashtrade_follow_${ev.event.performer || ev.event.id}`
    followingOrganizer.value = localStorage.getItem(followKey) === '1'
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : 'Unable to load event')
  } finally {
    loading.value = false
  }
}

function toggleFollow() {
  if (!detail.value) return
  followingOrganizer.value = !followingOrganizer.value
  const followKey = `flashtrade_follow_${detail.value.event.performer || detail.value.event.id}`
  localStorage.setItem(followKey, followingOrganizer.value ? '1' : '0')
  ElMessage.success(followingOrganizer.value ? `Following ${detail.value.event.performer}` : 'Unfollowed')
}

function selectTier(tier: TicketTier) {
  selectedTierId.value = tier.id
  quantity.value = 1
}

function adjustQuantity(delta: number) {
  if (!selectedTier.value) return
  const maxAllowed = Math.max(1, selectedTier.value.limitPerUser)
  quantity.value = Math.min(maxAllowed, Math.max(1, quantity.value + delta))
}

function applyPromo(code: string) {
  showPromoInput.value = true
  promoCodeInput.value = code
  ElMessage.success(`Promo code ${code} applied`)
}

async function shareEvent() {
  try {
    await navigator.clipboard.writeText(window.location.href)
    ElMessage.success('Event link copied')
  } catch {
    ElMessage.info(window.location.href)
  }
}

async function handleCheckout() {
  if (!auth.isLoggedIn) {
    auth.openAuthDialog()
    return
  }

  submitting.value = true
  try {
    if (selectedLines.value.length > 0) {
      const idemKey = `chk-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`
      const checkoutDetail = await checkoutApi.createOrder({
        items: selectedLines.value.map((l) => ({ tierId: l.tier.id, quantity: l.quantity })),
        promoCode: promoCodeInput.value.trim() || undefined,
        currency: currencyStore.activeCurrency,
        idempotencyKey: idemKey,
        buyerName: auth.user?.displayName || auth.user?.username || undefined,
      })
      router.push(`/checkout/${checkoutDetail.order.id}`)
    } else if (selectedTier.value && selectedTier.value.stock === 0) {
      await waitlistApi.join(selectedTier.value.id, quantity.value)
      ElMessage.success('You are on the waitlist. We will reserve tickets automatically if spots open.')
      router.push('/wallet?tab=waitlist')
    } else {
      ElMessage.warning('Please select at least 1 ticket')
    }
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : 'Checkout failed')
  } finally {
    submitting.value = false
  }
}

async function payNowFromModal() {
  if (!createdOrder.value) return
  paying.value = true
  try {
    await orderApi.pay(createdOrder.value.id)
    ElMessage.success('Order confirmed! Your mobile tickets are ready.')
    orderDialogVisible.value = false
    router.push('/wallet')
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : 'Payment failed')
  } finally {
    paying.value = false
  }
}

function minPrice(item: EventWithTiers): number {
  if (!item.tiers.length) return 0
  return Math.min(...item.tiers.map((t) => t.priceCents))
}

watch(() => route.params.id, loadDetail)
watch(locale, loadDetail)
onMounted(loadDetail)
</script>

<template>
  <!-- Pure White Editorial Canvas matching Eventbrite Event Detail (FoodieLand) -->
  <div class="min-h-screen bg-white text-ink">
    <div v-if="loading" class="mx-auto max-w-[1120px] px-6 py-10">
      <el-skeleton animated>
        <template #template>
          <el-skeleton-item variant="image" style="width: 100%; height: 420px; border-radius: 16px" />
          <el-skeleton-item variant="h1" style="width: 60%; margin-top: 28px" />
          <el-skeleton-item variant="text" style="width: 40%; margin-top: 12px" />
        </template>
      </el-skeleton>
    </div>

    <div v-else-if="!detail" class="mx-auto max-w-[1120px] px-6 py-20 text-center">
      <h1 class="text-2xl font-extrabold text-[#161719]">Event not found</h1>
      <button
        type="button"
        class="mt-5 h-10 cursor-pointer rounded-full border-0 bg-[#161719] px-6 text-sm font-semibold text-white"
        @click="router.push('/')"
      >
        Back to events
      </button>
    </div>

    <template v-else>
      <!-- Ambient Blurred-Backdrop Hero Media Frame (Zero floating pills on image) -->
      <div class="mx-auto max-w-[1180px] px-4 pt-6 sm:px-6">
        <div class="relative flex items-center justify-center overflow-hidden rounded-[20px] bg-ink">
          <img
            v-if="detail.event.imageUrl"
            :src="detail.event.imageUrl"
            alt=""
            aria-hidden="true"
            class="pointer-events-none absolute inset-0 h-full w-full scale-110 object-cover opacity-45 blur-2xl"
          />
          <img
            v-if="detail.event.imageUrl"
            :src="detail.event.imageUrl"
            :alt="detail.event.title"
            class="relative z-10 max-h-[440px] w-full max-w-[920px] object-cover sm:aspect-[2/1]"
          />
          <div
            v-else
            class="relative z-10 flex h-[320px] w-full items-center justify-center text-white"
            :style="{ background: detail.event.accentColor || '#3a3247' }"
          >
            <span class="text-3xl font-extrabold">{{ detail.event.performer }}</span>
          </div>
        </div>
      </div>

      <!-- Main Editorial 2-Column Layout (Pure Typography, Zero Bento Box Clutter) -->
      <div class="mx-auto max-w-[1120px] px-5 pt-10 pb-16 sm:px-6">
        <div class="grid gap-12 lg:grid-cols-12">
          <!-- Left 8 Cols -->
          <div class="lg:col-span-8">
            <div class="flex items-center justify-between gap-4">
              <p class="m-0 text-[15px] font-bold text-[#39364f]">
                {{ longDateEyebrow }}
              </p>
              <button
                type="button"
                class="inline-flex h-9 cursor-pointer items-center gap-1.5 rounded-full border border-[#dbdae3] bg-white px-3.5 text-[13px] font-semibold text-[#161719] transition hover:bg-canvas"
                @click="shareEvent"
              >
                <Share class="h-4 w-4" />
                <span>{{ t('share') }}</span>
              </button>
            </div>

            <h1 class="mt-2.5 mb-0 text-[34px] font-extrabold leading-[1.08] tracking-[-0.03em] text-ink sm:text-[46px]">
              {{ detail.event.title }}
            </h1>

            <p class="mt-4 mb-0 text-[16px] leading-[1.6] text-[#39364f]">
              {{
                detail.event.description ||
                `Join ${detail.event.performer} live at ${detail.event.venueName} in ${detail.event.city}.`
              }}
            </p>

            <!-- Organizer Strip -->
            <div class="mt-7 flex flex-wrap items-center justify-between gap-4 rounded-[12px] bg-canvas px-5 py-4">
              <div class="flex items-center gap-3.5">
                <div class="flex h-11 w-11 shrink-0 items-center justify-center rounded-full bg-ink text-[14px] font-extrabold text-white">
                  {{ organizerInitials }}
                </div>
                <div>
                  <p class="m-0 text-[13px] text-[#6f7287]">
                    {{ t('byOrganizer') }} <strong class="text-[15px] font-bold text-ink">{{ detail.event.performer }}</strong>
                  </p>
                  <p class="mt-0.5 mb-0 text-[12px] text-[#6f7287]">{{ t('verifiedHost') }} · {{ detail.event.city }}</p>
                </div>
              </div>
              <button
                type="button"
                class="h-9 cursor-pointer rounded-[6px] border-0 px-5 text-[13px] font-bold transition"
                :class="
                  followingOrganizer
                    ? 'bg-[#e8e6f0] text-ink'
                    : 'bg-[#3659e3] text-white hover:bg-[#2a47be]'
                "
                @click="toggleFollow"
              >
                {{ followingOrganizer ? t('following') : t('follow') }}
              </button>
            </div>

            <!-- Date and time -->
            <section class="mt-10">
              <h2 class="m-0 text-[20px] font-extrabold tracking-[-0.015em] text-ink">{{ t('dateAndTime') }}</h2>
              <div class="mt-3.5 flex items-center gap-3 text-[15px] font-medium text-[#39364f]">
                <Calendar class="h-5 w-5 shrink-0 text-ink-2" />
                <span>{{ formatEventDate(detail.event.eventTime) }}</span>
              </div>
            </section>

            <!-- Interactive Venue Seat Map (for seated concerts/theaters/conferences) -->
            <SeatMapPicker
              v-if="seats.length"
              :event-id="detail.event.id"
              :seats="seats"
              :tiers="detail.tiers"
              :promo-code="promoCodeInput"
              @refresh="loadDetail"
            />

            <!-- Location + Interactive OpenStreetMap -->
            <section class="mt-9 border-t border-line pt-9">
              <h2 class="m-0 text-[20px] font-extrabold tracking-[-0.015em] text-ink">{{ t('location') }}</h2>
              <div class="mt-3.5 flex items-start gap-3">
                <Location class="mt-0.5 h-5 w-5 shrink-0 text-ink-2" />
                <div>
                  <p class="m-0 text-[15px] font-bold text-ink">{{ detail.event.venueName }}</p>
                  <p class="mt-0.5 mb-0 text-[14px] text-[#6f7287]">{{ detail.event.city }}</p>
                </div>
              </div>
              <VenueMapCard :venue-name="detail.event.venueName" :city="detail.event.city" />
            </section>

            <!-- Good to know (Highlights + Refund Policy) -->
            <section class="mt-9 border-t border-line pt-9">
              <h2 class="m-0 text-[20px] font-extrabold tracking-[-0.015em] text-ink">{{ t('goodToKnow') }}</h2>
              <div class="mt-5 grid gap-6 sm:grid-cols-2">
                <div>
                  <h3 class="m-0 text-[15px] font-bold text-ink">{{ t('highlights') }}</h3>
                  <ul class="m-0 mt-3 list-none space-y-2.5 p-0 text-[14px] text-[#39364f]">
                    <li class="flex items-center gap-2.5">
                      <Clock class="h-4 w-4 shrink-0 text-[#6f7287]" />
                      <span>{{ t('highlightDuration') }}</span>
                    </li>
                    <li class="flex items-center gap-2.5">
                      <Ticket class="h-4 w-4 shrink-0 text-[#6f7287]" />
                      <span>{{ t('highlightQr') }}</span>
                    </li>
                  </ul>
                </div>

                <div>
                  <h3 class="m-0 text-[15px] font-bold text-ink">{{ t('refundPolicy') }}</h3>
                  <p class="mt-3 mb-0 text-[14px] leading-relaxed text-[#39364f]">
                    {{ t('refundPolicyDesc') }}
                  </p>
                </div>
              </div>
            </section>

            <!-- Promo Codes (only shown if active promos exist) -->
            <section v-if="promos.length" class="mt-9 border-t border-line pt-9">
              <h2 class="m-0 text-[20px] font-extrabold tracking-[-0.015em] text-ink">{{ t('availableOffers') }}</h2>
              <div class="mt-3.5 flex flex-wrap gap-2.5">
                <button
                  v-for="promo in promos"
                  :key="promo.id"
                  type="button"
                  class="cursor-pointer rounded-full border border-dashed border-[#d1410c]/60 bg-[#fff2ee] px-4 py-1.5 text-[12px] font-bold text-[#d1410c] transition hover:bg-[#ffe4db]"
                  @click="applyPromo(promo.code)"
                >
                  {{ promo.code }} ·
                  {{
                    promo.discountType === 'PERCENT'
                      ? `${promo.discountValue}% OFF`
                      : `-${currencyStore.formatUsdCents(promo.discountValue)}`
                  }}
                </button>
              </div>
            </section>
          </div>

          <!-- Right 4 Cols: Clean Sticky Get Tickets Card -->
          <div class="lg:col-span-4">
            <div class="sticky top-24 rounded-[12px] border border-[#dbdae3] bg-white p-5 shadow-[0_2px_12px_rgba(30,10,60,0.06)]">
              <div class="flex items-baseline justify-between">
                <span class="text-[16px] font-extrabold text-ink">{{ t('ticketsLabel') }}</span>
                <span class="text-[12px] font-semibold text-[#6f7287]">{{ currencyStore.activeCurrency }}</span>
              </div>

              <div class="mt-4 space-y-2.5">
                <div
                  v-for="tier in detail.tiers"
                  :key="tier.id"
                  class="w-full rounded-[8px] border p-3.5 text-left transition"
                  :class="
                    (tierQuantities[tier.id] || 0) > 0
                      ? 'border-brand bg-[#fff9f7] ring-1 ring-brand/25'
                      : 'border-[#dbdae3] bg-white'
                  "
                  @click="selectTier(tier)"
                >
                  <div class="flex items-start justify-between gap-2">
                    <div>
                      <p class="m-0 text-[14px] font-bold text-ink">{{ tier.tierName }}</p>
                      <p class="mt-0.5 mb-0 text-[12px] text-[#6f7287]">
                        {{ t('maxLabel') }} {{ tier.limitPerUser }} ·
                        <span :class="tier.stock === 0 ? 'font-semibold text-[#d1410c]' : ''">
                          {{ tier.stock > 0 ? `${tier.stock} ${t('leftLabel')}` : t('soldOutWaitlist') }}
                        </span>
                      </p>
                    </div>
                    <span class="shrink-0 text-[15px] font-extrabold text-ink">
                      {{ currencyStore.formatUsdCents(tier.priceCents) }}
                    </span>
                  </div>

                  <div v-if="tier.stock > 0" class="mt-3 flex items-center justify-end gap-2">
                    <button
                      type="button"
                      aria-label="Decrease tier quantity"
                      :disabled="(tierQuantities[tier.id] || 0) <= 0"
                      class="flex h-7 w-7 cursor-pointer items-center justify-center rounded-[6px] border border-[#dbdae3] bg-white text-sm font-bold text-ink transition hover:bg-canvas disabled:opacity-35"
                      @click.stop="adjustTierQty(tier, -1)"
                    >
                      −
                    </button>
                    <span class="w-6 text-center text-[13px] font-bold text-ink tabular-nums">
                      {{ tierQuantities[tier.id] || 0 }}
                    </span>
                    <button
                      type="button"
                      aria-label="Increase tier quantity"
                      :disabled="(tierQuantities[tier.id] || 0) >= Math.min(tier.limitPerUser, tier.stock)"
                      class="flex h-7 w-7 cursor-pointer items-center justify-center rounded-[6px] border border-[#dbdae3] bg-white text-sm font-bold text-ink transition hover:bg-canvas disabled:opacity-35"
                      @click.stop="adjustTierQty(tier, 1)"
                    >
                      +
                    </button>
                  </div>
                </div>
              </div>

              <template v-if="selectedTier">
                <div v-if="selectedLines.length > 0" class="mt-3">
                  <button
                    v-if="!showPromoInput && !promoCodeInput"
                    type="button"
                    class="cursor-pointer border-0 bg-transparent p-0 text-[12px] font-semibold text-[#3659e3] hover:underline"
                    @click="showPromoInput = true"
                  >
                    {{ t('enterPromo') }}
                  </button>
                  <input
                    v-else
                    v-model="promoCodeInput"
                    type="text"
                    :placeholder="t('promoPlaceholder')"
                    class="h-9 w-full rounded-[6px] border border-[#dbdae3] px-3 text-[13px] text-ink outline-none focus:border-[#3659e3]"
                  />
                </div>

                <div class="mt-4 space-y-1.5 border-t border-line pt-4 text-[13px]">
                  <div v-if="rawSubtotalCents > 0" class="flex justify-between text-[#585163]">
                    <span>Subtotal</span>
                    <span class="tabular-nums">{{ currencyStore.formatUsdCents(rawSubtotalCents) }}</span>
                  </div>
                  <div v-if="estimatedServiceFeeCents > 0" class="flex justify-between text-[#585163]">
                    <span>Service fee (6%)</span>
                    <span class="tabular-nums">{{ currencyStore.formatUsdCents(estimatedServiceFeeCents) }}</span>
                  </div>
                  <div v-if="estimatedDiscountCents > 0" class="flex justify-between text-emerald-700">
                    <span>{{ t('discountLabel') }}</span>
                    <span class="tabular-nums">-{{ currencyStore.formatUsdCents(estimatedDiscountCents) }}</span>
                  </div>
                  <div class="flex justify-between pt-1 text-[16px] font-extrabold text-ink">
                    <span>{{ t('totalLabel') }}</span>
                    <span class="tabular-nums">{{ currencyStore.formatUsdCents(estimatedTotalCents) }}</span>
                  </div>
                  <p
                    v-if="currencyStore.isForeign"
                    class="m-0 text-right text-[11px] text-[#6f7287]"
                  >
                    1 USD = {{ currencyStore.activeRate.rateFromBase }} {{ currencyStore.activeCurrency }} ({{ formatMoney(estimatedTotalCents) }})
                  </p>
                </div>

                <button
                  type="button"
                  :disabled="submitting"
                  class="mt-5 flex h-11 w-full cursor-pointer items-center justify-center rounded-[6px] border-0 bg-[#d1410c] text-[15px] font-bold text-white transition hover:bg-[#9f2c15] disabled:opacity-60"
                  @click="handleCheckout"
                >
                  <template v-if="submitting">{{ t('processing') }}</template>
                  <template v-else-if="!auth.isLoggedIn">{{ t('getTickets') }}</template>
                  <template v-else-if="selectedLines.length > 0">
                    {{ t('checkOut') }} · {{ currencyStore.formatUsdCents(estimatedTotalCents) }}
                  </template>
                  <template v-else>{{ t('joinWaitlist') }}</template>
                </button>

                <a
                  :href="`/api/events/${detail.event.id}/calendar.ics`"
                  class="mt-3 flex h-9 w-full items-center justify-center rounded-[6px] border border-line bg-canvas text-[12px] font-bold text-ink-2 transition hover:bg-sunken"
                >
                  + Add to Calendar (.ics)
                </a>
              </template>
            </div>
          </div>
        </div>

        <!-- You might also like... (Real related events from catalog) -->
        <section v-if="relatedEvents.length" class="mt-16 border-t border-line pt-12">
          <h2 class="m-0 mb-6 text-[22px] font-extrabold tracking-[-0.02em] text-ink">
            {{ t('youMightLike') }}
          </h2>
          <div class="grid grid-cols-1 gap-5 sm:grid-cols-2 lg:grid-cols-4">
            <article
              v-for="item in relatedEvents"
              :key="item.event.id"
              class="group flex cursor-pointer flex-col gap-2.5"
              @click="router.push({ name: 'event-detail', params: { id: item.event.id } })"
            >
              <div class="eb-event-thumb w-full">
                <img
                  v-if="item.event.imageUrl"
                  :src="item.event.imageUrl"
                  :alt="item.event.title"
                  class="h-full w-full object-cover transition duration-300 group-hover:scale-[1.03]"
                />
              </div>
              <h3 class="m-0 line-clamp-2 text-[14px] font-bold leading-snug text-ink group-hover:underline">
                {{ item.event.title }}
              </h3>
              <p class="m-0 text-[12px] font-semibold text-[#39364f]">
                {{ formatEventDate(item.event.eventTime) }}
              </p>
              <p class="m-0 truncate text-[12px] text-[#6f7287]">
                {{ item.event.venueName }} · {{ item.event.city }}
              </p>
              <p class="m-0 text-[13px] font-bold text-ink">
                {{ t('fromPrice') }} {{ currencyStore.formatUsdCents(minPrice(item)) }}
              </p>
            </article>
          </div>
        </section>
      </div>
    </template>

    <!-- Checkout Confirmation Modal -->
    <el-dialog v-model="orderDialogVisible" title="Complete your order" width="430px" align-center>
      <div v-if="createdOrder" class="space-y-2.5 text-[14px] text-[#39364f]">
        <p class="m-0 text-[13px] text-[#6f7287]">Your seats are held for 15 minutes. Confirm below or pay later in your Orders tab.</p>
        <div class="flex justify-between pt-2">
          <span class="text-[#6f7287]">Order</span>
          <strong class="text-ink">#{{ createdOrder.id }}</strong>
        </div>
        <div class="flex justify-between">
          <span class="text-[#6f7287]">Tickets</span>
          <strong class="text-ink">{{ createdOrder.quantity }}</strong>
        </div>
        <div class="flex items-baseline justify-between border-t border-line pt-3">
          <span class="text-[#6f7287]">Total due</span>
          <div class="text-right">
            <strong class="text-[20px] font-extrabold text-[#d1410c]">{{ formatOrderPayAmount(createdOrder) }}</strong>
            <div
              v-if="createdOrder.currency && createdOrder.currency !== 'USD'"
              class="text-[11px] text-[#6f7287]"
            >
              1 USD = {{ createdOrder.fxRate }} {{ createdOrder.currency }} ({{ formatMoney(createdOrder.totalCents) }})
            </div>
          </div>
        </div>
      </div>
      <template #footer>
        <div class="flex justify-end gap-2">
          <button
            type="button"
            class="h-10 cursor-pointer rounded-[6px] border border-[#dbdae3] bg-white px-4 text-[13px] font-semibold text-ink hover:bg-canvas"
            @click="orderDialogVisible = false; router.push({ path: '/wallet', query: { tab: 'orders' } })"
          >
            Pay later
          </button>
          <button
            type="button"
            :disabled="paying"
            class="h-10 cursor-pointer rounded-[6px] border-0 bg-[#d1410c] px-5 text-[13px] font-bold text-white hover:bg-[#9f2c15] disabled:opacity-60"
            @click="payNowFromModal"
          >
            {{ paying ? 'Confirming...' : 'Place order' }}
          </button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { ArrowLeft, Calendar, Location, Promotion, Ticket } from '@element-plus/icons-vue'
import {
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
import type { EventWithTiers, Order, PromoCode, TicketTier } from '../types'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const currencyStore = useCurrencyStore()

const detail = ref<EventWithTiers | null>(null)
const promos = ref<PromoCode[]>([])
const loading = ref(true)
const selectedTierId = ref<number | null>(null)
const quantity = ref(1)
const promoCodeInput = ref('')
const submitting = ref(false)
const createdOrder = ref<Order | null>(null)
const orderDialogVisible = ref(false)
const paying = ref(false)

const selectedTier = computed<TicketTier | undefined>(() =>
  detail.value?.tiers.find((t) => t.id === selectedTierId.value)
)

const rawSubtotalCents = computed(() => {
  if (!selectedTier.value) return 0
  return selectedTier.value.priceCents * quantity.value
})

const matchedPromo = computed(() => {
  const code = promoCodeInput.value.trim().toUpperCase()
  if (!code) return null
  return promos.value.find((p) => p.active && p.code.toUpperCase() === code) || null
})

const estimatedDiscountCents = computed(() => {
  const promo = matchedPromo.value
  if (!promo || rawSubtotalCents.value <= 0) return 0
  if (promo.discountType === 'PERCENT') {
    return Math.min(rawSubtotalCents.value, Math.floor((rawSubtotalCents.value * promo.discountValue) / 100))
  }
  if (promo.discountType === 'FIXED_CENTS') {
    return Math.min(rawSubtotalCents.value, promo.discountValue)
  }
  return 0
})

const estimatedTotalCents = computed(() => Math.max(0, rawSubtotalCents.value - estimatedDiscountCents.value))

async function loadDetail() {
  loading.value = true
  try {
    const id = Number(route.params.id)
    const [ev, promoList] = await Promise.all([
      eventApi.detail(id),
      promoApi.list().catch(() => [] as PromoCode[]),
    ])
    detail.value = ev
    promos.value = promoList.filter((p) => p.active)
    if (ev.tiers.length) {
      const available = ev.tiers.find((t) => t.stock > 0) || ev.tiers[0]
      selectedTierId.value = available.id
      quantity.value = 1
    }
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : 'Failed to load event')
  } finally {
    loading.value = false
  }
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
  promoCodeInput.value = code
  ElMessage.success(`Applied promo code ${code}`)
}

async function handleCheckout() {
  if (!auth.isLoggedIn) {
    auth.openAuthDialog()
    return
  }
  if (!selectedTier.value) return

  submitting.value = true
  try {
    if (selectedTier.value.stock > 0) {
      const order = await orderApi.place(
        selectedTier.value.id,
        quantity.value,
        promoCodeInput.value,
        currencyStore.activeCurrency
      )
      createdOrder.value = order
      orderDialogVisible.value = true
      await loadDetail()
    } else {
      await waitlistApi.join(selectedTier.value.id, quantity.value)
      ElMessage.success('Added to waitlist. Tickets will auto-allocate when stock opens.')
      router.push('/wallet')
    }
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : 'Unable to submit order')
  } finally {
    submitting.value = false
  }
}

async function payNowFromModal() {
  if (!createdOrder.value) return
  paying.value = true
  try {
    await orderApi.pay(createdOrder.value.id)
    ElMessage.success('Payment confirmed! Your e-tickets have been issued.')
    orderDialogVisible.value = false
    router.push('/wallet')
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : 'Payment failed')
  } finally {
    paying.value = false
  }
}

onMounted(loadDetail)
</script>

<template>
  <div class="bg-[var(--eb-bg)] pb-16">
    <!-- Top Editorial Media Stage -->
    <div class="bg-[var(--eb-sunken)] pt-5 pb-10">
      <div class="eb-container">
        <button
          type="button"
          class="mb-5 inline-flex cursor-pointer items-center gap-1.5 border-0 bg-transparent p-0 text-[13px] font-semibold text-[#585163] transition hover:text-[#161719]"
          @click="router.push('/')"
        >
          <ArrowLeft class="h-4 w-4" />
          <span>Back to events</span>
        </button>

        <div v-if="loading">
          <el-skeleton animated>
            <template #template>
              <el-skeleton-item variant="image" style="width: 100%; height: 360px; border-radius: 16px" />
            </template>
          </el-skeleton>
        </div>

        <div
          v-else-if="detail"
          class="relative overflow-hidden rounded-[16px] bg-[#161719] shadow-[0_12px_32px_rgba(25,22,19,0.12)]"
        >
          <img
            v-if="detail.event.imageUrl"
            :src="detail.event.imageUrl"
            :alt="detail.event.title"
            class="h-[260px] w-full object-cover sm:h-[390px]"
          />
          <div
            v-else
            class="flex h-[260px] w-full items-end p-8 text-white"
            :style="{ background: detail.event.accentColor || '#3a3247' }"
          >
            <span class="text-2xl font-extrabold">{{ detail.event.performer }}</span>
          </div>
          <div class="pointer-events-none absolute inset-x-0 bottom-0 h-28 bg-gradient-to-t from-black/55 to-transparent" />
          <div class="absolute bottom-5 left-6 flex flex-wrap items-center gap-2">
            <span class="rounded-[4px] bg-[#ff5010] px-2.5 py-1 text-[11px] font-extrabold uppercase tracking-[0.06em] text-white">
              {{ detail.event.eventType || 'LIVE EVENT' }}
            </span>
            <span
              v-if="detail.event.city"
              class="rounded-[4px] bg-black/60 px-2.5 py-1 text-[11px] font-bold uppercase tracking-[0.04em] text-white backdrop-blur-sm"
            >
              {{ detail.event.city }}
            </span>
          </div>
        </div>
      </div>
    </div>

    <div class="eb-container pt-9">
      <el-empty v-if="!loading && !detail" description="Event not found" />

      <div v-else-if="detail" class="grid gap-10 lg:grid-cols-12">
        <!-- Left 7 cols: Event Story & Metadata -->
        <div class="space-y-8 lg:col-span-7">
          <div>
            <p v-if="detail.event.performer" class="m-0 text-[14px] font-bold text-[#d1410c]">
              Presented by {{ detail.event.performer }}
            </p>
            <h1 class="mt-2 mb-0 text-[32px] font-extrabold leading-[1.12] tracking-[-0.03em] text-black sm:text-[42px]">
              {{ detail.event.title }}
            </h1>
          </div>

          <div class="grid gap-4 sm:grid-cols-2">
            <div class="flex items-start gap-3.5 rounded-[14px] bg-white p-5 shadow-[0_1px_3px_rgba(25,22,19,0.04)]">
              <div class="flex h-10 w-10 shrink-0 items-center justify-center rounded-full bg-[#f5f5f0] text-[#161719]">
                <Calendar class="h-5 w-5" />
              </div>
              <div>
                <p class="m-0 text-[11px] font-bold uppercase tracking-[0.06em] text-[#6f7287]">Date &amp; Time</p>
                <p class="mt-1 mb-0 text-[14px] font-bold text-[#161719]">
                  {{ formatEventDate(detail.event.eventTime) }}
                </p>
              </div>
            </div>

            <div class="flex items-start gap-3.5 rounded-[14px] bg-white p-5 shadow-[0_1px_3px_rgba(25,22,19,0.04)]">
              <div class="flex h-10 w-10 shrink-0 items-center justify-center rounded-full bg-[#f5f5f0] text-[#161719]">
                <Location class="h-5 w-5" />
              </div>
              <div>
                <p class="m-0 text-[11px] font-bold uppercase tracking-[0.06em] text-[#6f7287]">Location</p>
                <p class="mt-1 mb-0 text-[14px] font-bold text-[#161719]">
                  {{ detail.event.venueName }}
                </p>
                <p class="mt-0.5 mb-0 text-[12px] text-[#585163]">{{ detail.event.city }}</p>
              </div>
            </div>
          </div>

          <div class="rounded-[16px] bg-white p-6 shadow-[0_1px_3px_rgba(25,22,19,0.04)] sm:p-7">
            <h2 class="m-0 text-[19px] font-extrabold tracking-[-0.015em] text-[#161719]">About this event</h2>
            <p class="mt-3 mb-0 whitespace-pre-line text-[15px] leading-[1.7] text-[#39364f]">
              {{
                detail.event.description ||
                `${detail.event.title} featuring ${detail.event.performer} live at ${detail.event.venueName}, ${detail.event.city}.`
              }}
            </p>
            <div v-if="detail.event.sourceUrl" class="mt-5">
              <a
                :href="detail.event.sourceUrl"
                target="_blank"
                rel="noopener noreferrer"
                class="inline-flex items-center gap-1 text-[13px] font-bold text-[var(--eb-cta)] hover:underline"
              >
                Official listing reference ↗
              </a>
            </div>
          </div>

          <div
            v-if="promos.length"
            class="rounded-[16px] bg-white p-6 shadow-[0_1px_3px_rgba(25,22,19,0.04)]"
          >
            <div class="flex items-center gap-2">
              <Promotion class="h-4 w-4 text-[var(--eb-accent)]" />
              <h3 class="m-0 text-[16px] font-extrabold text-[#161719]">Available promo codes</h3>
            </div>
            <p class="mt-1 mb-3 text-[12px] text-[#585163]">Click a code below to apply it directly to your checkout.</p>
            <div class="flex flex-wrap gap-2.5">
              <button
                v-for="promo in promos"
                :key="promo.id"
                type="button"
                class="cursor-pointer rounded-full border border-dashed border-[#ff5010]/60 bg-[#fff2ee] px-4 py-1.5 text-[12px] font-bold text-[#d1410c] transition hover:bg-[#ffe4db]"
                @click="applyPromo(promo.code)"
              >
                {{ promo.code }} ·
                {{
                  promo.discountType === 'PERCENT'
                    ? `${promo.discountValue}% OFF`
                    : `-${currencyStore.formatUsdCents(promo.discountValue)}`
                }}
                ({{ Math.max(0, promo.maxUses - promo.usedCount) }} left)
              </button>
            </div>
          </div>
        </div>

        <!-- Right 5 cols: Sticky Editorial Ticket Checkout Box -->
        <div class="lg:col-span-5">
          <div class="sticky top-24 rounded-[18px] bg-white p-6 shadow-[0_8px_28px_rgba(25,22,19,0.08)] sm:p-7">
            <div class="flex items-center justify-between">
              <h2 class="m-0 text-[20px] font-extrabold tracking-[-0.02em] text-[#161719]">Select tickets</h2>
              <span class="inline-flex items-center gap-1 rounded-full bg-[#f5f5f0] px-2.5 py-1 text-[11px] font-bold text-[#161719]">
                <Ticket class="h-3.5 w-3.5 text-[#ff5010]" />
                {{ currencyStore.activeCurrency }}
              </span>
            </div>

            <div class="mt-5 space-y-3">
              <button
                v-for="tier in detail.tiers"
                :key="tier.id"
                type="button"
                class="w-full cursor-pointer rounded-[12px] border p-4 text-left transition"
                :class="
                  selectedTierId === tier.id
                    ? 'border-[#161719] bg-[#faf9f5] shadow-[0_0_0_1px_#161719]'
                    : 'border-[#e6e3db] bg-white hover:border-[#a9a59a]'
                "
                @click="selectTier(tier)"
              >
                <div class="flex items-start justify-between gap-3">
                  <div>
                    <p class="m-0 text-[15px] font-bold text-[#161719]">
                      {{ tier.tierName }}
                      <span class="ml-1 text-[12px] font-medium text-[#6f7287]">{{ tier.tierCode }}</span>
                    </p>
                    <p class="mt-1 mb-0 text-[12px] text-[#585163]">
                      Limit {{ tier.limitPerUser }} per buyer ·
                      <span :class="tier.stock === 0 ? 'font-bold text-[#d1410c]' : 'font-semibold text-[#161719]'">
                        {{ tier.stock > 0 ? `${tier.stock} remaining` : 'Sold out (Waitlist open)' }}
                      </span>
                    </p>
                  </div>
                  <span class="shrink-0 text-[16px] font-extrabold text-[#161719]">
                    {{ currencyStore.formatUsdCents(tier.priceCents) }}
                  </span>
                </div>
              </button>
            </div>

            <template v-if="selectedTier">
              <div class="mt-6 flex items-center justify-between border-t border-[#eeebe3] pt-5">
                <span class="text-[14px] font-semibold text-[#161719]">Quantity</span>
                <div class="inline-flex items-center gap-3 rounded-full border border-[#e2ded5] bg-[#faf9f5] px-2 py-1">
                  <button
                    type="button"
                    aria-label="Decrease quantity"
                    :disabled="quantity <= 1"
                    class="flex h-7 w-7 cursor-pointer items-center justify-center rounded-full border-0 bg-white text-base font-bold text-[#161719] shadow-xs transition hover:bg-[#eceae3] disabled:cursor-not-allowed disabled:opacity-40"
                    @click="adjustQuantity(-1)"
                  >
                    −
                  </button>
                  <span class="w-5 text-center text-[14px] font-extrabold text-[#161719]">{{ quantity }}</span>
                  <button
                    type="button"
                    aria-label="Increase quantity"
                    :disabled="quantity >= selectedTier.limitPerUser"
                    class="flex h-7 w-7 cursor-pointer items-center justify-center rounded-full border-0 bg-white text-base font-bold text-[#161719] shadow-xs transition hover:bg-[#eceae3] disabled:cursor-not-allowed disabled:opacity-40"
                    @click="adjustQuantity(1)"
                  >
                    +
                  </button>
                </div>
              </div>

              <div v-if="selectedTier.stock > 0" class="mt-4">
                <label class="mb-1.5 block text-[12px] font-semibold text-[#585163]">Promo code (optional)</label>
                <input
                  v-model="promoCodeInput"
                  type="text"
                  placeholder="Enter or pick a code on the left"
                  class="h-10 w-full rounded-[8px] border border-[#e2ded5] bg-[#faf9f5] px-3.5 text-[14px] text-[#161719] outline-none transition focus:border-[#161719] focus:bg-white"
                />
              </div>

              <div class="mt-5 space-y-2 border-t border-[#eeebe3] pt-4 text-[14px]">
                <div class="flex justify-between text-[#585163]">
                  <span>Subtotal ({{ quantity }} {{ quantity > 1 ? 'tickets' : 'ticket' }})</span>
                  <span class="font-medium text-[#161719]">{{ currencyStore.formatUsdCents(rawSubtotalCents) }}</span>
                </div>
                <div v-if="estimatedDiscountCents > 0" class="flex justify-between text-emerald-700">
                  <span>Promo discount</span>
                  <span class="font-semibold">-{{ currencyStore.formatUsdCents(estimatedDiscountCents) }}</span>
                </div>
                <div class="flex justify-between pt-1.5 text-[17px] font-extrabold text-[#161719]">
                  <span>Total ({{ currencyStore.activeCurrency }})</span>
                  <span>{{ currencyStore.formatUsdCents(estimatedTotalCents) }}</span>
                </div>
                <p
                  v-if="currencyStore.isForeign"
                  class="m-0 pt-0.5 text-right text-[11px] text-[#6f7287]"
                >
                  Locked FX 1 USD = {{ currencyStore.activeRate.rateFromBase }} {{ currencyStore.activeCurrency }} · Base {{ formatMoney(estimatedTotalCents) }}
                </p>
              </div>

              <button
                type="button"
                :disabled="submitting"
                class="mt-6 flex h-12 w-full cursor-pointer items-center justify-center rounded-full border-0 bg-[var(--eb-cta)] px-6 text-[15px] font-bold text-white transition hover:bg-[var(--eb-cta-hover)] disabled:cursor-not-allowed disabled:opacity-60"
                @click="handleCheckout"
              >
                <template v-if="submitting">Processing...</template>
                <template v-else-if="!auth.isLoggedIn">Sign in to reserve tickets</template>
                <template v-else-if="selectedTier.stock > 0">
                  Reserve now · {{ currencyStore.formatUsdCents(estimatedTotalCents) }}
                </template>
                <template v-else>Join sold-out waitlist</template>
              </button>
              <p class="mt-3 mb-0 text-center text-[11px] text-[#6f7287]">
                Tickets are held atomically for 2 minutes upon checkout.
              </p>
            </template>
          </div>
        </div>
      </div>
    </div>

    <!-- Instant Payment Modal -->
    <el-dialog v-model="orderDialogVisible" title="Tickets Reserved — Complete Payment Within 2 Min" width="440px" align-center>
      <div v-if="createdOrder" class="space-y-2.5 text-[14px] text-[#39364f]">
        <div class="flex justify-between">
          <span class="text-[#6f7287]">Order ID</span>
          <strong class="text-[#161719]">#{{ createdOrder.id }}</strong>
        </div>
        <div class="flex justify-between">
          <span class="text-[#6f7287]">Quantity</span>
          <strong class="text-[#161719]">{{ createdOrder.quantity }} {{ createdOrder.quantity > 1 ? 'tickets' : 'ticket' }}</strong>
        </div>
        <div class="flex items-baseline justify-between border-t border-[#eeebe3] pt-3">
          <span class="text-[#6f7287]">Amount Due</span>
          <div class="text-right">
            <strong class="text-[20px] font-extrabold text-[var(--eb-cta)]">{{ formatOrderPayAmount(createdOrder) }}</strong>
            <div
              v-if="createdOrder.currency && createdOrder.currency !== 'USD'"
              class="text-[11px] text-[#6f7287]"
            >
              Locked 1 USD = {{ createdOrder.fxRate }} {{ createdOrder.currency }} · Base {{ formatMoney(createdOrder.totalCents) }}
            </div>
          </div>
        </div>
      </div>
      <template #footer>
        <div class="flex justify-end gap-2">
          <button
            type="button"
            class="h-10 cursor-pointer rounded-full border-0 bg-[#f0efe9] px-4 text-[13px] font-semibold text-[#161719] transition hover:bg-[#e4e2d9]"
            @click="orderDialogVisible = false; router.push('/wallet')"
          >
            Pay later in Wallet
          </button>
          <button
            type="button"
            :disabled="paying"
            class="h-10 cursor-pointer rounded-full border-0 bg-[var(--eb-cta)] px-5 text-[13px] font-bold text-white transition hover:bg-[var(--eb-cta-hover)] disabled:opacity-60"
            @click="payNowFromModal"
          >
            {{ paying ? 'Confirming...' : 'Pay now & issue tickets' }}
          </button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

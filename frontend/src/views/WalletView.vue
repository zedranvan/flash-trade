<script setup lang="ts">
import { onMounted, onUnmounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import QrcodeVue from 'qrcode.vue'
import { Refresh, Ticket as TicketIcon, Timer } from '@element-plus/icons-vue'
import {
  formatEventDate,
  formatMoney,
  formatOrderPayAmount,
  orderApi,
  ticketApi,
  waitlistApi,
} from '../api/client'
import { useAuthStore } from '../stores/auth'
import { useI18n } from '../stores/i18n'
import type { Order, Ticket, WaitingQueueEntry } from '../types'

const router = useRouter()
const auth = useAuthStore()
const { t } = useI18n()

const activeTab = ref<'tickets' | 'orders' | 'waitlist'>('tickets')
const loading = ref(false)
const tickets = ref<Ticket[]>([])
const orders = ref<Order[]>([])
const waitlist = ref<WaitingQueueEntry[]>([])
const nowMs = ref(Date.now())
let timerHandle: number | null = null

async function loadAll() {
  if (!auth.isLoggedIn) return
  loading.value = true
  try {
    const [tList, oList, wList] = await Promise.all([
      ticketApi.listMine(),
      orderApi.listMine(),
      waitlistApi.listMine(),
    ])
    tickets.value = tList
    orders.value = oList
    waitlist.value = wList
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : 'Failed to load wallet')
  } finally {
    loading.value = false
  }
}

function countdownText(expireAt: string): string {
  const diffSec = Math.max(0, Math.floor((new Date(expireAt).getTime() - nowMs.value) / 1000))
  const m = String(Math.floor(diffSec / 60)).padStart(2, '0')
  const s = String(diffSec % 60).padStart(2, '0')
  return `${m}:${s}`
}

async function handlePay(orderId: number) {
  try {
    await orderApi.pay(orderId)
    ElMessage.success('Payment confirmed! E-tickets issued.')
    await loadAll()
    activeTab.value = 'tickets'
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : 'Payment failed')
  }
}

async function handleCancelOrder(orderId: number) {
  try {
    await orderApi.cancel(orderId)
    ElMessage.success('Order cancelled and inventory released.')
    await loadAll()
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : 'Failed to cancel order')
  }
}

async function handleRefundOrder(orderId: number) {
  try {
    await ElMessageBox.confirm(
      'Refund this paid order? All unused e-tickets will be voided immediately and inventory returned to the pool.',
      'Confirm Refund',
      { confirmButtonText: 'Confirm Refund', cancelButtonText: 'Keep Tickets', type: 'warning' }
    )
    await orderApi.refund(orderId, 'USER_REQUESTED')
    ElMessage.success('Order refunded, e-tickets voided, and ledger recorded.')
    await loadAll()
  } catch (err) {
    if (err !== 'cancel') {
      ElMessage.error(err instanceof Error ? err.message : 'Refund failed')
    }
  }
}

async function handleCancelWaitlist(id: number) {
  try {
    await waitlistApi.cancel(id)
    ElMessage.success('Removed from waitlist')
    await loadAll()
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : 'Failed to leave waitlist')
  }
}

async function copyCode(code: string) {
  try {
    await navigator.clipboard.writeText(code)
    ElMessage.success(`Copied check-in code ${code}`)
  } catch {
    ElMessage.info(code)
  }
}

function orderBadgeClass(status: string): string {
  if (status === 'PAID') return 'bg-emerald-50 text-emerald-700'
  if (status === 'CREATED') return 'bg-amber-50 text-amber-800'
  if (status === 'EXPIRED') return 'bg-red-50 text-red-700'
  if (status === 'REFUNDED') return 'bg-purple-50 text-purple-700'
  return 'bg-[#f0efe9] text-[#585163]'
}

onMounted(() => {
  loadAll()
  timerHandle = window.setInterval(() => {
    nowMs.value = Date.now()
  }, 1000)
})

onUnmounted(() => {
  if (timerHandle !== null) window.clearInterval(timerHandle)
})
</script>

<template>
  <div class="bg-[var(--eb-bg)] pb-16">
    <section class="bg-[var(--eb-sunken)] py-10">
      <div class="eb-container flex flex-wrap items-end justify-between gap-4">
        <div>
          <span class="text-[12px] font-bold uppercase tracking-[0.07em] text-[#d1410c]">{{ t('walletEyebrow') }}</span>
          <h1 class="mt-1 mb-0 text-[30px] font-extrabold leading-[1.12] tracking-[-0.03em] text-black sm:text-[40px]">
            {{ t('walletTitle') }}
          </h1>
          <p class="mt-2 mb-0 text-[14px] text-[#585163]">
            {{ t('walletSub') }}
          </p>
        </div>

        <div class="flex items-center gap-2.5">
          <button
            type="button"
            class="inline-flex h-10 cursor-pointer items-center gap-1.5 rounded-full border-0 bg-white px-4 text-[13px] font-semibold text-[#161719] shadow-xs transition hover:bg-[#f5f5f0]"
            @click="loadAll"
          >
            <Refresh class="h-4 w-4" />
            <span>{{ t('refresh') }}</span>
          </button>
          <button
            type="button"
            class="inline-flex h-10 cursor-pointer items-center rounded-full border-0 bg-[#161719] px-5 text-[13px] font-semibold text-white transition hover:bg-[#2b2d31]"
            @click="router.push('/')"
          >
            {{ t('exploreEvents') }}
          </button>
        </div>
      </div>
    </section>

    <div class="eb-container pt-8">
      <div
        v-if="!auth.isLoggedIn"
        class="mx-auto max-w-lg rounded-[18px] bg-white p-12 text-center shadow-[0_2px_10px_rgba(25,22,19,0.05)]"
      >
        <div class="mx-auto flex h-14 w-14 items-center justify-center rounded-full bg-[#fff2ee] text-[#ff5010]">
          <TicketIcon class="h-7 w-7" />
        </div>
        <h2 class="mt-4 mb-0 text-[20px] font-extrabold text-[#161719]">{{ t('signInPasses') }}</h2>
        <p class="mt-2 mb-6 text-[14px] text-[#585163]">
          {{ t('signInPassesSub') }}
        </p>
        <button
          type="button"
          class="h-11 cursor-pointer rounded-full border-0 bg-[var(--eb-cta)] px-7 text-[14px] font-bold text-white transition hover:bg-[var(--eb-cta-hover)]"
          @click="auth.openAuthDialog()"
        >
          {{ t('signInNow') }}
        </button>
      </div>

      <template v-else>
        <!-- Clean Eventbrite Underline Tab Switcher -->
        <div class="mb-7 inline-flex items-center gap-7 border-b border-[var(--eb-border-warm)] pr-2">
          <button
            type="button"
            class="-mb-px cursor-pointer border-0 border-b-2 bg-transparent px-0.5 pb-3 text-[14px] font-bold transition"
            :class="activeTab === 'tickets' ? 'border-[var(--eb-cta)] text-[#161719]' : 'border-transparent text-[#6f7287] hover:text-[#161719]'"
            @click="activeTab = 'tickets'"
          >
            {{ t('eTicketsTab') }} ({{ tickets.length }})
          </button>
          <button
            type="button"
            class="-mb-px cursor-pointer border-0 border-b-2 bg-transparent px-0.5 pb-3 text-[14px] font-bold transition"
            :class="activeTab === 'orders' ? 'border-[var(--eb-cta)] text-[#161719]' : 'border-transparent text-[#6f7287] hover:text-[#161719]'"
            @click="activeTab = 'orders'"
          >
            {{ t('ordersTab') }} ({{ orders.length }})
          </button>
          <button
            type="button"
            class="-mb-px cursor-pointer border-0 border-b-2 bg-transparent px-0.5 pb-3 text-[14px] font-bold transition"
            :class="activeTab === 'waitlist' ? 'border-[var(--eb-cta)] text-[#161719]' : 'border-transparent text-[#6f7287] hover:text-[#161719]'"
            @click="activeTab = 'waitlist'"
          >
            {{ t('waitlistTab') }} ({{ waitlist.length }})
          </button>
        </div>

        <!-- E-Tickets Tab: Perforated Physical Ticket Stub Cards -->
        <div v-if="activeTab === 'tickets'">
          <div
            v-if="!loading && tickets.length === 0"
            class="rounded-[16px] bg-white py-14 text-center shadow-[0_1px_3px_rgba(25,22,19,0.04)]"
          >
            <p class="m-0 text-[15px] font-bold text-[#161719]">No e-tickets issued yet</p>
            <p class="mt-1.5 mb-0 text-[13px] text-[#585163]">Reserve and pay for an event to receive your QR gate pass.</p>
          </div>

          <div v-else class="grid gap-6 md:grid-cols-2">
            <div
              v-for="ticket in tickets"
              :key="ticket.id"
              class="relative flex flex-col justify-between overflow-hidden rounded-[16px] bg-white shadow-[0_3px_14px_rgba(25,22,19,0.06)] sm:flex-row"
            >
              <div class="flex flex-1 flex-col justify-between p-6">
                <div>
                  <div class="flex items-center justify-between gap-2">
                    <span class="text-[11px] font-extrabold uppercase tracking-[0.06em] text-[#ff5010]">
                      ORDER #{{ ticket.orderId }} · TIER #{{ ticket.tierId }}
                    </span>
                    <span
                      class="rounded-[4px] px-2 py-0.5 text-[11px] font-extrabold uppercase tracking-[0.04em]"
                      :class="
                        ticket.status === 'UNUSED'
                          ? 'bg-[#ceff58] text-[#161719]'
                          : ticket.status === 'VOID'
                            ? 'bg-red-50 text-red-700'
                            : 'bg-[#eceae3] text-[#585163]'
                      "
                    >
                      {{ ticket.status === 'UNUSED' ? t('validEntry') : ticket.status === 'VOID' ? t('voidRefunded') : t('checkedIn') }}
                    </span>
                  </div>

                  <p class="mt-4 mb-0 font-mono text-[18px] font-black tracking-wide text-[#161719]">
                    {{ ticket.ticketCode }}
                  </p>
                  <p class="mt-1.5 mb-0 text-[12px] text-[#585163]">
                    Issued {{ formatEventDate(ticket.createdAt) }}
                  </p>
                  <p v-if="ticket.verifiedAt" class="mt-1 mb-0 text-[12px] font-semibold text-emerald-700">
                    Verified at {{ ticket.gateId }} · {{ formatEventDate(ticket.verifiedAt) }}
                  </p>
                </div>

                <div class="mt-5">
                  <button
                    type="button"
                    class="h-8 cursor-pointer rounded-full border-0 bg-[#f0efe9] px-3.5 text-[12px] font-bold text-[#161719] transition hover:bg-[#e5e3da]"
                    @click="copyCode(ticket.ticketCode)"
                  >
                    {{ t('copyTicketCode') }}
                  </button>
                </div>
              </div>

              <!-- Perforated tear line with semicircular punch notches -->
              <div class="relative flex flex-col items-center justify-center border-t border-dashed border-[#d9d5cb] bg-[#faf9f5] p-6 sm:w-[172px] sm:border-l sm:border-t-0">
                <span class="pointer-events-none hidden h-5 w-5 rounded-full bg-[var(--eb-bg)] sm:absolute sm:-left-2.5 sm:-top-2.5 sm:block" />
                <span class="pointer-events-none hidden h-5 w-5 rounded-full bg-[var(--eb-bg)] sm:absolute sm:-bottom-2.5 sm:-left-2.5 sm:block" />
                <div class="rounded-lg bg-white p-2 shadow-xs">
                  <QrcodeVue :value="ticket.ticketCode" :size="104" foreground="#161719" level="M" />
                </div>
                <span class="mt-2.5 text-[10px] font-bold uppercase tracking-[0.06em] text-[#6f7287]">{{ t('scanAtGate') }}</span>
              </div>
            </div>
          </div>
        </div>

        <!-- Orders Tab -->
        <div v-else-if="activeTab === 'orders'">
          <div
            v-if="!loading && orders.length === 0"
            class="rounded-[16px] bg-white py-14 text-center shadow-[0_1px_3px_rgba(25,22,19,0.04)]"
          >
            <p class="m-0 text-[15px] font-bold text-[#161719]">No orders yet</p>
          </div>

          <div v-else class="space-y-4">
            <div
              v-for="o in orders"
              :key="o.id"
              class="flex flex-col justify-between gap-4 rounded-[16px] bg-white p-5 shadow-[0_1px_4px_rgba(25,22,19,0.05)] sm:flex-row sm:items-center sm:px-6"
            >
              <div class="space-y-1.5">
                <div class="flex flex-wrap items-center gap-2.5">
                  <span class="text-[16px] font-extrabold text-[#161719]">Order #{{ o.id }}</span>
                  <span
                    class="rounded-[4px] px-2 py-0.5 text-[11px] font-extrabold uppercase tracking-[0.04em]"
                    :class="orderBadgeClass(o.status)"
                  >
                    {{ o.status }}
                  </span>
                  <span
                    v-if="o.status === 'CREATED'"
                    class="inline-flex items-center gap-1 rounded-full bg-[#fff2ee] px-2.5 py-0.5 text-[12px] font-bold text-[#d1410c]"
                  >
                    <Timer class="h-3.5 w-3.5" />
                    Expires in {{ countdownText(o.expireAt) }}
                  </span>
                </div>
                <p class="m-0 text-[13px] text-[#585163]">
                  Tier #{{ o.tierId }} · {{ o.quantity }} {{ o.quantity > 1 ? 'tickets' : 'ticket' }} · Placed {{ formatEventDate(o.createdAt) }}
                  <span v-if="o.discountCents"> · Saved {{ formatMoney(o.discountCents) }}</span>
                  <span v-if="o.currency && o.currency !== 'USD'">
                    · Locked 1 USD = {{ o.fxRate }} {{ o.currency }} (Base {{ formatMoney(o.totalCents) }})
                  </span>
                </p>
              </div>

              <div class="flex flex-wrap items-center gap-3">
                <span class="text-[19px] font-extrabold text-[#161719]">{{ formatOrderPayAmount(o) }}</span>
                <template v-if="o.status === 'CREATED'">
                  <button
                    type="button"
                    class="h-9 cursor-pointer rounded-full border-0 bg-[var(--eb-cta)] px-4 text-[13px] font-bold text-white transition hover:bg-[var(--eb-cta-hover)]"
                    @click="handlePay(o.id)"
                  >
                    {{ t('payNow') }}
                  </button>
                  <button
                    type="button"
                    class="h-9 cursor-pointer rounded-full border-0 bg-[#f0efe9] px-4 text-[13px] font-semibold text-[#161719] transition hover:bg-[#e5e3da]"
                    @click="handleCancelOrder(o.id)"
                  >
                    {{ t('cancelBtn') }}
                  </button>
                </template>
                <button
                  v-else-if="o.status === 'PAID'"
                  type="button"
                  class="h-9 cursor-pointer rounded-full border-0 bg-[#f0efe9] px-4 text-[13px] font-semibold text-[#161719] transition hover:bg-[#e5e3da]"
                  @click="handleRefundOrder(o.id)"
                >
                  {{ t('requestRefund') }}
                </button>
              </div>
            </div>
          </div>
        </div>

        <!-- Waitlist Tab -->
        <div v-else>
          <div
            v-if="!loading && waitlist.length === 0"
            class="rounded-[16px] bg-white py-14 text-center shadow-[0_1px_3px_rgba(25,22,19,0.04)]"
          >
            <p class="m-0 text-[15px] font-bold text-[#161719]">No active waitlist entries</p>
            <p class="mt-1.5 mb-0 text-[13px] text-[#585163]">Join any sold-out tier to be automatically allocated released inventory.</p>
          </div>

          <div v-else class="space-y-3">
            <div
              v-for="w in waitlist"
              :key="w.id"
              class="flex flex-wrap items-center justify-between gap-4 rounded-[16px] bg-white p-5 shadow-[0_1px_4px_rgba(25,22,19,0.05)]"
            >
              <div>
                <p class="m-0 text-[15px] font-extrabold text-[#161719]">
                  Queue #{{ w.id }} · Tier #{{ w.tierId }} · {{ w.quantity }} {{ w.quantity > 1 ? 'tickets' : 'ticket' }}
                </p>
                <p class="mt-1 mb-0 text-[13px] text-[#585163]">
                  Joined {{ formatEventDate(w.createdAt) }}
                  <span v-if="w.allocatedOrderId" class="font-bold text-emerald-700">
                    · Auto-allocated Order #{{ w.allocatedOrderId }}
                  </span>
                </p>
              </div>

              <div class="flex items-center gap-2.5">
                <span
                  class="rounded-[4px] px-2.5 py-1 text-[11px] font-extrabold uppercase tracking-[0.04em]"
                  :class="
                    w.status === 'ALLOCATED'
                      ? 'bg-[#ceff58] text-[#161719]'
                      : w.status === 'WAITING'
                        ? 'bg-amber-50 text-amber-800'
                        : 'bg-[#f0efe9] text-[#585163]'
                  "
                >
                  {{ w.status }}
                </span>
                <button
                  v-if="w.status === 'ALLOCATED'"
                  type="button"
                  class="h-9 cursor-pointer rounded-full border-0 bg-[var(--eb-cta)] px-4 text-[13px] font-bold text-white transition hover:bg-[var(--eb-cta-hover)]"
                  @click="activeTab = 'orders'"
                >
                  Complete payment
                </button>
                <button
                  v-if="w.status === 'WAITING'"
                  type="button"
                  class="h-9 cursor-pointer rounded-full border-0 bg-[#f0efe9] px-4 text-[13px] font-semibold text-[#161719] transition hover:bg-[#e5e3da]"
                  @click="handleCancelWaitlist(w.id)"
                >
                  Leave queue
                </button>
              </div>
            </div>
          </div>
        </div>
      </template>
    </div>
  </div>
</template>

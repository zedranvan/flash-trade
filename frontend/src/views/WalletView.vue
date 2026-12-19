<script setup lang="ts">
import { computed, onMounted, onUnmounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import QrcodeVue from 'qrcode.vue'
import { Printer, Refresh, Share, Ticket as TicketIcon, Timer } from '@element-plus/icons-vue'
import BaseBadge from '../components/base/BaseBadge.vue'
import BaseButton from '../components/base/BaseButton.vue'
import BaseEmpty from '../components/base/BaseEmpty.vue'
import BaseTabs from '../components/base/BaseTabs.vue'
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

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const { t, locale } = useI18n()
const isZh = computed(() => locale.value === 'zh')

const transferDialogOpen = ref(false)
const transferring = ref(false)
const transferTargetTicket = ref<Ticket | null>(null)
const transferForm = reactive({ recipient: '', note: '' })

const passDialogOpen = ref(false)
const activePassTicket = ref<Ticket | null>(null)

const initialTab = route.query.tab === 'orders' || route.query.tab === 'waitlist' ? route.query.tab : 'tickets'
const activeTab = ref<'tickets' | 'orders' | 'waitlist'>(initialTab)
const walletTabs = computed(() => [
  { key: 'tickets', label: t('eTicketsTab'), count: tickets.value.length },
  { key: 'orders', label: t('ordersTab'), count: orders.value.length },
  { key: 'waitlist', label: t('waitlistTab'), count: waitlist.value.length },
])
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

function openTransferDialog(ticket: Ticket) {
  transferTargetTicket.value = ticket
  transferForm.recipient = ''
  transferForm.note = ''
  transferDialogOpen.value = true
}

async function submitTransfer() {
  if (!transferTargetTicket.value || !transferForm.recipient.trim()) {
    ElMessage.warning(isZh.value ? '请输入好友的注册邮箱或用户名' : 'Please enter recipient email or username')
    return
  }
  transferring.value = true
  try {
    const res = await ticketApi.transfer(transferTargetTicket.value.id, {
      recipient: transferForm.recipient.trim(),
      note: transferForm.note.trim() || undefined,
    })
    transferDialogOpen.value = false
    ElMessage.success(
      isZh.value
        ? `已成功转赠给 ${res.recipientDisplayName}！旧票码已作废，对方已获新票码 ${res.newTicketCode}`
        : `Transferred to ${res.recipientDisplayName}! Previous code invalidated; new pass ${res.newTicketCode} issued.`
    )
    await loadAll()
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : 'Transfer failed')
  } finally {
    transferring.value = false
  }
}

function openPrintablePass(ticket: Ticket) {
  activePassTicket.value = ticket
  passDialogOpen.value = true
}

function printCurrentPass() {
  window.print()
}

function ticketStatusLabel(status: string): string {
  if (status === 'UNUSED') return t('validEntry')
  if (status === 'VOID') return t('voidRefunded')
  if (status === 'TRANSFERRED') return isZh.value ? '已转赠失效' : 'TRANSFERRED'
  return t('checkedIn')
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
        <div class="mb-7">
          <BaseTabs
            :model-value="activeTab"
            :tabs="walletTabs"
            @update:model-value="activeTab = $event as 'tickets' | 'orders' | 'waitlist'"
          />
        </div>

        <!-- E-Tickets Tab: Perforated Physical Ticket Stub Cards -->
        <div v-if="activeTab === 'tickets'">
          <BaseEmpty
            v-if="!loading && tickets.length === 0"
            :title="t('noTicketsYet')"
            :description="t('noTicketsDesc')"
          />

          <div v-else class="grid gap-6 md:grid-cols-2">
            <div
              v-for="ticket in tickets"
              :key="ticket.id"
              class="relative flex flex-col justify-between overflow-hidden rounded-[16px] bg-surface shadow-[0_3px_14px_rgba(25,22,19,0.06)] sm:flex-row"
            >
              <div class="flex flex-1 flex-col justify-between p-6">
                <div>
                  <div class="flex items-center justify-between gap-2">
                    <span class="text-[11px] font-extrabold uppercase tracking-[0.06em] text-accent">
                      ORDER #{{ ticket.orderId }} · TIER #{{ ticket.tierId }}
                    </span>
                    <BaseBadge
                      :tone="ticket.status === 'UNUSED' ? 'highlight' : ticket.status === 'VOID' ? 'danger' : 'neutral'"
                    >
                      {{ ticketStatusLabel(ticket.status) }}
                    </BaseBadge>
                  </div>

                  <p class="mt-4 mb-0 font-mono text-[18px] font-black tracking-wide text-ink">
                    {{ ticket.ticketCode }}
                  </p>
                  <p class="mt-1.5 mb-0 text-[12px] text-ink-3">
                    {{ t('issuedLabel') }} · {{ formatEventDate(ticket.createdAt) }}
                  </p>
                  <p v-if="ticket.verifiedAt" class="mt-1 mb-0 text-[12px] font-semibold text-success">
                    {{ t('verifiedAtLabel') }} {{ ticket.gateId }} · {{ formatEventDate(ticket.verifiedAt) }}
                  </p>
                </div>

                <div class="mt-5 flex flex-wrap gap-2">
                  <BaseButton variant="ghost" size="sm" @click="copyCode(ticket.ticketCode)">
                    {{ t('copyTicketCode') }}
                  </BaseButton>
                  <BaseButton
                    v-if="ticket.status === 'UNUSED'"
                    variant="secondary"
                    size="sm"
                    @click="openPrintablePass(ticket)"
                  >
                    <Printer class="h-3.5 w-3.5" />
                    {{ isZh ? '打印 / PDF' : 'Print / PDF' }}
                  </BaseButton>
                  <BaseButton
                    v-if="ticket.status === 'UNUSED'"
                    variant="ghost"
                    size="sm"
                    @click="openTransferDialog(ticket)"
                  >
                    <Share class="h-3.5 w-3.5" />
                    {{ isZh ? '转赠好友' : 'Transfer' }}
                  </BaseButton>
                </div>
              </div>

              <!-- Perforated tear line with semicircular punch notches -->
              <div class="relative flex flex-col items-center justify-center border-t border-dashed border-line bg-[#faf9f5] p-6 sm:w-[172px] sm:border-l sm:border-t-0">
                <span class="pointer-events-none hidden h-5 w-5 rounded-full bg-canvas sm:absolute sm:-left-2.5 sm:-top-2.5 sm:block" />
                <span class="pointer-events-none hidden h-5 w-5 rounded-full bg-canvas sm:absolute sm:-bottom-2.5 sm:-left-2.5 sm:block" />
                <div class="rounded-lg bg-surface p-2 shadow-xs">
                  <QrcodeVue :value="ticket.ticketCode" :size="104" foreground="#161719" level="M" />
                </div>
                <span class="mt-2.5 text-[10px] font-bold uppercase tracking-[0.06em] text-ink-3">{{ t('scanAtGate') }}</span>
              </div>
            </div>
          </div>
        </div>

        <!-- Orders Tab -->
        <div v-else-if="activeTab === 'orders'">
          <BaseEmpty
            v-if="!loading && orders.length === 0"
            :title="t('noOrdersYet')"
            :description="t('noOrdersDesc')"
          />

          <div v-else class="space-y-4">
            <div
              v-for="o in orders"
              :key="o.id"
              class="flex flex-col justify-between gap-4 rounded-[16px] bg-surface p-5 shadow-[0_1px_4px_rgba(25,22,19,0.05)] sm:flex-row sm:items-center sm:px-6"
            >
              <div class="space-y-1.5">
                <div class="flex flex-wrap items-center gap-2.5">
                  <span class="text-[16px] font-extrabold text-ink">Order #{{ o.id }}</span>
                  <span
                    class="rounded-[4px] px-2 py-0.5 text-[11px] font-extrabold uppercase tracking-[0.04em]"
                    :class="orderBadgeClass(o.status)"
                  >
                    {{ o.status }}
                  </span>
                  <span
                    v-if="o.status === 'CREATED'"
                    class="inline-flex items-center gap-1 rounded-full bg-[#fff2ee] px-2.5 py-0.5 text-[12px] font-bold text-brand"
                  >
                    <Timer class="h-3.5 w-3.5" />
                    {{ t('expiresIn') }} {{ countdownText(o.expireAt) }}
                  </span>
                </div>
                <p class="m-0 text-[13px] text-ink-3">
                  Tier #{{ o.tierId }} · {{ o.quantity }} {{ o.quantity > 1 ? 'tickets' : 'ticket' }} · {{ formatEventDate(o.createdAt) }}
                  <span v-if="o.discountCents"> · -{{ formatMoney(o.discountCents) }}</span>
                  <span v-if="o.currency && o.currency !== 'USD'">
                    · 1 USD = {{ o.fxRate }} {{ o.currency }} ({{ formatMoney(o.totalCents) }})
                  </span>
                </p>
              </div>

              <div class="flex flex-wrap items-center gap-3">
                <span class="text-[19px] font-extrabold text-ink">{{ formatOrderPayAmount(o) }}</span>
                <template v-if="o.status === 'CREATED'">
                  <BaseButton variant="primary" size="sm" @click="router.push(`/checkout/${o.id}`)">
                    {{ t('payNow') }}
                  </BaseButton>
                  <BaseButton variant="ghost" size="sm" @click="handleCancelOrder(o.id)">
                    {{ t('cancelBtn') }}
                  </BaseButton>
                </template>
                <BaseButton
                  v-else-if="o.status === 'PAID'"
                  variant="ghost"
                  size="sm"
                  @click="handleRefundOrder(o.id)"
                >
                  {{ t('requestRefund') }}
                </BaseButton>
                <BaseButton
                  v-else
                  variant="secondary"
                  size="sm"
                  @click="router.push('/')"
                >
                  {{ t('exploreEvents') }}
                </BaseButton>
              </div>
            </div>
          </div>
        </div>

        <!-- Waitlist Tab -->
        <div v-else>
          <BaseEmpty
            v-if="!loading && waitlist.length === 0"
            :title="t('noWaitlistYet')"
            :description="t('noWaitlistDesc')"
          />

          <div v-else class="space-y-3">
            <div
              v-for="w in waitlist"
              :key="w.id"
              class="flex flex-wrap items-center justify-between gap-4 rounded-[16px] bg-surface p-5 shadow-[0_1px_4px_rgba(25,22,19,0.05)]"
            >
              <div>
                <p class="m-0 text-[15px] font-extrabold text-ink">
                  Queue #{{ w.id }} · Tier #{{ w.tierId }} · {{ w.quantity }} {{ w.quantity > 1 ? 'tickets' : 'ticket' }}
                </p>
                <p class="mt-1 mb-0 text-[13px] text-ink-3">
                  {{ t('joinedLabel') }} · {{ formatEventDate(w.createdAt) }}
                  <span v-if="w.allocatedOrderId" class="font-bold text-success">
                    · Order #{{ w.allocatedOrderId }}
                  </span>
                </p>
              </div>

              <div class="flex items-center gap-2.5">
                <BaseBadge
                  :tone="w.status === 'ALLOCATED' ? 'highlight' : w.status === 'WAITING' ? 'brand' : 'neutral'"
                >
                  {{ w.status }}
                </BaseBadge>
                <BaseButton
                  v-if="w.status === 'ALLOCATED'"
                  variant="primary"
                  size="sm"
                  @click="activeTab = 'orders'"
                >
                  {{ t('completePayment') }}
                </BaseButton>
                <BaseButton
                  v-if="w.status === 'WAITING'"
                  variant="ghost"
                  size="sm"
                  @click="handleCancelWaitlist(w.id)"
                >
                  {{ t('leaveQueue') }}
                </BaseButton>
              </div>
            </div>
          </div>
        </div>
      </template>
    </div>

    <!-- Transfer E-Ticket Dialog -->
    <el-dialog
      v-model="transferDialogOpen"
      :title="isZh ? '安全转赠电子票' : 'Transfer E-Ticket'"
      width="440px"
      align-center
    >
      <div v-if="transferTargetTicket" class="space-y-4">
        <p class="m-0 rounded-[10px] bg-[#faf9f5] p-3 text-[13px] leading-relaxed text-[#585163]">
          {{
            isZh
              ? `正在转赠票码 ${transferTargetTicket.ticketCode}。转赠成功后，你手上的旧票码会立即作废失效，系统将为好友签发一张全新的专属二维码票根。`
              : `Transferring ${transferTargetTicket.ticketCode}. Your existing QR code will be immediately invalidated and a brand-new code issued to the recipient.`
          }}
        </p>

        <div>
          <label class="mb-1.5 block text-[12px] font-bold text-[#39364f]">
            {{ isZh ? '好友的注册邮箱或用户名' : 'Recipient Email or Username' }}
          </label>
          <input
            v-model="transferForm.recipient"
            type="text"
            :placeholder="isZh ? '例如 alice 或 friend@example.com' : 'e.g. alice or friend@example.com'"
            class="h-11 w-full rounded-[10px] border border-[#dbdae3] bg-white px-3.5 text-[14px] text-[#161719] outline-none focus:border-[#161719]"
          />
        </div>

        <div>
          <label class="mb-1.5 block text-[12px] font-bold text-[#39364f]">
            {{ isZh ? '给好友的留言（选填）' : 'Gift note (optional)' }}
          </label>
          <input
            v-model="transferForm.note"
            type="text"
            maxlength="240"
            :placeholder="isZh ? '现场见！' : 'See you at the show!'"
            class="h-11 w-full rounded-[10px] border border-[#dbdae3] bg-white px-3.5 text-[14px] text-[#161719] outline-none focus:border-[#161719]"
          />
        </div>
      </div>

      <template #footer>
        <div class="flex justify-end gap-2">
          <BaseButton variant="ghost" @click="transferDialogOpen = false">
            {{ isZh ? '取消' : 'Cancel' }}
          </BaseButton>
          <BaseButton :loading="transferring" @click="submitTransfer">
            {{ isZh ? '确认转赠并作废原票' : 'Confirm transfer' }}
          </BaseButton>
        </div>
      </template>
    </el-dialog>

    <!-- Official Printable / Save-as-PDF E-Ticket Pass -->
    <el-dialog
      v-model="passDialogOpen"
      :title="isZh ? '官方电子票凭证（支持导出 PDF / 打印）' : 'Official E-Ticket Pass (Print / Save PDF)'"
      width="500px"
      align-center
    >
      <div
        v-if="activePassTicket"
        id="printable-ticket-pass"
        class="rounded-[16px] border-2 border-dashed border-[#161719]/20 bg-[#faf9f5] p-6 text-center"
      >
        <p class="m-0 text-[18px] font-black tracking-[-0.04em] text-[#ff5010]">flashtrade</p>
        <p class="mt-1 mb-0 text-[11px] font-extrabold uppercase tracking-[0.12em] text-[#6f7287]">
          OFFICIAL ADMISSION PASS · VALID FOR ONE ENTRY
        </p>

        <div class="my-5 inline-block rounded-[14px] bg-white p-4 shadow-xs">
          <QrcodeVue :value="activePassTicket.ticketCode" :size="184" foreground="#161719" level="H" />
        </div>

        <p class="m-0 font-mono text-[24px] font-black tracking-wider text-[#161719]">
          {{ activePassTicket.ticketCode }}
        </p>

        <div class="mt-4 grid grid-cols-2 gap-3 rounded-[12px] bg-white p-3.5 text-left text-[12px]">
          <div>
            <span class="block text-[#6f7287]">ORDER / TIER</span>
            <strong class="text-[#161719]">#{{ activePassTicket.orderId }} · TIER #{{ activePassTicket.tierId }}</strong>
          </div>
          <div>
            <span class="block text-[#6f7287]">HOLDER</span>
            <strong class="text-[#161719]">{{ auth.user?.displayName || auth.user?.username }}</strong>
          </div>
          <div class="col-span-2">
            <span class="block text-[#6f7287]">ISSUED AT</span>
            <strong class="text-[#161719]">{{ formatEventDate(activePassTicket.createdAt) }}</strong>
          </div>
        </div>

        <p class="mt-4 mb-0 text-[11px] text-[#6f7287]">
          {{ isZh ? '请在入场闸机处出示此二维码。票码核销或转赠后即刻失效。' : 'Present this QR code at the venue gate. Valid for single check-in only.' }}
        </p>
      </div>

      <template #footer>
        <div class="flex justify-end gap-2 print:hidden">
          <BaseButton variant="ghost" @click="passDialogOpen = false">
            {{ isZh ? '关闭' : 'Close' }}
          </BaseButton>
          <BaseButton @click="printCurrentPass">
            <Printer class="h-4 w-4" />
            {{ isZh ? '打印 / 另存为 PDF' : 'Print / Save as PDF' }}
          </BaseButton>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<style>
@media print {
  body * {
    visibility: hidden;
  }
  #printable-ticket-pass,
  #printable-ticket-pass * {
    visibility: visible;
  }
  #printable-ticket-pass {
    position: fixed;
    left: 50%;
    top: 40px;
    transform: translateX(-50%);
    width: 420px;
    box-shadow: none !important;
  }
}
</style>

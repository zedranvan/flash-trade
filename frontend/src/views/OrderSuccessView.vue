<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import QrcodeVue from 'qrcode.vue'
import { checkoutApi, formatOrderPayAmount, paymentGatewayApi, ticketApi } from '../api/client'
import { useI18n } from '../stores/i18n'
import BaseBadge from '../components/base/BaseBadge.vue'
import BaseButton from '../components/base/BaseButton.vue'
import BaseCard from '../components/base/BaseCard.vue'
import type { Order, Ticket } from '../types'

const route = useRoute()
const router = useRouter()
const { locale } = useI18n()
const isZh = computed(() => locale.value === 'zh')

const loading = ref(true)
const order = ref<Order | null>(null)
const tickets = ref<Ticket[]>([])
let pollTimer: number | undefined
let pollAttempts = 0

async function fetchStatus(orderId: number) {
  const [detailRes, tList] = await Promise.all([
    checkoutApi.getDetail(orderId),
    ticketApi.listByOrder(orderId),
  ])
  order.value = detailRes.order
  tickets.value = tList
  if (detailRes.order.status === 'CREATED' && pollAttempts < 8) {
    pollAttempts += 1
    pollTimer = window.setTimeout(() => fetchStatus(orderId), 1500)
  }
}

onMounted(async () => {
  const orderId = Number(route.params.id)
  if (!orderId) return
  const sessionId = typeof route.query.session_id === 'string' ? route.query.session_id : ''
  try {
    if (sessionId) {
      await paymentGatewayApi.confirmStripeSession(orderId, sessionId).catch(() => null)
    }
    await fetchStatus(orderId)
  } finally {
    loading.value = false
  }
})

onUnmounted(() => {
  if (pollTimer) window.clearTimeout(pollTimer)
})
</script>

<template>
  <div class="min-h-[calc(100vh-68px)] bg-canvas py-12">
    <div class="eb-container max-w-[760px]">
      <BaseCard v-if="!loading && order" class="text-center">
        <BaseBadge :tone="order.status === 'PAID' ? 'highlight' : 'brand'">
          {{
            order.status === 'PAID'
              ? (isZh ? '支付成功 · 已出票' : 'PAYMENT CONFIRMED')
              : (isZh ? '等待网关回调确认中...' : 'CONFIRMING PAYMENT...')
          }}
        </BaseBadge>
        <h1 class="mt-3 mb-2 text-[28px] font-extrabold tracking-[-0.02em] text-ink">
          {{
            order.status === 'PAID'
              ? (isZh ? '你的电子票已准备就绪' : 'Your e-tickets are ready!')
              : (isZh ? '正在同步支付网关出票結果' : 'Syncing payment confirmation')
          }}
        </h1>
        <p class="m-0 text-[14px] text-ink-3">
          {{ isZh ? `订单 #${order.id} · 实付 ${formatOrderPayAmount(order)}` : `Order #${order.id} · Paid ${formatOrderPayAmount(order)}` }}
        </p>

        <div class="mt-7 grid gap-4 text-left sm:grid-cols-2">
          <div
            v-for="tk in tickets"
            :key="tk.id"
            class="flex items-center justify-between gap-3 rounded-[14px] border border-line bg-canvas p-4"
          >
            <div>
              <p class="m-0 text-[11px] font-extrabold uppercase tracking-[0.06em] text-accent">
                TIER #{{ tk.tierId }}
              </p>
              <p class="mt-1 mb-0 font-mono text-[15px] font-black text-ink">{{ tk.ticketCode }}</p>
            </div>
            <div class="rounded-lg bg-surface p-1.5">
              <QrcodeVue :value="tk.ticketCode" :size="68" foreground="#161719" level="M" />
            </div>
          </div>
        </div>

        <div class="mt-8 flex flex-wrap justify-center gap-3">
          <BaseButton size="lg" @click="router.push('/wallet')">
            {{ isZh ? '前往电子票夹' : 'Open my E-Ticket Wallet' }}
          </BaseButton>
          <BaseButton variant="secondary" size="lg" @click="router.push('/')">
            {{ isZh ? '继续逛活动' : 'Browse more events' }}
          </BaseButton>
        </div>
      </BaseCard>
    </div>
  </div>
</template>

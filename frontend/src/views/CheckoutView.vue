<script setup lang="ts">
import { computed, onMounted, onUnmounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Timer } from '@element-plus/icons-vue'
import { checkoutApi, formatMoney, formatOrderPayAmount, paymentGatewayApi } from '../api/client'
import { useI18n } from '../stores/i18n'
import BaseBadge from '../components/base/BaseBadge.vue'
import BaseButton from '../components/base/BaseButton.vue'
import BaseCard from '../components/base/BaseCard.vue'
import type { OrderCheckoutDetail, PaymentChannelInfo } from '../types'

const route = useRoute()
const router = useRouter()
const { locale } = useI18n()
const isZh = computed(() => locale.value === 'zh')

const loading = ref(true)
const paying = ref(false)
const detail = ref<OrderCheckoutDetail | null>(null)
const channels = ref<PaymentChannelInfo[]>([])
const selectedChannel = ref('MOCK')
const remainingSec = ref(0)
const buyerForm = reactive({ buyerName: '', buyerEmail: '' })

let timer: number | undefined

const countdownLabel = computed(() => {
  const m = String(Math.floor(remainingSec.value / 60)).padStart(2, '0')
  const s = String(remainingSec.value % 60).padStart(2, '0')
  return `${m}:${s}`
})

async function loadDetail() {
  const orderId = Number(route.params.id)
  if (!orderId) return
  loading.value = true
  try {
    const [res, chList] = await Promise.all([
      checkoutApi.getDetail(orderId),
      paymentGatewayApi.listChannels().catch(() => [] as PaymentChannelInfo[]),
    ])
    detail.value = res
    channels.value = chList
    const stripe = chList.find((c) => c.channelCode === 'STRIPE' && c.enabled)
    const alipay = chList.find((c) => c.channelCode === 'ALIPAY_SANDBOX' && c.enabled)
    selectedChannel.value = stripe ? 'STRIPE' : alipay ? 'ALIPAY_SANDBOX' : 'MOCK'
    remainingSec.value = res.remainingSeconds
    buyerForm.buyerName = res.buyerName || ''
    buyerForm.buyerEmail = res.buyerEmail || ''
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : 'Failed to load checkout order')
  } finally {
    loading.value = false
  }
}

async function handleConfirmPayment() {
  if (!detail.value) return
  paying.value = true
  try {
    if (buyerForm.buyerName.trim() || buyerForm.buyerEmail.trim()) {
      await checkoutApi.updateBuyer(detail.value.order.id, {
        buyerName: buyerForm.buyerName.trim(),
        buyerEmail: buyerForm.buyerEmail.trim(),
      })
    }
    const session = await paymentGatewayApi.createSession({
      orderId: detail.value.order.id,
      channel: selectedChannel.value,
      returnUrl: `${window.location.origin}/orders/${detail.value.order.id}/success`,
    })
    if (session.mode === 'REDIRECT' && session.paymentUrl) {
      window.location.href = session.paymentUrl
      return
    }
    ElMessage.success(isZh.value ? '支付成功，电子票已签发！' : 'Payment confirmed! E-tickets issued.')
    router.replace(`/orders/${detail.value.order.id}/success`)
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : 'Payment failed')
  } finally {
    paying.value = false
  }
}

onMounted(() => {
  loadDetail()
  timer = window.setInterval(() => {
    if (remainingSec.value > 0) {
      remainingSec.value -= 1
    }
  }, 1000)
})

onUnmounted(() => {
  if (timer) window.clearInterval(timer)
})
</script>

<template>
  <div class="min-h-[calc(100vh-68px)] bg-canvas py-10">
    <div class="eb-container max-w-[960px]">
      <div v-if="loading" class="py-20 text-center text-[14px] text-ink-3">
        {{ isZh ? '正在加载结账单...' : 'Loading checkout...' }}
      </div>

      <template v-else-if="detail">
        <!-- Countdown Header -->
        <div class="mb-6 flex flex-wrap items-center justify-between gap-4">
          <div>
            <p class="m-0 text-[12px] font-extrabold uppercase tracking-[0.08em] text-brand">
              {{ isZh ? '安全结账台' : 'SECURE CHECKOUT' }}
            </p>
            <h1 class="mt-1 mb-0 text-[28px] font-extrabold tracking-[-0.02em] text-ink">
              {{ isZh ? `订单 #${detail.order.id}` : `Order #${detail.order.id}` }}
            </h1>
          </div>
          <div class="flex items-center gap-2.5">
            <BaseBadge :tone="detail.order.status === 'CREATED' ? 'brand' : detail.order.status === 'PAID' ? 'highlight' : 'danger'">
              {{ detail.order.status }}
            </BaseBadge>
            <span
              v-if="detail.order.status === 'CREATED'"
              class="inline-flex items-center gap-1.5 rounded-full bg-[#fff2ee] px-3.5 py-1.5 text-[13px] font-extrabold text-brand tabular-nums"
            >
              <Timer class="h-4 w-4" />
              {{ isZh ? '锁票剩余' : 'Time left' }} {{ countdownLabel }}
            </span>
          </div>
        </div>

        <div class="grid gap-6 lg:grid-cols-12">
          <!-- Left: Buyer & Attendee Contact Form -->
          <div class="space-y-5 lg:col-span-7">
            <BaseCard>
              <h2 class="m-0 text-[17px] font-extrabold text-ink">
                {{ isZh ? '购票人与入场人信息' : 'Contact & Attendee Information' }}
              </h2>
              <p class="mt-1 mb-5 text-[13px] text-ink-3">
                {{ isZh ? '用于电子票凭证登记与订单回执确认。' : 'Used for e-ticket registration and order confirmation.' }}
              </p>

              <div class="grid gap-3.5">
                <div>
                  <label class="mb-1.5 block text-[12px] font-bold text-ink-2">
                    {{ isZh ? '姓名' : 'Full name' }}
                  </label>
                  <input
                    v-model="buyerForm.buyerName"
                    type="text"
                    :placeholder="isZh ? '请输入持票人姓名' : 'Enter attendee name'"
                    class="h-11 w-full rounded-[10px] border border-line bg-surface px-3.5 text-[14px] text-ink outline-none focus:border-ink"
                  />
                </div>
                <div>
                  <label class="mb-1.5 block text-[12px] font-bold text-ink-2">
                    {{ isZh ? '接收邮箱' : 'Email address' }}
                  </label>
                  <input
                    v-model="buyerForm.buyerEmail"
                    type="email"
                    placeholder="name@example.com"
                    class="h-11 w-full rounded-[10px] border border-line bg-surface px-3.5 text-[14px] text-ink outline-none focus:border-ink"
                  />
                </div>
              </div>
            </BaseCard>

            <!-- Payment Channel Selector (Plugin Router) -->
            <BaseCard v-if="channels.length > 0 && detail.order.status === 'CREATED'">
              <h2 class="m-0 text-[16px] font-extrabold text-ink">
                {{ isZh ? '选择支付渠道' : 'Payment Method' }}
              </h2>
              <div class="mt-3.5 space-y-2.5">
                <button
                  v-for="ch in channels"
                  :key="ch.channelCode"
                  type="button"
                  :disabled="!ch.enabled"
                  class="flex w-full cursor-pointer items-center justify-between rounded-[10px] border p-3.5 text-left transition disabled:cursor-not-allowed disabled:opacity-55"
                  :class="
                    selectedChannel === ch.channelCode
                      ? 'border-brand bg-[#fff9f7] ring-1 ring-brand/25'
                      : 'border-line bg-surface hover:bg-canvas'
                  "
                  @click="selectedChannel = ch.channelCode"
                >
                  <div>
                    <p class="m-0 text-[14px] font-bold text-ink">{{ ch.displayName }}</p>
                    <p class="mt-0.5 mb-0 text-[12px] text-ink-3">{{ ch.hint }}</p>
                  </div>
                  <BaseBadge :tone="ch.enabled ? 'highlight' : 'neutral'">
                    {{ ch.enabled ? (isZh ? '可用' : 'READY') : (isZh ? '待配密钥' : 'CONFIG') }}
                  </BaseBadge>
                </button>
              </div>
            </BaseCard>

            <div class="flex flex-wrap items-center gap-3">
              <BaseButton
                v-if="detail.order.status === 'CREATED' && remainingSec > 0"
                size="lg"
                :disabled="paying"
                @click="handleConfirmPayment"
              >
                {{ paying ? (isZh ? '支付确认中...' : 'Confirming...') : (isZh ? '确认支付并出票' : 'Confirm & Pay Now') }}
              </BaseButton>
              <BaseButton
                v-else-if="detail.order.status === 'PAID'"
                size="lg"
                @click="router.push(`/orders/${detail.order.id}/success`)"
              >
                {{ isZh ? '查看已签发电子票' : 'View issued tickets' }}
              </BaseButton>
              <BaseButton variant="secondary" size="lg" @click="router.push('/wallet?tab=orders')">
                {{ isZh ? '稍后支付（前往订单列表）' : 'Pay later (Orders)' }}
              </BaseButton>
            </div>
          </div>

          <!-- Right: Order Summary & Fee Breakdown -->
          <div class="lg:col-span-5">
            <BaseCard>
              <h2 class="m-0 text-[16px] font-extrabold text-ink">
                {{ isZh ? '费用明细' : 'Order Summary' }}
              </h2>

              <div class="mt-4 space-y-2.5 border-b border-line pb-4 text-[13px]">
                <div
                  v-for="item in detail.items"
                  :key="item.id"
                  class="flex items-center justify-between text-ink-2"
                >
                  <span>Tier #{{ item.tierId }} × {{ item.quantity }}</span>
                  <span class="font-semibold tabular-nums">{{ formatMoney(item.unitPriceCents * item.quantity) }}</span>
                </div>
              </div>

              <div class="mt-4 space-y-2 text-[13px] text-ink-3">
                <div class="flex justify-between">
                  <span>{{ isZh ? '票面小计' : 'Subtotal' }}</span>
                  <span class="tabular-nums text-ink">{{ formatMoney(detail.subtotalCents) }}</span>
                </div>
                <div class="flex justify-between">
                  <span>{{ isZh ? '平台服务费 (6%)' : 'Service fee (6%)' }}</span>
                  <span class="tabular-nums text-ink">{{ formatMoney(detail.serviceFeeCents) }}</span>
                </div>
                <div v-if="(detail.order.discountCents ?? 0) > 0" class="flex justify-between text-success">
                  <span>{{ isZh ? '优惠码抵扣' : 'Promo discount' }}</span>
                  <span class="tabular-nums">-{{ formatMoney(detail.order.discountCents) }}</span>
                </div>
              </div>

              <div class="mt-4 flex items-baseline justify-between border-t border-line pt-4">
                <span class="text-[14px] font-bold text-ink">{{ isZh ? '实付总额' : 'Total due' }}</span>
                <div class="text-right">
                  <div class="text-[22px] font-extrabold text-brand tabular-nums">
                    {{ formatOrderPayAmount(detail.order) }}
                  </div>
                  <div v-if="detail.order.currency && detail.order.currency !== 'USD'" class="text-[11px] text-ink-3">
                    1 USD = {{ detail.order.fxRate }} {{ detail.order.currency }} ({{ formatMoney(detail.order.totalCents) }})
                  </div>
                </div>
              </div>
            </BaseCard>
          </div>
        </div>
      </template>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { eventApi } from '../api/client'
import { useAuthStore } from '../stores/auth'
import { useCurrencyStore } from '../stores/currency'
import { useI18n } from '../stores/i18n'
import BaseButton from './base/BaseButton.vue'
import type { EventSeat, TicketTier } from '../types'

const props = defineProps<{
  eventId: number
  seats: EventSeat[]
  tiers: TicketTier[]
  promoCode?: string
}>()

const emit = defineEmits<{
  (e: 'refresh'): void
}>()

const router = useRouter()
const auth = useAuthStore()
const currencyStore = useCurrencyStore()
const { locale } = useI18n()
const isZh = computed(() => locale.value === 'zh')

const selectedIds = ref<number[]>([])
const submitting = ref(false)

const tierPriceMap = computed(() => {
  const m = new Map<number, TicketTier>()
  for (const t of props.tiers) {
    m.set(t.id, t)
  }
  return m
})

const groupedRows = computed(() => {
  const map = new Map<string, EventSeat[]>()
  for (const s of props.seats) {
    const arr = map.get(s.rowLabel) || []
    arr.push(s)
    map.set(s.rowLabel, arr)
  }
  return Array.from(map.entries()).map(([rowLabel, items]) => ({
    rowLabel,
    sectionName: items[0]?.sectionName || '',
    seats: items.sort((a, b) => a.seatNumber - b.seatNumber),
  }))
})

const selectedSeats = computed(() =>
  props.seats.filter((s) => selectedIds.value.includes(s.id))
)

const selectedSubtotalCents = computed(() =>
  selectedSeats.value.reduce((sum, s) => sum + (tierPriceMap.value.get(s.tierId)?.priceCents ?? 0), 0)
)

const availableCount = computed(() => props.seats.filter((s) => s.status === 'AVAILABLE').length)

function toggleSeat(seat: EventSeat) {
  if (seat.status !== 'AVAILABLE') return
  if (selectedIds.value.includes(seat.id)) {
    selectedIds.value = selectedIds.value.filter((id) => id !== seat.id)
    return
  }
  if (selectedIds.value.length >= 6) {
    ElMessage.warning(isZh.value ? '单笔订单最多选择 6 个座位' : 'Maximum 6 seats per order')
    return
  }
  selectedIds.value = [...selectedIds.value, seat.id]
}

function seatButtonClass(seat: EventSeat): string {
  if (selectedIds.value.includes(seat.id)) {
    return 'border-[#d1410c] bg-[#d1410c] text-white shadow-xs scale-[1.04]'
  }
  if (seat.status === 'SOLD') {
    return 'cursor-not-allowed border-[#e2ded5] bg-[#e5e3dc] text-[#9b988f]'
  }
  if (seat.status === 'LOCKED') {
    return 'cursor-not-allowed border-amber-300 bg-amber-100/80 text-amber-800'
  }
  const isVip = seat.sectionName.toLowerCase().includes('vip')
  return isVip
    ? 'cursor-pointer border-amber-400 bg-[#fffcf2] text-[#161719] hover:border-[#d1410c] hover:bg-[#fff2ee]'
    : 'cursor-pointer border-[#c9c6bc] bg-white text-[#161719] hover:border-[#161719] hover:bg-[#f5f5f0]'
}

async function handleHoldSeats() {
  if (!auth.isLoggedIn) {
    auth.openAuthDialog()
    return
  }
  if (!selectedIds.value.length) return
  submitting.value = true
  try {
    const idemKey = `seat-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`
    const detail = await eventApi.checkoutSeats(props.eventId, {
      seatIds: selectedIds.value,
      promoCode: props.promoCode?.trim() || undefined,
      currency: currencyStore.activeCurrency,
      idempotencyKey: idemKey,
      buyerName: auth.user?.displayName || auth.user?.username || undefined,
      buyerEmail: auth.user?.email || undefined,
    })
    ElMessage.success(
      isZh.value
        ? `已为你锁定 ${selectedSeats.value.map((s) => s.seatLabel).join(', ')}（保留 15 分钟）`
        : `Locked seats ${selectedSeats.value.map((s) => s.seatLabel).join(', ')} for 15 minutes`
    )
    router.push(`/checkout/${detail.order.id}`)
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : 'Seat lock conflict')
    selectedIds.value = []
    emit('refresh')
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <section v-if="seats.length" class="mt-9 border-t border-line pt-9">
    <div class="flex flex-wrap items-end justify-between gap-3">
      <div>
        <h2 class="m-0 text-[20px] font-extrabold tracking-[-0.015em] text-ink">
          {{ isZh ? '场馆可视化选座' : 'Interactive Venue Seat Map' }}
        </h2>
        <p class="mt-1 mb-0 text-[13px] text-[#6f7287]">
          {{
            isZh
              ? `点击任意空闲座位（剩余 ${availableCount}/${seats.length} 座），支持行锁防并发撞座与 15 分钟锁座结账。`
              : `Click any available seat (${availableCount}/${seats.length} left). Selected seats are atomically held for 15 minutes.`
          }}
        </p>
      </div>

      <!-- Legend -->
      <div class="flex flex-wrap items-center gap-3 text-[11px] font-bold text-[#585163]">
        <span class="inline-flex items-center gap-1.5">
          <span class="h-3.5 w-3.5 rounded-[4px] border border-amber-400 bg-[#fffcf2]" />
          {{ isZh ? 'VIP 前排' : 'VIP Front' }}
        </span>
        <span class="inline-flex items-center gap-1.5">
          <span class="h-3.5 w-3.5 rounded-[4px] border border-[#c9c6bc] bg-white" />
          {{ isZh ? '普通可选' : 'Available' }}
        </span>
        <span class="inline-flex items-center gap-1.5">
          <span class="h-3.5 w-3.5 rounded-[4px] bg-[#d1410c]" />
          {{ isZh ? '已选' : 'Selected' }}
        </span>
        <span class="inline-flex items-center gap-1.5">
          <span class="h-3.5 w-3.5 rounded-[4px] border border-amber-300 bg-amber-100" />
          {{ isZh ? '锁定中' : 'Held' }}
        </span>
        <span class="inline-flex items-center gap-1.5">
          <span class="h-3.5 w-3.5 rounded-[4px] bg-[#e5e3dc]" />
          {{ isZh ? '已售' : 'Sold' }}
        </span>
      </div>
    </div>

    <!-- Stage & Seat Grid -->
    <div class="mt-5 overflow-x-auto rounded-[16px] border border-[#e2ded5] bg-[#faf9f5] p-5">
      <div class="mx-auto mb-6 max-w-[440px] rounded-b-[40px] bg-[#161719] py-2 text-center text-[11px] font-extrabold tracking-[0.2em] text-white/90">
        {{ isZh ? 'STAGE · 舞台方向' : 'STAGE · FRONT' }}
      </div>

      <div class="mx-auto max-w-[520px] space-y-2.5">
        <div
          v-for="row in groupedRows"
          :key="row.rowLabel"
          class="flex items-center gap-2.5"
        >
          <span class="w-6 shrink-0 text-center font-mono text-[12px] font-extrabold text-[#6f7287]">
            {{ row.rowLabel }}
          </span>
          <div class="grid flex-1 grid-cols-8 gap-2">
            <button
              v-for="seat in row.seats"
              :key="seat.id"
              type="button"
              :disabled="seat.status !== 'AVAILABLE'"
              :title="`${seat.seatLabel} · ${seat.sectionName} · ${currencyStore.formatUsdCents(tierPriceMap.get(seat.tierId)?.priceCents ?? 0)} (${seat.status})`"
              class="flex h-9 items-center justify-center rounded-[7px] border font-mono text-[11px] font-bold transition"
              :class="seatButtonClass(seat)"
              @click="toggleSeat(seat)"
            >
              {{ seat.seatNumber }}
            </button>
          </div>
          <span class="hidden w-16 shrink-0 text-right text-[10px] font-bold text-[#6f7287] sm:inline">
            {{ row.sectionName === 'VIP Front' ? 'VIP' : 'STD' }}
          </span>
        </div>
      </div>

      <!-- Selection Action Bar -->
      <div
        v-if="selectedSeats.length"
        class="mt-6 flex flex-wrap items-center justify-between gap-3 rounded-[12px] border border-[#d1410c]/25 bg-white px-4 py-3"
      >
        <div>
          <p class="m-0 text-[12px] font-bold text-[#585163]">
            {{ isZh ? '已选座位：' : 'Selected seats: ' }}
            <span class="font-mono text-[#161719]">
              {{ selectedSeats.map((s) => s.seatLabel).join(', ') }}
            </span>
          </p>
          <p class="mt-0.5 mb-0 text-[14px] font-extrabold text-[#d1410c]">
            {{ isZh ? '票面小计 ' : 'Subtotal ' }}{{ currencyStore.formatUsdCents(selectedSubtotalCents) }}
            <span class="text-[11px] font-medium text-[#6f7287]">
              ({{ isZh ? '含结账页 6% 平台服务费' : '+ 6% service fee at checkout' }})
            </span>
          </p>
        </div>

        <div class="flex items-center gap-2">
          <BaseButton variant="ghost" size="sm" @click="selectedIds = []">
            {{ isZh ? '清空' : 'Clear' }}
          </BaseButton>
          <BaseButton :loading="submitting" @click="handleHoldSeats">
            {{ isZh ? `锁定 ${selectedSeats.length} 座并去结账` : `Lock ${selectedSeats.length} Seat(s) & Checkout` }}
          </BaseButton>
        </div>
      </div>
    </div>
  </section>
</template>

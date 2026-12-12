<script setup lang="ts">
import { useCurrencyStore } from '../../stores/currency'

defineProps<{
  usdCents: number
  strikeUsdCents?: number
}>()

const currency = useCurrencyStore()
</script>

<template>
  <span class="inline-flex items-baseline gap-1.5 tabular-nums">
    <span class="font-bold text-ink">{{ currency.formatUsdCents(usdCents) }}</span>
    <span v-if="strikeUsdCents && strikeUsdCents > usdCents" class="text-[12px] text-ink-3 line-through">
      {{ currency.formatUsdCents(strikeUsdCents) }}
    </span>
  </span>
</template>

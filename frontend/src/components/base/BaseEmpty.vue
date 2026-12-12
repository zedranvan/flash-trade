<script setup lang="ts">
defineProps<{
  title: string
  description?: string
}>()
</script>

<template>
  <div class="rounded-[16px] bg-surface px-6 py-14 text-center shadow-[0_1px_3px_rgba(25,22,19,0.04)]">
    <p class="m-0 text-[15px] font-bold text-ink">{{ title }}</p>
    <p v-if="description" class="mt-1.5 mb-0 text-[13px] text-ink-3">{{ description }}</p>
    <div v-if="$slots.action" class="mt-5">
      <slot name="action" />
    </div>
  </div>
</template>

<script setup lang="ts">
withDefaults(
  defineProps<{
    tone?: 'highlight' | 'neutral' | 'danger' | 'success' | 'brand'
  }>(),
  {
    tone: 'neutral',
  }
)
</script>

<template>
  <span
    class="inline-flex items-center rounded-[6px] px-2 py-0.5 text-[11px] font-extrabold uppercase tracking-[0.04em]"
    :class="
      tone === 'highlight'
        ? 'bg-highlight text-ink'
        : tone === 'danger'
          ? 'bg-red-50 text-danger'
          : tone === 'success'
            ? 'bg-emerald-50 text-success'
            : tone === 'brand'
              ? 'bg-[#fff2ee] text-brand'
              : 'bg-sunken text-ink-2'
    "
  >
    <slot />
  </span>
</template>

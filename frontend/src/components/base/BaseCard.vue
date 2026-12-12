<script setup lang="ts">
withDefaults(
  defineProps<{
    padded?: boolean
  }>(),
  {
    padded: true,
  }
)
</script>

<template>
  <div
    class="rounded-[16px] bg-surface shadow-[0_1px_3px_rgba(25,22,19,0.06)]"
    :class="padded ? 'p-6' : ''"
  >
    <slot />
  </div>
</template>

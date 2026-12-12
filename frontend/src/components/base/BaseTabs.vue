<script setup lang="ts">
export interface TabItem {
  key: string
  label: string
  count?: number
}

defineProps<{
  modelValue: string
  tabs: TabItem[]
}>()

defineEmits<{
  (e: 'update:modelValue', value: string): void
}>()
</script>

<template>
  <div class="inline-flex flex-wrap items-center gap-6 border-b border-line pr-2">
    <button
      v-for="tab in tabs"
      :key="tab.key"
      type="button"
      class="-mb-px cursor-pointer border-0 border-b-2 bg-transparent px-0.5 pb-3 text-[14px] font-bold transition"
      :class="
        modelValue === tab.key
          ? 'border-brand text-ink'
          : 'border-transparent text-ink-3 hover:text-ink'
      "
      @click="$emit('update:modelValue', tab.key)"
    >
      {{ tab.label }}<template v-if="typeof tab.count === 'number'"> ({{ tab.count }})</template>
    </button>
  </div>
</template>

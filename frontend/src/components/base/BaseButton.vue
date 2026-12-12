<script setup lang="ts">
withDefaults(
  defineProps<{
    variant?: 'primary' | 'secondary' | 'ghost' | 'danger'
    size?: 'sm' | 'md' | 'lg'
    type?: 'button' | 'submit' | 'reset'
    disabled?: boolean
    block?: boolean
  }>(),
  {
    variant: 'primary',
    size: 'md',
    type: 'button',
    disabled: false,
    block: false,
  }
)
</script>

<template>
  <button
    :type="type"
    :disabled="disabled"
    class="inline-flex cursor-pointer items-center justify-center gap-1.5 rounded-full border font-bold transition disabled:cursor-not-allowed disabled:opacity-55"
    :class="[
      block ? 'w-full' : '',
      size === 'sm' ? 'h-8 px-3.5 text-[12px]' : size === 'lg' ? 'h-11 px-6 text-[15px]' : 'h-10 px-5 text-[13px]',
      variant === 'primary'
        ? 'border-brand bg-brand text-white hover:border-brand-hover hover:bg-brand-hover'
        : variant === 'secondary'
          ? 'border-line bg-surface text-ink hover:bg-sunken'
          : variant === 'danger'
            ? 'border-red-200 bg-red-50 text-danger hover:bg-red-100'
            : 'border-transparent bg-sunken text-ink hover:bg-line',
    ]"
  >
    <slot />
  </button>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import NavbarHeader from './components/NavbarHeader.vue'
import AppFooter from './components/AppFooter.vue'
import AuthDialog from './components/AuthDialog.vue'

const route = useRoute()
const isAuthPage = computed(() => route.name === 'auth')
const showFooter = computed(() => route.name !== 'admin' && route.name !== 'auth')
</script>

<template>
  <div class="flex min-h-screen flex-col bg-[var(--eb-bg)] text-[var(--eb-ink)]">
    <NavbarHeader v-if="!isAuthPage" />
    <main class="flex-1">
      <router-view />
    </main>
    <AppFooter v-if="showFooter" />
    <AuthDialog />
  </div>
</template>

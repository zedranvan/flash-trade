<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowDown, Check, Location, Search, User as UserIcon } from '@element-plus/icons-vue'
import { eventApi } from '../api/client'
import { useAuthStore } from '../stores/auth'
import { useCurrencyStore } from '../stores/currency'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const currencyStore = useCurrencyStore()

const keyword = ref(typeof route.query.keyword === 'string' ? route.query.keyword : '')
const city = ref(typeof route.query.city === 'string' ? route.query.city : '')
const cities = ref<string[]>([])
const scrolled = ref(false)

const CURRENCY_LABELS: Record<string, string> = {
  USD: 'USD · $',
  CNY: 'CNY · ¥',
  HKD: 'HKD · HK$',
  JPY: 'JPY · ¥',
  EUR: 'EUR · €',
  SGD: 'SGD · S$',
  GBP: 'GBP · £',
}

const isHeroBlended = computed(() => route.name === 'discover' && !scrolled.value)

function onScroll() {
  scrolled.value = window.scrollY > 12
}

async function loadCities() {
  try {
    cities.value = await eventApi.cities()
  } catch {
    cities.value = []
  }
}

function submitSearch() {
  const query: Record<string, string> = {}
  if (keyword.value.trim()) query.keyword = keyword.value.trim()
  if (city.value.trim()) query.city = city.value.trim()
  router.push({ name: 'discover', query })
}

function handleCitySelect(selected: string) {
  city.value = selected
  submitSearch()
}

function goHome() {
  keyword.value = ''
  city.value = ''
  router.push({ name: 'discover' })
}

watch(
  () => route.query,
  (q) => {
    keyword.value = typeof q.keyword === 'string' ? q.keyword : ''
    city.value = typeof q.city === 'string' ? q.city : ''
  }
)

onMounted(() => {
  loadCities()
  currencyStore.loadRates()
  onScroll()
  window.addEventListener('scroll', onScroll, { passive: true })
})

onUnmounted(() => {
  window.removeEventListener('scroll', onScroll)
})
</script>

<template>
  <header
    class="sticky top-0 z-40 transition-colors duration-200"
    :class="
      isHeroBlended
        ? 'bg-[var(--eb-sunken)]'
        : 'bg-[var(--eb-bg)]/95 shadow-[0_1px_0_rgba(22,23,25,0.08)] backdrop-blur-md'
    "
  >
    <div class="mx-auto flex h-[74px] max-w-[1440px] items-center justify-between gap-4 px-5 lg:px-10">
      <div class="flex min-w-0 flex-1 items-center gap-5">
        <button
          type="button"
          class="flex shrink-0 cursor-pointer items-center gap-1.5 border-0 bg-transparent p-0 text-left text-[22px] font-extrabold tracking-[-0.04em] text-[var(--eb-accent)]"
          @click="goHome"
        >
          <svg viewBox="0 0 24 24" class="h-6 w-6 shrink-0" aria-hidden="true">
            <path
              d="M5 17.5 C7.2 9.5 11.4 7.4 13.4 11 C15 13.8 11.2 15.8 14 18.2 C16.3 20.1 19.2 14.2 20.8 8.2"
              fill="none"
              stroke="#ff5010"
              stroke-width="3.4"
              stroke-linecap="round"
            />
          </svg>
          <span>flashtrade</span>
        </button>

        <form
          class="eb-search-pill hidden max-w-[540px] flex-1 items-center pl-4 pr-1.5 md:flex"
          @submit.prevent="submitSearch"
        >
          <Search class="mr-2.5 h-4 w-4 shrink-0 text-[#4b4d63]" />
          <input
            v-model="keyword"
            type="text"
            placeholder="Search events"
            class="min-w-0 flex-1 border-0 bg-transparent text-[14px] font-medium text-[var(--eb-ink)] outline-none placeholder:font-normal placeholder:text-[#6f7287]"
          />
          <span class="mx-3 h-5 w-px bg-[#e2ded5]" />

          <!-- Custom styled City Popover (no ugly native OS <select>) -->
          <el-dropdown trigger="click" placement="bottom-start" @command="handleCitySelect">
            <button
              type="button"
              class="inline-flex h-9 max-w-[155px] cursor-pointer items-center gap-1.5 rounded-full border-0 bg-transparent px-2 text-[14px] font-medium text-[var(--eb-ink)] transition hover:bg-black/[0.04]"
            >
              <Location class="h-4 w-4 shrink-0 text-[#4b4d63]" />
              <span class="truncate">{{ city || 'All Cities' }}</span>
              <ArrowDown class="h-3.5 w-3.5 shrink-0 text-[#6f7287]" />
            </button>
            <template #dropdown>
              <el-dropdown-menu class="min-w-[175px]">
                <el-dropdown-item command="">
                  <div class="flex w-full items-center justify-between gap-4">
                    <span :class="!city ? 'font-bold text-[#d1410c]' : ''">All Cities</span>
                    <Check v-if="!city" class="h-3.5 w-3.5 text-[#d1410c]" />
                  </div>
                </el-dropdown-item>
                <el-dropdown-item v-for="c in cities" :key="c" :command="c">
                  <div class="flex w-full items-center justify-between gap-4">
                    <span :class="city === c ? 'font-bold text-[#d1410c]' : ''">{{ c }}</span>
                    <Check v-if="city === c" class="h-3.5 w-3.5 text-[#d1410c]" />
                  </div>
                </el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>

          <button
            type="submit"
            aria-label="Search events"
            class="ml-1.5 flex h-9 w-9 shrink-0 cursor-pointer items-center justify-center rounded-full border-0 bg-[#161719] text-white transition hover:bg-[#2b2d31]"
          >
            <Search class="h-4 w-4" />
          </button>
        </form>
      </div>

      <nav class="flex shrink-0 items-center gap-1 sm:gap-1.5">
        <!-- Custom styled Currency Popover (no ugly native OS <select>) -->
        <el-dropdown trigger="click" placement="bottom-end" @command="currencyStore.setCurrency">
          <button
            type="button"
            title="Display & checkout currency"
            class="inline-flex h-9 cursor-pointer items-center gap-1.5 rounded-full border border-black/10 bg-white/95 px-3 text-[13px] font-bold text-[#161719] shadow-xs transition hover:border-black/25 hover:bg-white"
          >
            <svg viewBox="0 0 24 24" class="h-3.5 w-3.5 shrink-0 text-[#585163]" fill="none" stroke="currentColor" stroke-width="2">
              <circle cx="12" cy="12" r="9" />
              <path d="M3.6 9h16.8M3.6 15h16.8M12 3a13.5 13.5 0 0 1 0 18M12 3a13.5 13.5 0 0 0 0 18" />
            </svg>
            <span>{{ currencyStore.activeCurrency }}</span>
            <ArrowDown class="h-3 w-3 text-[#6f7287]" />
          </button>
          <template #dropdown>
            <el-dropdown-menu class="min-w-[140px]">
              <el-dropdown-item v-for="r in currencyStore.rates" :key="r.currency" :command="r.currency">
                <div class="flex w-full items-center justify-between gap-4">
                  <span :class="currencyStore.activeCurrency === r.currency ? 'font-bold text-[#d1410c]' : ''">
                    {{ CURRENCY_LABELS[r.currency] || r.currency }}
                  </span>
                  <Check v-if="currencyStore.activeCurrency === r.currency" class="h-3.5 w-3.5 text-[#d1410c]" />
                </div>
              </el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>

        <router-link
          to="/"
          class="hidden h-10 items-center rounded-full px-3.5 text-[14px] font-semibold text-[#161719] transition hover:bg-[#191613]/[0.06] lg:inline-flex"
        >
          Find events
        </router-link>

        <router-link
          to="/wallet"
          class="inline-flex h-10 items-center rounded-full px-3.5 text-[14px] font-semibold text-[#161719] transition hover:bg-[#191613]/[0.06]"
        >
          Find my tickets
        </router-link>

        <button
          v-if="auth.isAdmin"
          type="button"
          class="ml-1 inline-flex h-10 cursor-pointer items-center rounded-[4px] border-0 bg-[var(--eb-cta)] px-4 text-[14px] font-semibold text-white transition hover:bg-[var(--eb-cta-hover)]"
          @click="router.push('/admin')"
        >
          Organizer console
        </button>
        <button
          v-else
          type="button"
          class="ml-1 hidden h-10 cursor-pointer items-center rounded-[4px] border-0 bg-[var(--eb-cta)] px-4 text-[14px] font-semibold text-white transition hover:bg-[var(--eb-cta-hover)] sm:inline-flex"
          @click="router.push('/organizer')"
        >
          Create events
        </button>

        <template v-if="auth.isLoggedIn">
          <el-dropdown trigger="click">
            <button
              type="button"
              class="ml-1 inline-flex h-10 cursor-pointer items-center gap-1.5 rounded-full border border-black/10 bg-white/95 px-3.5 text-[14px] font-semibold text-[#161719] transition hover:bg-white"
            >
              <UserIcon class="h-4 w-4 text-[#4b4d63]" />
              <span class="max-w-24 truncate">{{ auth.user?.displayName }}</span>
            </button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item disabled>{{ auth.user?.username }}</el-dropdown-item>
                <el-dropdown-item divided @click="router.push('/wallet')">My Tickets &amp; Orders</el-dropdown-item>
                <el-dropdown-item v-if="auth.isAdmin" @click="router.push('/admin')">Organizer Console</el-dropdown-item>
                <el-dropdown-item divided @click="auth.logout()">Sign out</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </template>

        <button
          v-else
          type="button"
          class="inline-flex h-10 cursor-pointer items-center rounded-full border-0 bg-transparent px-3.5 text-[14px] font-semibold text-[#161719] transition hover:bg-[#191613]/[0.06]"
          @click="router.push('/auth')"
        >
          Sign in
        </button>
      </nav>
    </div>
  </header>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowDown, Check, Location, Search, User as UserIcon } from '@element-plus/icons-vue'
import { eventApi } from '../api/client'
import { useAuthStore } from '../stores/auth'
import { useCurrencyStore } from '../stores/currency'
import { useI18n } from '../stores/i18n'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const currencyStore = useCurrencyStore()
const { t, locale, toggleLocale } = useI18n()

const keyword = ref(typeof route.query.keyword === 'string' ? route.query.keyword : '')
const city = ref(typeof route.query.city === 'string' ? route.query.city : '')
const cities = ref<string[]>([])
const scrolled = ref(false)
const suggestOpen = ref(false)
const suggestLoading = ref(false)
const suggestions = ref<import('../types').SearchSuggestionResponse>({
  hotKeywords: ['Jazz', 'Indie', 'Festival', 'Comedy', 'Tech', 'Vinyl'],
  matchedCities: [],
  matchedEvents: [],
})
let suggestTimer: number | undefined
const searchWrapRef = ref<HTMLElement | null>(null)

const CURRENCY_LABELS: Record<string, string> = {
  USD: 'USD · $ (EN)',
  CNY: 'CNY · ¥ (中文)',
  HKD: 'HKD · HK$ (中文)',
  JPY: 'JPY · ¥ (EN)',
  EUR: 'EUR · € (EN)',
  SGD: 'SGD · S$ (EN)',
  GBP: 'GBP · £ (EN)',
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
  suggestOpen.value = false
  const query: Record<string, string> = {}
  if (keyword.value.trim()) query.keyword = keyword.value.trim()
  if (city.value.trim()) query.city = city.value.trim()
  router.push({ name: 'discover', query })
}

async function fetchSuggestions(q: string) {
  suggestLoading.value = true
  try {
    suggestions.value = await eventApi.suggest(q)
  } catch {
    // Keep existing suggestions on network error
  } finally {
    suggestLoading.value = false
  }
}

function handleSearchFocus() {
  suggestOpen.value = true
  fetchSuggestions(keyword.value)
}

function handleSearchInput() {
  suggestOpen.value = true
  if (suggestTimer) window.clearTimeout(suggestTimer)
  suggestTimer = window.setTimeout(() => fetchSuggestions(keyword.value), 180)
}

function pickKeyword(term: string) {
  keyword.value = term
  submitSearch()
}

function pickSuggestedEvent(eventId: number) {
  suggestOpen.value = false
  router.push({ name: 'event-detail', params: { id: eventId } })
}

function onDocClick(ev: MouseEvent) {
  if (searchWrapRef.value && !searchWrapRef.value.contains(ev.target as Node)) {
    suggestOpen.value = false
  }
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
  currencyStore.bootstrapGeoLocale()
  onScroll()
  window.addEventListener('scroll', onScroll, { passive: true })
  document.addEventListener('click', onDocClick)
})

onUnmounted(() => {
  window.removeEventListener('scroll', onScroll)
  document.removeEventListener('click', onDocClick)
  if (suggestTimer) window.clearTimeout(suggestTimer)
})
</script>

<template>
  <!-- Solid hex backgrounds (no color-mix) for full compatibility with older Android OEM browsers -->
  <header
    class="sticky top-0 z-40 w-full transition-colors duration-200"
    :class="
      isHeroBlended
        ? 'bg-[#eceae3]'
        : 'border-b border-[#e2ded5] bg-[#f5f5f0]'
    "
  >
    <div class="mx-auto flex h-[62px] max-w-[1440px] items-center justify-between gap-2 px-4 sm:h-[74px] sm:gap-4 sm:px-6 lg:px-10">
      <div class="flex min-w-0 flex-1 items-center gap-3 sm:gap-5">
        <button
          type="button"
          class="flex shrink-0 cursor-pointer items-center gap-1.5 border-0 bg-transparent p-0 text-left text-[19px] font-extrabold tracking-[-0.04em] text-[#ff5010] sm:text-[22px]"
          @click="goHome"
        >
          <svg viewBox="0 0 24 24" class="h-5 w-5 shrink-0 sm:h-6 sm:w-6" aria-hidden="true">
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

        <!-- Desktop Search Capsule with Hot Keywords & Live Autocomplete -->
        <div ref="searchWrapRef" class="relative hidden max-w-[540px] flex-1 md:block">
          <form
            class="eb-search-pill flex w-full items-center pl-4 pr-1.5"
            @submit.prevent="submitSearch"
          >
            <Search class="mr-2.5 h-4 w-4 shrink-0 text-ink-2" />
            <input
              v-model="keyword"
              type="text"
              :placeholder="t('searchPlaceholder')"
              class="min-w-0 flex-1 border-0 bg-transparent text-[14px] font-medium text-[#161719] outline-none placeholder:font-normal placeholder:text-[#6f7287]"
              @focus="handleSearchFocus"
              @input="handleSearchInput"
              @keydown.esc="suggestOpen = false"
            />
            <span class="mx-3 h-5 w-px bg-[#e2ded5]" />

            <el-dropdown trigger="click" placement="bottom-start" @command="handleCitySelect">
              <button
                type="button"
                class="inline-flex h-9 max-w-[155px] cursor-pointer items-center gap-1.5 rounded-full border-0 bg-transparent px-2 text-[14px] font-medium text-[#161719] transition hover:bg-[#f5f5f0]"
              >
                <Location class="h-4 w-4 shrink-0 text-ink-2" />
                <span class="truncate">{{ city || t('allCities') }}</span>
                <ArrowDown class="h-3.5 w-3.5 shrink-0 text-[#6f7287]" />
              </button>
              <template #dropdown>
                <el-dropdown-menu class="min-w-[175px]">
                  <el-dropdown-item command="">
                    <div class="flex w-full items-center justify-between gap-4">
                      <span :class="!city ? 'font-bold text-[#d1410c]' : ''">{{ t('allCities') }}</span>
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
              :aria-label="t('searchPlaceholder')"
              class="ml-1.5 flex h-9 w-9 shrink-0 cursor-pointer items-center justify-center rounded-full border-0 bg-[#161719] text-white transition hover:bg-[#2b2d31]"
            >
              <Search class="h-4 w-4" />
            </button>
          </form>

          <!-- Search Suggestions Popover -->
          <div
            v-if="suggestOpen"
            class="absolute top-[calc(100%+8px)] right-0 left-0 z-50 overflow-hidden rounded-[16px] border border-[#e2ded5] bg-white p-4 shadow-[0_14px_36px_rgba(22,23,25,0.14)]"
          >
            <!-- Hot Keywords -->
            <div>
              <p class="m-0 mb-2 text-[11px] font-extrabold uppercase tracking-[0.06em] text-[#6f7287]">
                {{ locale === 'zh' ? '热门搜索推荐' : 'TRENDING SEARCHES' }}
              </p>
              <div class="flex flex-wrap gap-2">
                <button
                  v-for="kw in suggestions.hotKeywords"
                  :key="kw"
                  type="button"
                  class="cursor-pointer rounded-full border border-[#e2ded5] bg-[#faf9f5] px-3 py-1 text-[12px] font-semibold text-[#161719] transition hover:border-[#d1410c] hover:bg-[#fff2ee] hover:text-[#d1410c]"
                  @click="pickKeyword(kw)"
                >
                  {{ kw }}
                </button>
              </div>
            </div>

            <!-- Live Matched Events -->
            <div v-if="suggestions.matchedEvents.length" class="mt-4 border-t border-[#eeebe3] pt-3.5">
              <p class="m-0 mb-2 text-[11px] font-extrabold uppercase tracking-[0.06em] text-[#6f7287]">
                {{ locale === 'zh' ? '匹配活动' : 'MATCHING EVENTS' }}
              </p>
              <div class="space-y-1.5">
                <button
                  v-for="ev in suggestions.matchedEvents"
                  :key="ev.id"
                  type="button"
                  class="flex w-full cursor-pointer items-center gap-3 rounded-[10px] border-0 bg-transparent p-2 text-left transition hover:bg-[#f5f5f0]"
                  @click="pickSuggestedEvent(ev.id)"
                >
                  <img
                    v-if="ev.imageUrl"
                    :src="ev.imageUrl"
                    :alt="ev.title"
                    class="h-10 w-14 shrink-0 rounded-[6px] object-cover"
                  />
                  <div class="min-w-0 flex-1">
                    <p class="m-0 truncate text-[13px] font-bold text-[#161719]">{{ ev.title }}</p>
                    <p class="m-0 truncate text-[12px] text-[#6f7287]">
                      {{ ev.venueName }} · {{ ev.city }}
                    </p>
                  </div>
                </button>
              </div>
            </div>

            <!-- Matched Cities -->
            <div v-if="suggestions.matchedCities.length" class="mt-4 border-t border-[#eeebe3] pt-3.5">
              <p class="m-0 mb-2 text-[11px] font-extrabold uppercase tracking-[0.06em] text-[#6f7287]">
                {{ locale === 'zh' ? '热门城市' : 'CITIES' }}
              </p>
              <div class="flex flex-wrap gap-2">
                <button
                  v-for="c in suggestions.matchedCities"
                  :key="c"
                  type="button"
                  class="inline-flex cursor-pointer items-center gap-1 rounded-full border border-[#e2ded5] bg-white px-3 py-1 text-[12px] font-semibold text-[#39364f] transition hover:border-[#161719]"
                  @click="handleCitySelect(c)"
                >
                  <Location class="h-3.5 w-3.5 text-[#d1410c]" />
                  {{ c }}
                </button>
              </div>
            </div>
          </div>
        </div>
      </div>

      <!-- Compact Responsive Right Nav (never wraps on 360px phones) -->
      <nav class="flex shrink-0 items-center gap-1 sm:gap-1.5">
        <button
          type="button"
          :title="locale === 'zh' ? 'Switch to English' : '切换为中文'"
          class="inline-flex h-8 cursor-pointer items-center rounded-full border border-[#d5d2c8] bg-white px-2.5 text-[12px] font-extrabold text-[#161719] transition hover:border-[#161719] sm:h-9 sm:px-3"
          @click="toggleLocale"
        >
          {{ locale === 'zh' ? 'EN' : '中文' }}
        </button>

        <el-dropdown trigger="click" placement="bottom-end" @command="currencyStore.setCurrency">
          <button
            type="button"
            class="inline-flex h-8 cursor-pointer items-center gap-1 rounded-full border border-[#d5d2c8] bg-white px-2.5 text-[12px] font-bold text-[#161719] transition hover:border-[#9e9b91] sm:h-9 sm:gap-1.5 sm:px-3 sm:text-[13px]"
          >
            <svg viewBox="0 0 24 24" class="h-3.5 w-3.5 shrink-0 text-[#585163]" fill="none" stroke="currentColor" stroke-width="2">
              <circle cx="12" cy="12" r="9" />
              <path d="M3.6 9h16.8M3.6 15h16.8M12 3a13.5 13.5 0 0 1 0 18M12 3a13.5 13.5 0 0 0 0 18" />
            </svg>
            <span>{{ currencyStore.activeCurrency }}</span>
            <ArrowDown class="h-3 w-3 text-[#6f7287]" />
          </button>
          <template #dropdown>
            <el-dropdown-menu class="min-w-[165px]">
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
          class="hidden h-10 items-center whitespace-nowrap rounded-full px-3 text-[14px] font-semibold text-[#161719] transition hover:bg-[#e3e0d7] lg:inline-flex"
        >
          {{ t('findEvents') }}
        </router-link>

        <router-link
          to="/wallet"
          class="inline-flex h-8 items-center whitespace-nowrap rounded-full px-2.5 text-[13px] font-semibold text-[#161719] transition hover:bg-[#e3e0d7] sm:h-10 sm:px-3.5 sm:text-[14px]"
        >
          <span class="sm:hidden">{{ t('ticketsShort') }}</span>
          <span class="hidden sm:inline">{{ t('findMyTickets') }}</span>
        </router-link>

        <button
          v-if="auth.isAdmin"
          type="button"
          class="ml-0.5 hidden h-10 cursor-pointer items-center whitespace-nowrap rounded-[4px] border-0 bg-[#d1410c] px-4 text-[14px] font-semibold text-white transition hover:bg-[#9f2c15] sm:inline-flex"
          @click="router.push('/admin')"
        >
          {{ t('organizerConsole') }}
        </button>
        <button
          v-else
          type="button"
          class="ml-0.5 hidden h-10 cursor-pointer items-center whitespace-nowrap rounded-[4px] border-0 bg-[#d1410c] px-4 text-[14px] font-semibold text-white transition hover:bg-[#9f2c15] sm:inline-flex"
          @click="router.push('/organizer')"
        >
          {{ t('createEvents') }}
        </button>

        <template v-if="auth.isLoggedIn">
          <el-dropdown trigger="click">
            <button
              type="button"
              class="ml-0.5 inline-flex h-8 cursor-pointer items-center gap-1.5 rounded-full border border-[#d5d2c8] bg-white px-2.5 text-[13px] font-semibold text-[#161719] sm:h-10 sm:px-3.5 sm:text-[14px]"
            >
              <img
                v-if="auth.user?.avatarUrl"
                :src="auth.user.avatarUrl"
                :alt="auth.user.displayName"
                class="h-5 w-5 shrink-0 rounded-full object-cover"
              />
              <UserIcon v-else class="h-4 w-4 shrink-0 text-ink-2" />
              <span class="hidden max-w-24 truncate sm:inline">{{ auth.user?.displayName }}</span>
            </button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item disabled>
                  {{ auth.user?.email || auth.user?.username }}
                </el-dropdown-item>
                <el-dropdown-item divided @click="router.push('/profile')">
                  {{ locale === 'zh' ? '个人中心与安全设置' : 'Account Settings' }}
                </el-dropdown-item>
                <el-dropdown-item @click="router.push('/wallet')">{{ t('myTicketsOrders') }}</el-dropdown-item>
                <el-dropdown-item @click="router.push('/checkin')">
                  {{ locale === 'zh' ? '现场扫码核销台' : 'Gate Check-In Scanner' }}
                </el-dropdown-item>
                <el-dropdown-item v-if="auth.isAdmin" @click="router.push('/admin')">{{ t('organizerConsole') }}</el-dropdown-item>
                <el-dropdown-item v-else @click="router.push('/organizer')">{{ t('createEvents') }}</el-dropdown-item>
                <el-dropdown-item divided @click="auth.logout()">{{ t('signOut') }}</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </template>

        <button
          v-else
          type="button"
          class="ml-0.5 inline-flex h-8 cursor-pointer items-center whitespace-nowrap rounded-full border border-[#d5d2c8] bg-white px-3 text-[12px] font-bold text-[#161719] transition hover:border-[#161719] hover:bg-[#f7f6f2] sm:h-10 sm:px-4 sm:text-[14px]"
          @click="router.push('/auth')"
        >
          {{ t('signIn') }}
        </button>
      </nav>
    </div>

    <!-- Mobile Search Row (visible cleanly on phones < 768px) -->
    <div class="px-4 pb-3 md:hidden">
      <form
        class="flex h-11 w-full items-center rounded-full border border-[#d5d2c8] bg-white pl-3.5 pr-1.5 shadow-xs"
        @submit.prevent="submitSearch"
      >
        <Search class="mr-2 h-4 w-4 shrink-0 text-ink-2" />
        <input
          v-model="keyword"
          type="text"
          :placeholder="t('searchPlaceholder')"
          class="min-w-0 flex-1 border-0 bg-transparent text-[14px] text-[#161719] outline-none placeholder:text-[#6f7287]"
        />
        <button
          type="submit"
          :aria-label="t('searchPlaceholder')"
          class="ml-1.5 flex h-8 w-8 shrink-0 cursor-pointer items-center justify-center rounded-full border-0 bg-[#161719] text-white"
        >
          <Search class="h-3.5 w-3.5" />
        </button>
      </form>
    </div>
  </header>
</template>

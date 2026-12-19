<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { ArrowLeft, ArrowRight, Check, Close, TopRight } from '@element-plus/icons-vue'
import { eventApi } from '../api/client'
import { useAuthStore } from '../stores/auth'
import { useCurrencyStore } from '../stores/currency'
import { useI18n } from '../stores/i18n'
import type { EventWithTiers } from '../types'

const SAVED_KEY = 'flashtrade_saved_events'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const currencyStore = useCurrencyStore()
const { locale, t } = useI18n()

const events = ref<EventWithTiers[]>([])
const cities = ref<string[]>([])
const loading = ref(true)
const selectedTime = ref<'all' | 'today' | 'tomorrow' | 'week' | 'month'>('all')
const selectedCategory = ref('all')
const destTrackRef = ref<HTMLElement | null>(null)

function loadSavedIds(): number[] {
  try {
    const raw = localStorage.getItem(SAVED_KEY)
    return raw ? (JSON.parse(raw) as number[]) : []
  } catch {
    return []
  }
}

const likedIds = ref<number[]>(loadSavedIds())

const activeCity = computed(() =>
  typeof route.query.city === 'string' ? route.query.city : ''
)

const timeTabs = computed<Array<{ key: 'all' | 'today' | 'tomorrow' | 'week' | 'month'; label: string }>>(() => [
  { key: 'all', label: t('tabAll') },
  { key: 'today', label: t('tabToday') },
  { key: 'tomorrow', label: t('tabTomorrow') },
  { key: 'week', label: t('tabWeek') },
  { key: 'month', label: t('tabMonth') },
])

const categoryVisuals = [
  { key: 'concert', label: 'CONCERTS', image: '/posters/poster-jazz-club.jpg', tone: 'eb-tone-green' },
  { key: 'festival', label: 'FESTIVALS', image: '/posters/poster-outdoor-fest.jpg', tone: 'eb-tone-blue' },
  { key: 'livehouse', label: 'LIVEHOUSE', image: '/posters/poster-indie-live.jpg', tone: 'eb-tone-orange' },
  { key: 'theater', label: 'THEATER', image: '/posters/poster-comedy-theater.jpg', tone: 'eb-tone-green' },
  { key: 'conference', label: 'TECH & TALKS', image: '/posters/poster-tech-conf.jpg', tone: 'eb-tone-blue' },
  { key: 'exhibition', label: 'ART & NIGHTLIFE', image: '/posters/poster-art-fair.jpg', tone: 'eb-tone-nightlife' },
]

const CITY_SKYLINE_MAP: Array<{ match: string; image: string; display: string }> = [
  { match: 'shenzhen', image: '/posters/dest-shenzhen.jpg', display: 'Shenzhen' },
  { match: 'hong kong', image: '/posters/dest-hongkong.jpg', display: 'Hong Kong' },
  { match: 'guangzhou', image: '/posters/dest-guangzhou.jpg', display: 'Guangzhou' },
  { match: 'singapore', image: '/posters/dest-singapore.jpg', display: 'Singapore' },
  { match: 'shanghai', image: '/posters/dest-shanghai.jpg', display: 'Shanghai' },
  { match: 'tokyo', image: '/posters/dest-tokyo.jpg', display: 'Tokyo' },
  { match: 'brooklyn', image: '/posters/dest-newyork.jpg', display: 'Brooklyn, NY' },
  { match: 'new york', image: '/posters/dest-newyork.jpg', display: 'New York' },
  { match: 'miami', image: '/posters/dest-miami.jpg', display: 'Miami, FL' },
]

function resolveCityImage(cityName: string, fallbackIdx: number): string {
  const lower = cityName.toLowerCase()
  const hit = CITY_SKYLINE_MAP.find((entry) => lower.includes(entry.match))
  if (hit) return hit.image
  return CITY_SKYLINE_MAP[fallbackIdx % CITY_SKYLINE_MAP.length].image
}

const destinationCards = computed(() => {
  const fromDb = cities.value.map((name, idx) => ({
    name,
    queryCity: name,
    image: resolveCityImage(name, idx),
  }))
  if (fromDb.length >= 5) return fromDb

  const existingLower = new Set(fromDb.map((d) => d.name.toLowerCase()))
  const extras = CITY_SKYLINE_MAP
    .filter(
      (entry) =>
        !existingLower.has(entry.display.toLowerCase()) &&
        !Array.from(existingLower).some((c) => c.includes(entry.match))
    )
    .slice(0, 6 - fromDb.length)
    .map((entry) => ({
      name: entry.display,
      queryCity: entry.display,
      image: entry.image,
    }))
  return [...fromDb, ...extras]
})

function matchesTimeWindow(iso: string | null | undefined, windowKey: string): boolean {
  if (windowKey === 'all' || !iso) return true
  const d = new Date(iso)
  if (Number.isNaN(d.getTime())) return true

  const now = new Date()
  const startOfToday = new Date(now.getFullYear(), now.getMonth(), now.getDate())
  const startOfTomorrow = new Date(startOfToday.getTime() + 86_400_000)
  const startOfDayAfter = new Date(startOfToday.getTime() + 2 * 86_400_000)
  const endOfWeek = new Date(startOfToday.getTime() + 7 * 86_400_000)
  const endOfMonth = new Date(startOfToday.getTime() + 31 * 86_400_000)

  if (windowKey === 'today') return d >= startOfToday && d < startOfTomorrow
  if (windowKey === 'tomorrow') return d >= startOfTomorrow && d < startOfDayAfter
  if (windowKey === 'week') return d >= startOfToday && d < endOfWeek
  if (windowKey === 'month') return d >= startOfToday && d < endOfMonth
  return true
}

const filteredEvents = computed(() => {
  return events.value.filter((item) => {
    const timeOk = matchesTimeWindow(item.event.eventTime, selectedTime.value)
    const catOk =
      selectedCategory.value === 'all' ||
      (item.event.eventType || '').toLowerCase() === selectedCategory.value
    return timeOk && catOk
  })
})

function formatCardDate(iso: string | null | undefined): string {
  if (!iso) return 'Date TBA'
  const d = new Date(iso)
  if (Number.isNaN(d.getTime())) return iso

  const now = new Date()
  const startOfToday = new Date(now.getFullYear(), now.getMonth(), now.getDate())
  const diffDays = Math.floor((new Date(d.getFullYear(), d.getMonth(), d.getDate()).getTime() - startOfToday.getTime()) / 86_400_000)
  const time = d.toLocaleTimeString('en-US', { hour: 'numeric', minute: '2-digit', hour12: true })

  if (diffDays === 0) return locale.value === 'zh' ? `今天 • ${time}` : `Today • ${time}`
  if (diffDays === 1) return locale.value === 'zh' ? `明天 • ${time}` : `Tomorrow • ${time}`
  const day = d.toLocaleDateString(locale.value === 'zh' ? 'zh-CN' : 'en-US', { weekday: 'short', month: 'short', day: 'numeric' })
  return `${day} • ${time}`
}

async function fetchAll() {
  loading.value = true
  try {
    const keyword = typeof route.query.keyword === 'string' ? route.query.keyword : ''
    const [evList, cityList] = await Promise.all([
      eventApi.list(keyword, activeCity.value),
      eventApi.cities().catch(() => [] as string[]),
    ])
    events.value = evList
    cities.value = cityList
  } finally {
    loading.value = false
  }
}

function selectCity(cityName: string) {
  const query: Record<string, string> = {}
  if (typeof route.query.keyword === 'string' && route.query.keyword.trim()) {
    query.keyword = route.query.keyword.trim()
  }
  if (cityName) query.city = cityName
  router.push({ name: 'discover', query })
  window.scrollTo({ top: 0, behavior: 'smooth' })
}

function pickCategory(catKey: string) {
  selectedCategory.value = catKey
  selectedTime.value = 'all'
  const grid = document.getElementById('events-feed')
  if (grid) {
    grid.scrollIntoView({ behavior: 'smooth', block: 'start' })
  }
}

function scrollDestinations(delta: number) {
  destTrackRef.value?.scrollBy({ left: delta, behavior: 'smooth' })
}

function toggleLike(id: number) {
  if (likedIds.value.includes(id)) {
    likedIds.value = likedIds.value.filter((x) => x !== id)
  } else {
    likedIds.value = [...likedIds.value, id]
    ElMessage.success('Saved to your favorites')
  }
  localStorage.setItem(SAVED_KEY, JSON.stringify(likedIds.value))
}

function minPrice(item: EventWithTiers): number {
  if (!item.tiers.length) return 0
  return Math.min(...item.tiers.map((t) => t.priceCents))
}

function totalStock(item: EventWithTiers): number {
  return item.tiers.reduce((sum, t) => sum + t.stock, 0)
}

function goDetail(id: number) {
  router.push({ name: 'event-detail', params: { id } })
}

async function copyShareLink(eventItem: EventWithTiers) {
  const url = `${window.location.origin}/events/${eventItem.event.id}`
  try {
    await navigator.clipboard.writeText(url)
    ElMessage.success('Event link copied to clipboard')
  } catch {
    ElMessage.info(url)
  }
}

function goOrganizer() {
  if (auth.isAdmin) {
    router.push('/admin')
  } else {
    router.push('/organizer')
  }
}

watch(() => route.query, fetchAll)
watch(locale, () => {
  fetchAll()
})
onMounted(fetchAll)
</script>

<template>
  <div class="bg-[var(--eb-bg)]">
    <!-- Hero Band -->
    <section class="relative overflow-hidden bg-[var(--eb-sunken)] pt-8 pb-9 sm:pt-12 sm:pb-11">
      <div class="eb-container relative z-10 flex items-center justify-between gap-6">
        <div class="max-w-3xl">
          <h1 class="m-0 text-[32px] font-extrabold leading-[1.14] tracking-[-0.03em] text-black sm:text-[50px]">
            <span class="eb-hero-reveal block">{{ t('heroLine1') }}</span>
            <span class="eb-hero-reveal-delay mt-1 flex flex-wrap items-center gap-x-2.5 sm:gap-x-3">
              <span>{{ t('heroIn') }}</span>
              <el-dropdown trigger="click" @command="selectCity">
                <button
                  type="button"
                  class="inline-flex cursor-pointer items-center gap-1.5 border-0 bg-transparent p-0 text-[32px] font-extrabold leading-[1.14] tracking-[-0.03em] text-[#ff5010] transition hover:opacity-90 sm:text-[50px]"
                >
                  <span>{{ activeCity || t('allCities') }}</span>
                  <svg viewBox="0 0 24 24" class="mt-1 h-7 w-7 text-[#161719] sm:h-9 sm:w-9" fill="none" stroke="currentColor" stroke-width="2.6">
                    <path stroke-linecap="round" stroke-linejoin="round" d="M6 9l6 6 6-6" />
                  </svg>
                </button>
                <template #dropdown>
                  <el-dropdown-menu>
                    <el-dropdown-item command="">{{ t('allCities') }}</el-dropdown-item>
                    <el-dropdown-item v-for="c in cities" :key="c" :command="c">
                      {{ c }}
                    </el-dropdown-item>
                  </el-dropdown-menu>
                </template>
              </el-dropdown>
            </span>
          </h1>
        </div>

        <div class="pointer-events-none relative hidden shrink-0 md:block">
          <img
            src="/posters/hero-sculpture.png"
            alt=""
            aria-hidden="true"
            class="-mb-16 h-[196px] w-[196px] select-none object-contain drop-shadow-[0_18px_28px_rgba(165,48,12,0.16)] lg:-mb-20 lg:h-[238px] lg:w-[238px]"
          />
        </div>
      </div>
    </section>

    <!-- Eventbrite Time-Window Tabs (All / Today / Tomorrow / This week / This month) + 4-Col Grid -->
    <section id="events-feed" class="eb-container pt-7 pb-14">
      <div class="mb-7 flex flex-wrap items-center justify-between gap-4">
        <div class="overflow-x-auto eb-no-scrollbar">
          <div class="inline-flex items-center gap-6 border-b border-[var(--eb-border-warm)] pr-2">
            <button
              v-for="tab in timeTabs"
              :key="tab.key"
              type="button"
              class="-mb-px shrink-0 cursor-pointer border-0 border-b-2 bg-transparent px-0.5 pb-3 text-[14px] font-semibold transition"
              :class="
                selectedTime === tab.key
                  ? 'border-[var(--eb-cta)] text-[#161719]'
                  : 'border-transparent text-[#6f7287] hover:text-[#161719]'
              "
              @click="selectedTime = tab.key"
            >
              {{ tab.label }}
            </button>
          </div>
        </div>

        <button
          v-if="selectedCategory !== 'all'"
          type="button"
          class="inline-flex h-8 cursor-pointer items-center gap-1.5 rounded-full border border-[#d1410c]/30 bg-[#fff2ee] px-3 text-[12px] font-bold capitalize text-[#d1410c] transition hover:bg-[#ffe4db]"
          @click="selectedCategory = 'all'"
        >
          <span>{{ t('categoryPrefix') }}: {{ selectedCategory }}</span>
          <Close class="h-3.5 w-3.5" />
        </button>
      </div>

      <div v-if="loading" class="grid grid-cols-1 gap-x-5 gap-y-9 sm:grid-cols-2 lg:grid-cols-4">
        <el-skeleton v-for="n in 8" :key="n" animated>
          <template #template>
            <el-skeleton-item variant="image" style="width: 100%; height: 146px; border-radius: 8px" />
            <el-skeleton-item variant="h3" style="width: 84%; margin-top: 12px" />
            <el-skeleton-item variant="text" style="width: 55%; margin-top: 6px" />
            <el-skeleton-item variant="text" style="width: 36%; margin-top: 6px" />
          </template>
        </el-skeleton>
      </div>

      <div
        v-else-if="filteredEvents.length === 0"
        class="rounded-2xl bg-white py-14 text-center shadow-[0_1px_2px_rgba(25,22,19,0.04)]"
      >
        <p class="m-0 text-base font-bold text-[#161719]">{{ t('noEventsTitle') }}</p>
        <p class="mt-1.5 mb-5 text-sm text-[#585163]">{{ t('noEventsSub') }}</p>
        <button
          type="button"
          class="cursor-pointer rounded-full border-0 bg-[#161719] px-5 py-2.5 text-sm font-semibold text-white transition hover:bg-[#2b2d31]"
          @click="selectedTime = 'all'; selectedCategory = 'all'; selectCity('')"
        >
          {{ t('showAllEvents') }}
        </button>
      </div>

      <div v-else class="grid grid-cols-1 gap-x-5 gap-y-10 sm:grid-cols-2 lg:grid-cols-4">
        <article
          v-for="item in filteredEvents"
          :key="item.event.id"
          class="group flex cursor-pointer flex-col gap-3"
          @click="goDetail(item.event.id)"
        >
          <div class="eb-event-thumb relative w-full">
            <img
              v-if="item.event.imageUrl"
              :src="item.event.imageUrl"
              :alt="item.event.title"
              class="h-full w-full object-cover transition duration-300 ease-out group-hover:scale-[1.03]"
            />
            <div
              v-else
              class="flex h-full w-full items-end p-4 text-white"
              :style="{ background: item.event.accentColor || '#3a3247' }"
            >
              <span class="text-sm font-semibold">{{ item.event.performer }}</span>
            </div>

            <span
              v-if="totalStock(item) === 0"
              class="absolute right-2.5 top-2.5 inline-flex h-[24px] items-center rounded-[4px] bg-[#ff5010] px-2 text-[11px] font-extrabold uppercase tracking-[0.04em] text-white"
            >
              {{ t('soldOut') }}
            </span>
            <span
              v-else-if="totalStock(item) <= 20"
              class="absolute right-2.5 top-2.5 inline-flex h-[24px] items-center rounded-[4px] bg-[#ceff58] px-2 text-[11px] font-extrabold uppercase tracking-[0.04em] text-[#161719]"
            >
              {{ t('almostFull') }}
            </span>
          </div>

          <div class="flex flex-1 flex-col">
            <div class="flex items-start justify-between gap-2">
              <h2 class="m-0 line-clamp-2 text-[15.5px] font-bold leading-[1.3] tracking-[-0.015em] text-[#161719] group-hover:underline">
                {{ item.event.title }}
              </h2>
              <div class="-mt-0.5 flex shrink-0 items-center gap-0.5 text-[#161719]">
                <button
                  type="button"
                  aria-label="Share event"
                  class="flex h-7 w-7 cursor-pointer items-center justify-center rounded-full border-0 bg-transparent p-0 text-[#161719]/75 transition hover:bg-black/[0.06] hover:text-[#161719]"
                  @click.stop="copyShareLink(item)"
                >
                  <svg viewBox="0 0 24 24" class="h-[17px] w-[17px]" fill="none" stroke="currentColor" stroke-width="1.9">
                    <path stroke-linecap="round" stroke-linejoin="round" d="M4 12v7a2 2 0 002 2h12a2 2 0 002-2v-7M16 6l-4-4-4 4M12 2v13" />
                  </svg>
                </button>
                <button
                  type="button"
                  aria-label="Save event"
                  class="flex h-7 w-7 cursor-pointer items-center justify-center rounded-full border-0 bg-transparent p-0 transition hover:bg-black/[0.06]"
                  :class="likedIds.includes(item.event.id) ? 'text-[#ff5010]' : 'text-[#161719]/75 hover:text-[#161719]'"
                  @click.stop="toggleLike(item.event.id)"
                >
                  <svg
                    viewBox="0 0 24 24"
                    class="h-[17px] w-[17px]"
                    :fill="likedIds.includes(item.event.id) ? 'currentColor' : 'none'"
                    stroke="currentColor"
                    stroke-width="1.9"
                  >
                    <path stroke-linecap="round" stroke-linejoin="round" d="M12 21s-7.5-4.35-9.5-9.05C1 8.5 3.2 5 6.8 5c2.1 0 3.7 1.1 5.2 2.8C13.5 6.1 15.1 5 17.2 5 20.8 5 23 8.5 21.5 11.95 19.5 16.65 12 21 12 21z" />
                  </svg>
                </button>
              </div>
            </div>

            <p class="mt-1.5 mb-0 text-[13px] font-semibold leading-[1.35] text-[#161719]">
              {{ formatCardDate(item.event.eventTime) }}
            </p>
            <p class="mt-0.5 mb-0 truncate text-[13px] leading-[1.35] text-[#585163]">
              {{ item.event.venueName }}
            </p>
            <p class="mt-2 mb-0 text-[14px] font-bold text-[#161719]">
              {{ t('fromPrice') }} {{ currencyStore.formatUsdCents(minPrice(item)) }}
            </p>
          </div>
        </article>
      </div>
    </section>

    <!-- Become an Organizer Editorial Card -->
    <section class="eb-container py-6">
      <div class="flex flex-col items-center gap-8 rounded-[16px] bg-white p-7 shadow-[0_1px_3px_rgba(25,22,19,0.04)] lg:flex-row lg:gap-12 lg:p-11">
        <div class="aspect-[16/10] w-full flex-1 overflow-hidden rounded-[8px] bg-[#161719]">
          <img
            src="/posters/poster-indie-live.jpg"
            alt="Live concert audience"
            class="h-full w-full object-cover"
          />
        </div>

        <div class="flex flex-1 flex-col gap-6">
          <div class="flex flex-col gap-2.5">
            <span class="eb-organizer-eyebrow text-[13px] font-bold uppercase tracking-[0.07em]">
              {{ t('becomeOrganizer') }}
            </span>
            <h2 class="m-0 text-[28px] font-extrabold leading-[1.1] tracking-[-0.03em] text-[#161719] sm:text-[40px]">
              {{ t('organizerHeading') }}
            </h2>
            <ul class="m-0 mt-2 flex list-none flex-col gap-2 p-0 text-[15px] leading-[1.45] text-[#161719]">
              <li class="flex items-center gap-3">
                <Check class="h-4 w-4 shrink-0 text-[#161719]" />
                <span>{{ t('orgBullet1') }}</span>
              </li>
              <li class="flex items-center gap-3">
                <Check class="h-4 w-4 shrink-0 text-[#161719]" />
                <span>{{ t('orgBullet2') }}</span>
              </li>
              <li class="flex items-center gap-3">
                <Check class="h-4 w-4 shrink-0 text-[#161719]" />
                <span>{{ t('orgBullet3') }}</span>
              </li>
            </ul>
          </div>

          <div class="flex flex-wrap items-center gap-3 pt-1">
            <button
              type="button"
              class="h-11 cursor-pointer rounded-full border-0 bg-[#161719] px-6 text-[14px] font-semibold text-white transition hover:bg-[#2b2d31]"
              @click="goOrganizer"
            >
              {{ auth.isAdmin ? t('openOrgConsole') : t('createYourEvent') }}
            </button>
            <button
              type="button"
              class="h-11 cursor-pointer rounded-full border-0 bg-[#f0efe9] px-6 text-[14px] font-semibold text-[#161719] transition hover:bg-[#e5e3da]"
              @click="router.push('/wallet')"
            >
              {{ t('viewMyTickets') }}
            </button>
          </div>
        </div>
      </div>
    </section>

    <!-- What are you into? Ticket-Notched Vertical Category Cards -->
    <section class="eb-container py-12">
      <h2 class="m-0 mb-7 text-[26px] font-extrabold leading-[1.1] tracking-[-0.025em] text-black sm:text-[34px]">
        {{ t('whatAreYouInto') }}
      </h2>
      <div class="grid grid-cols-2 gap-4 sm:grid-cols-3 lg:grid-cols-6">
        <button
          v-for="cat in categoryVisuals"
          :key="cat.key"
          type="button"
          class="eb-cat-card group cursor-pointer border-0 bg-transparent p-0 text-left"
          @click="pickCategory(cat.key)"
        >
          <div class="eb-cat-mask" :class="cat.tone">
            <img
              :src="cat.image"
              :alt="cat.label"
              class="h-full w-full object-cover transition duration-500 group-hover:scale-105"
            />
            <div class="absolute bottom-5 left-4 right-3 z-10 flex flex-col uppercase text-white">
              <span class="text-[11px] font-extrabold leading-[1.3] tracking-[0.06em] opacity-95">{{ t('forPrefix') }}</span>
              <span class="text-[19px] font-extrabold leading-[1.05] tracking-[-0.02em]">{{ cat.label }}</span>
            </div>
          </div>
        </button>
      </div>
    </section>

    <!-- Top Destinations Horizontal Carousel -->
    <section v-if="destinationCards.length" class="eb-container py-8 pb-14">
      <div class="mb-6 flex items-center justify-between gap-4">
        <h2 class="m-0 text-[26px] font-extrabold leading-[1.1] tracking-[-0.025em] text-[#161719] sm:text-[34px]">
          {{ t('topDestinations') }}
        </h2>
        <div class="hidden items-center gap-2.5 sm:flex">
          <button
            type="button"
            aria-label="Scroll left"
            class="inline-flex h-11 w-11 cursor-pointer items-center justify-center rounded-full border-0 bg-black/[0.07] text-[#161719] transition hover:bg-black/[0.14]"
            @click="scrollDestinations(-310)"
          >
            <ArrowLeft class="h-4 w-4" />
          </button>
          <button
            type="button"
            aria-label="Scroll right"
            class="inline-flex h-11 w-11 cursor-pointer items-center justify-center rounded-full border-0 bg-black/[0.07] text-[#161719] transition hover:bg-black/[0.14]"
            @click="scrollDestinations(310)"
          >
            <ArrowRight class="h-4 w-4" />
          </button>
        </div>
      </div>

      <div ref="destTrackRef" class="eb-no-scrollbar eb-fade-track flex gap-5 overflow-x-auto pb-2 pr-12">
        <button
          v-for="dest in destinationCards"
          :key="dest.name"
          type="button"
          class="group relative h-[248px] w-[264px] shrink-0 cursor-pointer overflow-hidden rounded-[16px] border-0 bg-[#161719] p-0 text-left"
          @click="selectCity(dest.queryCity)"
        >
          <img
            :src="dest.image"
            :alt="dest.name"
            class="h-full w-full object-cover transition duration-500 ease-out group-hover:scale-105"
          />
          <div class="absolute inset-0 bg-gradient-to-t from-black/75 via-black/15 to-transparent" />
          <span class="absolute bottom-4 left-5 text-[22px] font-extrabold tracking-[-0.02em] text-white">
            {{ dest.name }}
          </span>
        </button>
      </div>
    </section>

    <!-- Popular Cities Sunken Band -->
    <section v-if="cities.length" class="bg-[var(--eb-sunken)] py-12">
      <div class="eb-container">
        <h2 class="m-0 mb-5 text-[22px] font-extrabold tracking-[-0.02em] text-ink">{{ t('popularCities') }}</h2>
        <div class="flex flex-wrap gap-3">
          <button
            v-for="c in cities"
            :key="c"
            type="button"
            class="inline-flex h-10 cursor-pointer items-center gap-2 rounded-full border-0 bg-white px-4 text-[14px] font-bold text-black transition hover:bg-[#e8e5dc]"
            @click="selectCity(c)"
          >
            <span>{{ t('thingsToDoIn') }} {{ c }}</span>
            <TopRight class="h-3.5 w-3.5 text-[#6f7287]" />
          </button>
        </div>
      </div>
    </section>
  </div>
</template>

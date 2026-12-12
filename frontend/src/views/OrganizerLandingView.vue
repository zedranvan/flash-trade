<script setup lang="ts">
import { useRouter } from 'vue-router'
import { Check, DataAnalysis, Tickets, Upload, Connection, Coin, Lock } from '@element-plus/icons-vue'
import { useAuthStore } from '../stores/auth'

const router = useRouter()
const auth = useAuthStore()

const coreTools = [
  {
    icon: Upload,
    title: 'Batch CSV Import & Row Recovery',
    desc: 'Upload 12/14-column catalogs with idempotent deduplication, error-row isolation, and inline form repair.',
  },
  {
    icon: Lock,
    title: 'Atomic Inventory & Auto-Waitlist',
    desc: 'Row-level stock locking prevents overselling under high concurrency while expired holds auto-fill waitlisted fans.',
  },
  {
    icon: Coin,
    title: 'Multi-Currency FX & Immutable Ledger',
    desc: 'Live Frankfurter FX rates locked via BigDecimal snapshots at checkout, paired with an append-only financial ledger.',
  },
  {
    icon: Connection,
    title: 'HMAC Webhooks & PostgreSQL Outbox',
    desc: 'Constant-time signature verification, 30s grace-period expiry, and transactional outbox delivery with dead-letter retry.',
  },
  {
    icon: Tickets,
    title: 'QR Gate Check-In & Safe Refunds',
    desc: 'Instant QR e-ticket issuance with strict row-lock exclusion between gate verification and post-payment refunds.',
  },
  {
    icon: DataAnalysis,
    title: 'Slow SQL, Rate Limits & Audit Trails',
    desc: 'Built-in MyBatis slow query telemetry, Redis Lua rate limiting with local fallback, and admin action audit logs.',
  },
]

const eventFormats = [
  { label: 'Concerts & Livehouse', image: '/posters/poster-indie-live.jpg', city: 'Shenzhen' },
  { label: 'Open-Air Festivals', image: '/posters/poster-outdoor-fest.jpg', city: 'Hong Kong' },
  { label: 'Tech Conferences', image: '/posters/poster-tech-conf.jpg', city: 'Singapore' },
  { label: 'Exhibitions & Theater', image: '/posters/poster-art-fair.jpg', city: 'Shanghai' },
]

function handleStartCreating() {
  if (auth.isAdmin) {
    router.push('/admin')
  } else {
    router.push({ name: 'auth', query: { redirect: '/admin' } })
  }
}
</script>

<template>
  <div class="bg-[var(--eb-bg)]">
    <!-- Hero Band modeled on Online Event Management Software | Eventbrite -->
    <section class="bg-[var(--eb-sunken)] py-14 sm:py-20">
      <div class="eb-container grid items-center gap-10 lg:grid-cols-12">
        <div class="lg:col-span-6">
          <span class="eb-organizer-eyebrow text-[13px] font-bold uppercase tracking-[0.08em]">
            ORGANIZER PLATFORM
          </span>
          <h1 class="mt-3 mb-0 text-[36px] font-extrabold leading-[1.08] tracking-[-0.03em] text-black sm:text-[52px]">
            Online Event Management Software to Grow Your Events
          </h1>
          <p class="mt-5 mb-0 max-w-xl text-[16px] leading-relaxed text-[#39364f]">
            Publish multi-tier events in minutes, settle globally in 7 currencies, verify QR passes at the gate, and keep every order reconciled with transactional precision.
          </p>

          <div class="mt-8 flex flex-wrap items-center gap-3.5">
            <button
              type="button"
              class="h-12 cursor-pointer rounded-full border-0 bg-[var(--eb-cta)] px-7 text-[15px] font-bold text-white transition hover:bg-[var(--eb-cta-hover)]"
              @click="handleStartCreating"
            >
              {{ auth.isAdmin ? 'Open Organizer Console' : 'Get started for free' }}
            </button>
            <button
              type="button"
              class="h-12 cursor-pointer rounded-full border-0 bg-white px-7 text-[15px] font-bold text-[#161719] shadow-xs transition hover:bg-[#f8f7fa]"
              @click="router.push('/')"
            >
              Browse live events
            </button>
          </div>
        </div>

        <div class="lg:col-span-6">
          <div class="overflow-hidden rounded-[20px] bg-[#161719] shadow-[0_18px_42px_rgba(25,22,19,0.14)]">
            <img
              src="/posters/poster-outdoor-fest.jpg"
              alt="Event organizers managing live festival"
              class="h-[280px] w-full object-cover sm:h-[380px]"
            />
          </div>
        </div>
      </div>
    </section>

    <!-- All the Organizer Tools You Need -->
    <section class="eb-container py-16">
      <div class="max-w-2xl">
        <h2 class="m-0 text-[30px] font-extrabold leading-[1.12] tracking-[-0.025em] text-[#161719] sm:text-[38px]">
          All the Organizer Tools You Need to Manage Your Event
        </h2>
        <p class="mt-3 mb-0 text-[15px] leading-relaxed text-[#585163]">
          Built as a resilient Spring Boot + PostgreSQL modular monolith—zero bloated middleware, complete transactional safety from checkout to check-in.
        </p>
      </div>

      <div class="mt-10 grid gap-5 sm:grid-cols-2 lg:grid-cols-3">
        <div
          v-for="tool in coreTools"
          :key="tool.title"
          class="rounded-[16px] bg-white p-6 shadow-[0_1px_3px_rgba(25,22,19,0.04)] transition hover:shadow-[0_8px_24px_rgba(25,22,19,0.08)]"
        >
          <div class="flex h-11 w-11 items-center justify-center rounded-xl bg-[#fff2ee] text-[#d1410c]">
            <component :is="tool.icon" class="h-5 w-5" />
          </div>
          <h3 class="mt-4 mb-0 text-[17px] font-extrabold tracking-[-0.015em] text-[#161719]">
            {{ tool.title }}
          </h3>
          <p class="mt-2 mb-0 text-[14px] leading-relaxed text-[#585163]">
            {{ tool.desc }}
          </p>
        </div>
      </div>
    </section>

    <!-- Solutions for Events of All Kinds -->
    <section class="bg-[var(--eb-sunken)] py-16">
      <div class="eb-container">
        <div class="mb-8 flex flex-wrap items-end justify-between gap-4">
          <h2 class="m-0 text-[28px] font-extrabold tracking-[-0.025em] text-[#161719] sm:text-[34px]">
            Solutions for events of all kinds and sizes
          </h2>
          <button
            type="button"
            class="cursor-pointer border-0 bg-transparent p-0 text-[14px] font-bold text-[#d1410c] hover:underline"
            @click="router.push('/')"
          >
            See all live listings →
          </button>
        </div>

        <div class="grid gap-5 sm:grid-cols-2 lg:grid-cols-4">
          <div
            v-for="fmt in eventFormats"
            :key="fmt.label"
            class="group cursor-pointer overflow-hidden rounded-[16px] bg-white shadow-[0_2px_8px_rgba(25,22,19,0.05)]"
            @click="router.push({ name: 'discover', query: { city: fmt.city } })"
          >
            <div class="aspect-[16/10] overflow-hidden bg-[#161719]">
              <img
                :src="fmt.image"
                :alt="fmt.label"
                class="h-full w-full object-cover transition duration-500 group-hover:scale-105"
              />
            </div>
            <div class="p-4">
              <p class="m-0 text-[15px] font-bold text-[#161719]">{{ fmt.label }}</p>
              <p class="mt-1 mb-0 text-[12px] text-[#585163]">Explore events in {{ fmt.city }}</p>
            </div>
          </div>
        </div>
      </div>
    </section>

    <!-- Bottom CTA Card -->
    <section class="eb-container py-16">
      <div class="flex flex-col items-start justify-between gap-8 rounded-[20px] bg-[#161719] p-8 text-white sm:p-12 lg:flex-row lg:items-center">
        <div class="max-w-xl">
          <h2 class="m-0 text-[28px] font-extrabold leading-[1.15] tracking-[-0.02em] sm:text-[36px]">
            Ready to launch your next event?
          </h2>
          <ul class="m-0 mt-4 flex list-none flex-wrap gap-x-6 gap-y-2 p-0 text-[14px] text-white/80">
            <li class="flex items-center gap-1.5">
              <Check class="h-4 w-4 text-[#ceff58]" />
              <span>Instant CSV catalog upload</span>
            </li>
            <li class="flex items-center gap-1.5">
              <Check class="h-4 w-4 text-[#ceff58]" />
              <span>Real-time FX settlement</span>
            </li>
            <li class="flex items-center gap-1.5">
              <Check class="h-4 w-4 text-[#ceff58]" />
              <span>Zero-oversell guarantee</span>
            </li>
          </ul>
        </div>
        <button
          type="button"
          class="h-12 shrink-0 cursor-pointer rounded-full border-0 bg-[#ff5010] px-7 text-[15px] font-bold text-white transition hover:bg-[#d1410c]"
          @click="handleStartCreating"
        >
          {{ auth.isAdmin ? 'Go to Organizer Console' : 'Sign in to Organizer Console' }}
        </button>
      </div>
    </section>
  </div>
</template>

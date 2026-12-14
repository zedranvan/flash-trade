<script setup lang="ts">
import { useRouter } from 'vue-router'
import { useAuthStore } from '../stores/auth'
import { useI18n } from '../stores/i18n'

const router = useRouter()
const auth = useAuthStore()
const { t } = useI18n()

function openOrganizer() {
  if (auth.isAdmin) {
    router.push('/admin')
  } else {
    router.push('/organizer')
  }
}
</script>

<template>
  <footer class="border-t border-black/[0.07] bg-[var(--eb-sunken)] text-[#161719]">
    <div class="eb-container py-12">
      <div class="grid gap-10 sm:grid-cols-2 lg:grid-cols-4">
        <div class="space-y-3 lg:col-span-2">
          <div class="flex items-center gap-1.5 text-[20px] font-extrabold tracking-[-0.04em] text-[var(--eb-accent)]">
            <svg viewBox="0 0 24 24" class="h-5 w-5 shrink-0" aria-hidden="true">
              <path
                d="M5 17.5 C7.2 9.5 11.4 7.4 13.4 11 C15 13.8 11.2 15.8 14 18.2 C16.3 20.1 19.2 14.2 20.8 8.2"
                fill="none"
                stroke="#ff5010"
                stroke-width="3.4"
                stroke-linecap="round"
              />
            </svg>
            <span>flashtrade</span>
          </div>
          <p class="m-0 max-w-md text-[13px] leading-relaxed text-[#585163]">
            {{ t('footerDesc') }}
          </p>
        </div>

        <div>
          <h3 class="m-0 text-[12px] font-bold uppercase tracking-[0.06em] text-[#585163]">{{ t('exploreTitle') }}</h3>
          <ul class="m-0 mt-3 list-none space-y-2 p-0 text-[14px] font-medium">
            <li>
              <router-link to="/" class="transition hover:text-[var(--eb-cta)]">{{ t('findEvents') }}</router-link>
            </li>
            <li>
              <router-link to="/wallet" class="transition hover:text-[var(--eb-cta)]">{{ t('myTicketsOrders') }}</router-link>
            </li>
            <li>
              <button
                type="button"
                class="cursor-pointer border-0 bg-transparent p-0 text-[14px] font-medium text-[#161719] transition hover:text-[var(--eb-cta)]"
                @click="openOrganizer"
              >
                {{ t('organizerConsole') }}
              </button>
            </li>
          </ul>
        </div>

        <div>
          <h3 class="m-0 text-[12px] font-bold uppercase tracking-[0.06em] text-[#585163]">{{ t('forOrganizersTitle') }}</h3>
          <ul class="m-0 mt-3 list-none space-y-2 p-0 text-[13px] text-[#585163]">
            <li>{{ t('orgFeature1') }}</li>
            <li>{{ t('orgFeature2') }}</li>
            <li>{{ t('orgFeature3') }}</li>
          </ul>
        </div>
      </div>

      <div class="mt-10 flex flex-wrap items-center justify-between gap-4 border-t border-black/[0.07] pt-6 text-[12px] text-[#585163]">
        <span>© 2026 FlashTrade</span>
        <span>Terms · Privacy · Help Center</span>
      </div>
    </div>
  </footer>
</template>

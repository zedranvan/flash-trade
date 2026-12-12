<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { ArrowLeft } from '@element-plus/icons-vue'
import { useAuthStore } from '../stores/auth'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const mode = ref<'login' | 'register'>(route.query.mode === 'register' ? 'register' : 'login')
const form = reactive({
  username: '',
  password: '',
  displayName: '',
})

async function handleSubmit() {
  if (!form.username.trim() || !form.password.trim()) {
    ElMessage.warning('Please enter your username and password')
    return
  }
  try {
    if (mode.value === 'login') {
      await auth.login(form.username.trim(), form.password)
      ElMessage.success('Welcome back!')
    } else {
      await auth.register(form.username.trim(), form.password, form.displayName.trim() || form.username.trim())
      ElMessage.success('Account created successfully')
    }
    form.password = ''
    const redirect = typeof route.query.redirect === 'string' ? route.query.redirect : '/'
    router.push(redirect)
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : 'Authentication failed')
  }
}

async function demoAttendeeLogin() {
  try {
    await auth.login('alice', 'alice123')
    ElMessage.success('Signed in as Alice')
    const redirect = typeof route.query.redirect === 'string' ? route.query.redirect : '/'
    router.push(redirect)
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : 'Sign in failed')
  }
}
</script>

<template>
  <div class="flex min-h-screen flex-col bg-white text-[#161719]">
    <!-- Top minimal Back bar matching Eventbrite.html -->
    <div class="mx-auto flex w-full max-w-[1200px] items-center justify-between px-6 py-6">
      <button
        type="button"
        class="inline-flex cursor-pointer items-center gap-1.5 rounded-full border-0 bg-transparent px-3 py-2 text-[14px] font-semibold text-[#161719] transition hover:bg-black/[0.05]"
        @click="router.push('/')"
      >
        <ArrowLeft class="h-4 w-4" />
        <span>Back</span>
      </button>
    </div>

    <!-- Centered Editorial Auth Card (Zero admin clutter) -->
    <div class="mx-auto flex w-full max-w-[420px] flex-1 flex-col justify-center px-6 pb-16">
      <div class="mb-7">
        <div class="mb-5 flex items-center gap-1.5 text-[24px] font-extrabold tracking-[-0.04em] text-[#ff5010]">
          <svg viewBox="0 0 24 24" class="h-7 w-7 shrink-0" aria-hidden="true">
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

        <h1 class="m-0 text-[30px] font-extrabold leading-[1.15] tracking-[-0.03em] text-[#161719]">
          {{ mode === 'login' ? 'Continue to FlashTrade' : 'Create your account' }}
        </h1>
        <p class="mt-2 mb-0 text-[14px] leading-relaxed text-[#585163]">
          {{
            mode === 'login'
              ? 'Enter your credentials to sign in and manage your tickets.'
              : 'Create a free account to reserve tickets, join waitlists, and access QR passes.'
          }}
        </p>
      </div>

      <form class="space-y-4" @submit.prevent="handleSubmit">
        <div>
          <label class="mb-1.5 block text-[12px] font-bold text-[#39364f]">Username</label>
          <input
            v-model="form.username"
            type="text"
            autocomplete="username"
            placeholder="e.g. alice"
            class="h-12 w-full rounded-[8px] border border-[#dbdae3] bg-white px-4 text-[15px] text-[#161719] outline-none transition focus:border-[#161719] focus:ring-2 focus:ring-black/5"
          />
        </div>

        <div v-if="mode === 'register'">
          <label class="mb-1.5 block text-[12px] font-bold text-[#39364f]">Display Name</label>
          <input
            v-model="form.displayName"
            type="text"
            placeholder="How your name appears on tickets"
            class="h-12 w-full rounded-[8px] border border-[#dbdae3] bg-white px-4 text-[15px] text-[#161719] outline-none transition focus:border-[#161719] focus:ring-2 focus:ring-black/5"
          />
        </div>

        <div>
          <label class="mb-1.5 block text-[12px] font-bold text-[#39364f]">Password</label>
          <input
            v-model="form.password"
            type="password"
            autocomplete="current-password"
            placeholder="Enter your password"
            class="h-12 w-full rounded-[8px] border border-[#dbdae3] bg-white px-4 text-[15px] text-[#161719] outline-none transition focus:border-[#161719] focus:ring-2 focus:ring-black/5"
          />
        </div>

        <button
          type="submit"
          :disabled="auth.loading"
          class="mt-2 h-12 w-full cursor-pointer rounded-[6px] border-0 bg-[#d1410c] text-[15px] font-bold text-white transition hover:bg-[#9f2c15] disabled:opacity-60"
        >
          {{ auth.loading ? 'Please wait...' : mode === 'login' ? 'Continue' : 'Create account' }}
        </button>
      </form>

      <div class="my-6 flex items-center gap-3">
        <span class="h-px flex-1 bg-[#eae8e1]" />
        <span class="text-[12px] font-semibold text-[#6f7287]">or</span>
        <span class="h-px flex-1 bg-[#eae8e1]" />
      </div>

      <div class="space-y-3">
        <button
          type="button"
          class="flex h-11 w-full cursor-pointer items-center justify-center rounded-[6px] border border-[#dbdae3] bg-white text-[14px] font-semibold text-[#161719] transition hover:bg-[#f8f7fa]"
          @click="mode = mode === 'login' ? 'register' : 'login'"
        >
          {{ mode === 'login' ? 'Create a new account' : 'Already have an account? Sign in' }}
        </button>

        <button
          type="button"
          class="flex h-11 w-full cursor-pointer items-center justify-center rounded-[6px] border border-[#dbdae3] bg-[#fafaf8] text-[13px] font-semibold text-[#39364f] transition hover:bg-[#f0efe9]"
          @click="demoAttendeeLogin"
        >
          Try instant demo attendee (alice)
        </button>
      </div>

      <p class="mt-8 mb-0 text-center text-[12px] leading-relaxed text-[#6f7287]">
        By continuing, you agree to FlashTrade's Terms of Service and acknowledge our Privacy Policy.
      </p>
    </div>

    <footer class="border-t border-[#eeedf2] py-5 text-center text-[12px] text-[#6f7287]">
      © 2026 FlashTrade Ticketing
    </footer>
  </div>
</template>

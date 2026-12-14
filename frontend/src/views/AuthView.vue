<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { ArrowLeft, Hide, View } from '@element-plus/icons-vue'
import { authApi } from '../api/client'
import { useAuthStore } from '../stores/auth'
import { useI18n } from '../stores/i18n'
import type { OAuthProviderInfo } from '../types'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const { locale } = useI18n()
const isZh = computed(() => locale.value === 'zh')

const mode = ref<'login' | 'register'>(route.query.mode === 'register' ? 'register' : 'login')
const showPassword = ref(false)
const oauthProviders = ref<OAuthProviderInfo[]>([])

const form = reactive({
  username: '',
  email: '',
  displayName: '',
  password: '',
  confirmPassword: '',
})

const redirectTarget = computed(() =>
  typeof route.query.redirect === 'string' && route.query.redirect.startsWith('/')
    ? route.query.redirect
    : '/'
)

onMounted(async () => {
  const oauthError = typeof route.query.oauth_error === 'string' ? route.query.oauth_error : ''
  if (oauthError) {
    ElMessage.error(oauthError)
    router.replace({ path: '/auth', query: { redirect: redirectTarget.value } })
  }

  const oauthToken = typeof route.query.oauth_token === 'string' ? route.query.oauth_token : ''
  if (oauthToken) {
    try {
      await auth.loginWithToken(oauthToken)
      ElMessage.success(isZh.value ? '第三方账号登录成功！' : 'Signed in successfully!')
      router.replace(redirectTarget.value)
      return
    } catch {
      ElMessage.error(isZh.value ? '登录凭证校验失败，请重试' : 'OAuth session invalid, please try again')
    }
  }

  try {
    oauthProviders.value = await authApi.oauthProviders()
  } catch {
    oauthProviders.value = []
  }
})

function startOAuth(provider: OAuthProviderInfo) {
  if (!provider.enabled) {
    ElMessage.info(
      isZh.value
        ? `${provider.displayName} 登录尚未在服务端配置 OAuth 密钥环境变量`
        : `${provider.displayName} OAuth is not configured on the server yet`
    )
    return
  }
  const target = `${provider.authorizeUrl}?redirect=${encodeURIComponent(redirectTarget.value)}`
  window.location.href = target
}

async function handleSubmit() {
  if (!form.username.trim() || !form.password.trim()) {
    ElMessage.warning(
      isZh.value ? '请输入账号与密码' : 'Please enter your username/email and password'
    )
    return
  }
  if (mode.value === 'register') {
    if (form.password.length < 6) {
      ElMessage.warning(isZh.value ? '密码长度至少为 6 位' : 'Password must be at least 6 characters')
      return
    }
    if (form.password !== form.confirmPassword) {
      ElMessage.warning(isZh.value ? '两次输入的密码不一致' : 'Passwords do not match')
      return
    }
  }
  try {
    if (mode.value === 'login') {
      await auth.login(form.username.trim(), form.password)
      ElMessage.success(isZh.value ? '欢迎回来！' : 'Welcome back!')
    } else {
      await auth.register(
        form.username.trim(),
        form.password,
        form.displayName.trim() || form.username.trim(),
        form.email.trim() || undefined
      )
      ElMessage.success(isZh.value ? '账号创建成功！' : 'Account created successfully')
    }
    form.password = ''
    form.confirmPassword = ''
    router.push(redirectTarget.value)
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : 'Authentication failed')
  }
}
</script>

<template>
  <div class="flex min-h-screen flex-col bg-white text-[#161719]">
    <div class="mx-auto flex w-full max-w-[1200px] items-center justify-between px-6 py-6">
      <button
        type="button"
        class="inline-flex cursor-pointer items-center gap-1.5 rounded-full border-0 bg-transparent px-3 py-2 text-[14px] font-semibold text-[#161719] transition hover:bg-black/[0.05]"
        @click="router.push('/')"
      >
        <ArrowLeft class="h-4 w-4" />
        <span>{{ isZh ? '返回首页' : 'Back' }}</span>
      </button>
    </div>

    <div class="mx-auto flex w-full max-w-[430px] flex-1 flex-col justify-center px-6 pb-16">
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
          {{
            mode === 'login'
              ? isZh ? '登录 FlashTrade' : 'Continue to FlashTrade'
              : isZh ? '创建你的账号' : 'Create your account'
          }}
        </h1>
        <p class="mt-2 mb-0 text-[14px] leading-relaxed text-[#585163]">
          {{
            mode === 'login'
              ? isZh
                ? '使用用户名、电子邮箱或第三方账号登录并管理你的电子票。'
                : 'Sign in with your username, email, or social account to manage your tickets.'
              : isZh
                ? '免费注册账号，即刻解锁购票、候补排队与电子票二维码核销。'
                : 'Create a free account to reserve tickets, join waitlists, and access QR passes.'
          }}
        </p>
      </div>

      <!-- OAuth 2.0 Quick Login Buttons -->
      <div v-if="oauthProviders.length" class="mb-5 space-y-2.5">
        <button
          v-for="p in oauthProviders"
          :key="p.provider"
          type="button"
          class="flex h-11 w-full cursor-pointer items-center justify-center gap-2.5 rounded-[8px] border border-[#dbdae3] bg-white px-4 text-[14px] font-semibold text-[#161719] transition hover:bg-[#f7f6f2]"
          :class="!p.enabled ? 'opacity-65' : ''"
          @click="startOAuth(p)"
        >
          <!-- Google Icon -->
          <svg v-if="p.provider === 'GOOGLE'" viewBox="0 0 24 24" class="h-4 w-4 shrink-0" aria-hidden="true">
            <path fill="#4285F4" d="M23.5 12.3c0-.8-.1-1.6-.2-2.3H12v4.5h6.5c-.3 1.5-1.1 2.8-2.4 3.6v3h3.9c2.3-2.1 3.5-5.2 3.5-8.8z" />
            <path fill="#34A853" d="M12 24c3.2 0 6-1.1 8-3l-3.9-3c-1.1.7-2.5 1.2-4.1 1.2-3.2 0-5.8-2.1-6.8-5H1.2v3.1C3.2 21.3 7.3 24 12 24z" />
            <path fill="#FBBC05" d="M5.2 14.2c-.2-.7-.4-1.5-.4-2.2s.1-1.5.4-2.2V6.7H1.2C.4 8.3 0 10.1 0 12s.4 3.7 1.2 5.3l4-3.1z" />
            <path fill="#EA4335" d="M12 4.8c1.8 0 3.4.6 4.6 1.8l3.5-3.5C18 1.1 15.2 0 12 0 7.3 0 3.2 2.7 1.2 6.7l4 3.1c1-2.9 3.6-5 6.8-5z" />
          </svg>
          <!-- GitHub Icon -->
          <svg v-else viewBox="0 0 24 24" class="h-4 w-4 shrink-0 fill-current" aria-hidden="true">
            <path d="M12 .5C5.65.5.5 5.65.5 12c0 5.08 3.29 9.39 7.86 10.91.58.11.79-.25.79-.56v-2.16c-3.2.7-3.87-1.36-3.87-1.36-.52-1.33-1.28-1.69-1.28-1.69-1.05-.72.08-.7.08-.7 1.16.08 1.77 1.19 1.77 1.19 1.03 1.77 2.7 1.26 3.36.96.1-.75.4-1.26.73-1.55-2.55-.29-5.23-1.28-5.23-5.68 0-1.26.45-2.28 1.19-3.09-.12-.29-.52-1.46.11-3.05 0 0 .97-.31 3.17 1.18a11.1 11.1 0 0 1 5.78 0c2.2-1.49 3.17-1.18 3.17-1.18.63 1.59.23 2.76.11 3.05.74.81 1.19 1.83 1.19 3.09 0 4.41-2.69 5.39-5.25 5.67.41.36.78 1.06.78 2.14v3.17c0 .31.21.67.8.56A11.51 11.51 0 0 0 23.5 12C23.5 5.65 18.35.5 12 .5z" />
          </svg>
          <span>
            {{ isZh ? `使用 ${p.displayName} 一键继续` : `Continue with ${p.displayName}` }}
          </span>
          <span
            v-if="!p.enabled"
            class="rounded-full bg-[#f1efe9] px-2 py-0.5 text-[10px] font-bold text-[#6f7287]"
          >
            {{ isZh ? '待配置密钥' : 'Setup env' }}
          </span>
        </button>

        <div class="my-5 flex items-center gap-3">
          <span class="h-px flex-1 bg-[#eae8e1]" />
          <span class="text-[12px] font-semibold text-[#6f7287]">
            {{ isZh ? '或使用账号密码' : 'or with password' }}
          </span>
          <span class="h-px flex-1 bg-[#eae8e1]" />
        </div>
      </div>

      <form class="space-y-4" @submit.prevent="handleSubmit">
        <div>
          <label class="mb-1.5 block text-[12px] font-bold text-[#39364f]">
            {{
              mode === 'login'
                ? isZh ? '用户名或电子邮箱' : 'Username or Email'
                : isZh ? '用户名（3~32 位）' : 'Username (3-32 chars)'
            }}
          </label>
          <input
            v-model="form.username"
            type="text"
            autocomplete="username"
            :placeholder="mode === 'login' ? (isZh ? '输入用户名或邮箱' : 'alice or alice@example.com') : 'e.g. alice'"
            class="h-12 w-full rounded-[8px] border border-[#dbdae3] bg-white px-4 text-[15px] text-[#161719] outline-none transition focus:border-[#161719] focus:ring-2 focus:ring-black/5"
          />
        </div>

        <div v-if="mode === 'register'">
          <label class="mb-1.5 block text-[12px] font-bold text-[#39364f]">
            {{ isZh ? '电子邮箱（推荐填写，支持邮箱登录与电子票回执）' : 'Email address (optional)' }}
          </label>
          <input
            v-model="form.email"
            type="email"
            autocomplete="email"
            placeholder="you@example.com"
            class="h-12 w-full rounded-[8px] border border-[#dbdae3] bg-white px-4 text-[15px] text-[#161719] outline-none transition focus:border-[#161719] focus:ring-2 focus:ring-black/5"
          />
        </div>

        <div v-if="mode === 'register'">
          <label class="mb-1.5 block text-[12px] font-bold text-[#39364f]">
            {{ isZh ? '显示昵称' : 'Display Name' }}
          </label>
          <input
            v-model="form.displayName"
            type="text"
            :placeholder="isZh ? '将显示在你的电子票凭证上' : 'How your name appears on tickets'"
            class="h-12 w-full rounded-[8px] border border-[#dbdae3] bg-white px-4 text-[15px] text-[#161719] outline-none transition focus:border-[#161719] focus:ring-2 focus:ring-black/5"
          />
        </div>

        <div>
          <label class="mb-1.5 block text-[12px] font-bold text-[#39364f]">
            {{ isZh ? '密码' : 'Password' }}
          </label>
          <div class="relative">
            <input
              v-model="form.password"
              :type="showPassword ? 'text' : 'password'"
              :autocomplete="mode === 'login' ? 'current-password' : 'new-password'"
              :placeholder="isZh ? '请输入密码（至少 6 位）' : 'Enter your password (min 6 chars)'"
              class="h-12 w-full rounded-[8px] border border-[#dbdae3] bg-white pr-11 pl-4 text-[15px] text-[#161719] outline-none transition focus:border-[#161719] focus:ring-2 focus:ring-black/5"
            />
            <button
              type="button"
              class="absolute top-1/2 right-3 -translate-y-1/2 cursor-pointer border-0 bg-transparent p-1 text-[#6f7287] hover:text-[#161719]"
              @click="showPassword = !showPassword"
            >
              <Hide v-if="showPassword" class="h-4 w-4" />
              <View v-else class="h-4 w-4" />
            </button>
          </div>
        </div>

        <div v-if="mode === 'register'">
          <label class="mb-1.5 block text-[12px] font-bold text-[#39364f]">
            {{ isZh ? '确认密码' : 'Confirm Password' }}
          </label>
          <input
            v-model="form.confirmPassword"
            :type="showPassword ? 'text' : 'password'"
            autocomplete="new-password"
            :placeholder="isZh ? '请再次输入密码' : 'Re-enter your password'"
            class="h-12 w-full rounded-[8px] border border-[#dbdae3] bg-white px-4 text-[15px] text-[#161719] outline-none transition focus:border-[#161719] focus:ring-2 focus:ring-black/5"
          />
        </div>

        <button
          type="submit"
          :disabled="auth.loading"
          class="mt-2 h-12 w-full cursor-pointer rounded-[6px] border-0 bg-[#d1410c] text-[15px] font-bold text-white transition hover:bg-[#9f2c15] disabled:opacity-60"
        >
          {{
            auth.loading
              ? isZh ? '处理中...' : 'Please wait...'
              : mode === 'login'
                ? isZh ? '立即登录' : 'Continue'
                : isZh ? '注册并登录' : 'Create account'
          }}
        </button>
      </form>

      <div class="mt-5">
        <button
          type="button"
          class="flex h-11 w-full cursor-pointer items-center justify-center rounded-[6px] border border-[#dbdae3] bg-white text-[14px] font-semibold text-[#161719] transition hover:bg-canvas"
          @click="mode = mode === 'login' ? 'register' : 'login'"
        >
          {{
            mode === 'login'
              ? isZh ? '还没有账号？立即注册' : 'Create a new account'
              : isZh ? '已有账号？返回登录' : 'Already have an account? Sign in'
          }}
        </button>
      </div>

      <p class="mt-8 mb-0 text-center text-[12px] leading-relaxed text-[#6f7287]">
        {{
          isZh
            ? '继续操作即表示你同意 FlashTrade 服务条款与隐私政策。'
            : "By continuing, you agree to FlashTrade's Terms of Service and acknowledge our Privacy Policy."
        }}
      </p>
    </div>

    <footer class="border-t border-line py-5 text-center text-[12px] text-[#6f7287]">
      © 2026 FlashTrade Ticketing
    </footer>
  </div>
</template>

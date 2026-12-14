<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { authApi } from '../api/client'
import { useAuthStore } from '../stores/auth'
import { useI18n } from '../stores/i18n'
import BaseBadge from '../components/base/BaseBadge.vue'
import BaseButton from '../components/base/BaseButton.vue'
import BaseCard from '../components/base/BaseCard.vue'
import type { UserProfile } from '../types'

const router = useRouter()
const auth = useAuthStore()
const { locale } = useI18n()
const isZh = computed(() => locale.value === 'zh')

const loading = ref(true)
const savingProfile = ref(false)
const savingPassword = ref(false)
const profile = ref<UserProfile | null>(null)

const profileForm = reactive({
  displayName: '',
  email: '',
  avatarUrl: '',
  bio: '',
})

const pwdForm = reactive({
  currentPassword: '',
  newPassword: '',
  confirmPassword: '',
})

const initials = computed(() => {
  const src = profileForm.displayName || profile.value?.username || 'FT'
  return src.trim().slice(0, 2).toUpperCase()
})

async function loadProfile() {
  if (!auth.isLoggedIn) {
    router.replace('/auth?redirect=/profile')
    return
  }
  loading.value = true
  try {
    const res = await authApi.getProfile()
    profile.value = res
    profileForm.displayName = res.displayName || ''
    profileForm.email = res.email || ''
    profileForm.avatarUrl = res.avatarUrl || ''
    profileForm.bio = res.bio || ''
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : 'Failed to load profile')
  } finally {
    loading.value = false
  }
}

async function handleSaveProfile() {
  savingProfile.value = true
  try {
    const updated = await authApi.updateProfile({
      displayName: profileForm.displayName.trim(),
      email: profileForm.email.trim(),
      avatarUrl: profileForm.avatarUrl.trim(),
      bio: profileForm.bio.trim(),
    })
    profile.value = updated
    await auth.bootstrap(true)
    ElMessage.success(isZh.value ? '个人资料已更新' : 'Profile updated successfully')
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : 'Update failed')
  } finally {
    savingProfile.value = false
  }
}

async function handleChangePassword() {
  if (pwdForm.newPassword.length < 6) {
    ElMessage.warning(isZh.value ? '新密码长度至少为 6 位' : 'New password must be at least 6 characters')
    return
  }
  if (pwdForm.newPassword !== pwdForm.confirmPassword) {
    ElMessage.warning(isZh.value ? '两次输入的新密码不一致' : 'New passwords do not match')
    return
  }
  savingPassword.value = true
  try {
    await authApi.changePassword({
      currentPassword: pwdForm.currentPassword || undefined,
      newPassword: pwdForm.newPassword,
    })
    pwdForm.currentPassword = ''
    pwdForm.newPassword = ''
    pwdForm.confirmPassword = ''
    await loadProfile()
    ElMessage.success(isZh.value ? '密码已更新' : 'Password updated')
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : 'Password update failed')
  } finally {
    savingPassword.value = false
  }
}

onMounted(loadProfile)
</script>

<template>
  <div class="min-h-[calc(100vh-68px)] bg-canvas py-10">
    <div class="eb-container max-w-[820px]">
      <div class="mb-6">
        <p class="m-0 text-[12px] font-extrabold uppercase tracking-[0.08em] text-brand">
          {{ isZh ? '个人中心与安全' : 'ACCOUNT SETTINGS' }}
        </p>
        <h1 class="mt-1 mb-0 text-[28px] font-extrabold tracking-[-0.02em] text-ink">
          {{ isZh ? '个人资料与登录方式' : 'Profile & Sign-In Security' }}
        </h1>
      </div>

      <div v-if="loading" class="py-16 text-center text-[14px] text-ink-3">
        {{ isZh ? '正在加载账号信息...' : 'Loading account settings...' }}
      </div>

      <div v-else-if="profile" class="space-y-6">
        <!-- Identity Header -->
        <BaseCard>
          <div class="flex flex-wrap items-center gap-4">
            <img
              v-if="profileForm.avatarUrl"
              :src="profileForm.avatarUrl"
              :alt="profileForm.displayName"
              class="h-16 w-16 rounded-full border border-line object-cover"
            />
            <div
              v-else
              class="flex h-16 w-16 items-center justify-center rounded-full bg-brand text-[20px] font-black text-white"
            >
              {{ initials }}
            </div>
            <div class="min-w-0 flex-1">
              <div class="flex flex-wrap items-center gap-2">
                <h2 class="m-0 text-[20px] font-extrabold text-ink">{{ profile.displayName }}</h2>
                <BaseBadge :tone="profile.role === 'ADMIN' ? 'brand' : 'neutral'">{{ profile.role }}</BaseBadge>
                <BaseBadge v-for="p in profile.linkedProviders" :key="p" tone="highlight">
                  {{ p }} Linked
                </BaseBadge>
              </div>
              <p class="mt-1 mb-0 text-[13px] text-ink-3">
                @{{ profile.username }}
                <span v-if="profile.email"> · {{ profile.email }}</span>
              </p>
            </div>
          </div>
        </BaseCard>

        <!-- Profile Editor -->
        <BaseCard>
          <h2 class="m-0 text-[17px] font-extrabold text-ink">
            {{ isZh ? '基本信息' : 'Basic Information' }}
          </h2>
          <p class="mt-1 mb-5 text-[13px] text-ink-3">
            {{ isZh ? '设置你的电子邮箱后，可直接用邮箱登录，并自动带入购票结账信息。' : 'Adding an email enables email sign-in and pre-fills ticket checkout.' }}
          </p>

          <form class="space-y-4" @submit.prevent="handleSaveProfile">
            <div class="grid gap-4 sm:grid-cols-2">
              <div>
                <label class="mb-1.5 block text-[12px] font-bold text-ink-2">
                  {{ isZh ? '显示昵称' : 'Display Name' }}
                </label>
                <input
                  v-model="profileForm.displayName"
                  type="text"
                  required
                  class="h-11 w-full rounded-[10px] border border-line bg-surface px-3.5 text-[14px] text-ink outline-none focus:border-ink"
                />
              </div>
              <div>
                <label class="mb-1.5 block text-[12px] font-bold text-ink-2">
                  {{ isZh ? '电子邮箱' : 'Email Address' }}
                </label>
                <input
                  v-model="profileForm.email"
                  type="email"
                  placeholder="you@example.com"
                  class="h-11 w-full rounded-[10px] border border-line bg-surface px-3.5 text-[14px] text-ink outline-none focus:border-ink"
                />
              </div>
            </div>

            <div>
              <label class="mb-1.5 block text-[12px] font-bold text-ink-2">
                {{ isZh ? '头像图片链接（URL）' : 'Avatar Image URL' }}
              </label>
              <input
                v-model="profileForm.avatarUrl"
                type="url"
                placeholder="https://..."
                class="h-11 w-full rounded-[10px] border border-line bg-surface px-3.5 text-[14px] text-ink outline-none focus:border-ink"
              />
            </div>

            <div>
              <label class="mb-1.5 block text-[12px] font-bold text-ink-2">
                {{ isZh ? '个人简介' : 'Bio' }}
              </label>
              <textarea
                v-model="profileForm.bio"
                rows="3"
                maxlength="300"
                :placeholder="isZh ? '介绍一下自己（选填，最多 300 字）' : 'Tell organizers or friends a bit about yourself (optional)'"
                class="w-full rounded-[10px] border border-line bg-surface p-3.5 text-[14px] text-ink outline-none focus:border-ink"
              />
            </div>

            <div class="flex justify-end">
              <BaseButton type="submit" :loading="savingProfile">
                {{ isZh ? '保存资料' : 'Save changes' }}
              </BaseButton>
            </div>
          </form>
        </BaseCard>

        <!-- Password Security -->
        <BaseCard>
          <h2 class="m-0 text-[17px] font-extrabold text-ink">
            {{
              profile.hasPassword
                ? isZh ? '修改登录密码' : 'Change Password'
                : isZh ? '设置本地登录密码' : 'Set Local Password'
            }}
          </h2>
          <p class="mt-1 mb-5 text-[13px] text-ink-3">
            {{
              profile.hasPassword
                ? isZh ? '为了账号安全，修改密码前需验证当前密码。' : 'Verify your current password before setting a new one.'
                : isZh ? '你当前通过第三方 OAuth 注册，设置密码后也可直接使用用户名/邮箱登录。' : 'You signed up via OAuth. Setting a password lets you sign in with username/email too.'
            }}
          </p>

          <form class="space-y-4" @submit.prevent="handleChangePassword">
            <div v-if="profile.hasPassword">
              <label class="mb-1.5 block text-[12px] font-bold text-ink-2">
                {{ isZh ? '当前密码' : 'Current Password' }}
              </label>
              <input
                v-model="pwdForm.currentPassword"
                type="password"
                required
                class="h-11 w-full rounded-[10px] border border-line bg-surface px-3.5 text-[14px] text-ink outline-none focus:border-ink"
              />
            </div>
            <div class="grid gap-4 sm:grid-cols-2">
              <div>
                <label class="mb-1.5 block text-[12px] font-bold text-ink-2">
                  {{ isZh ? '新密码（至少 6 位）' : 'New Password (min 6 chars)' }}
                </label>
                <input
                  v-model="pwdForm.newPassword"
                  type="password"
                  required
                  class="h-11 w-full rounded-[10px] border border-line bg-surface px-3.5 text-[14px] text-ink outline-none focus:border-ink"
                />
              </div>
              <div>
                <label class="mb-1.5 block text-[12px] font-bold text-ink-2">
                  {{ isZh ? '确认新密码' : 'Confirm New Password' }}
                </label>
                <input
                  v-model="pwdForm.confirmPassword"
                  type="password"
                  required
                  class="h-11 w-full rounded-[10px] border border-line bg-surface px-3.5 text-[14px] text-ink outline-none focus:border-ink"
                />
              </div>
            </div>
            <div class="flex justify-end">
              <BaseButton type="submit" variant="secondary" :loading="savingPassword">
                {{ isZh ? '更新密码' : 'Update password' }}
              </BaseButton>
            </div>
          </form>
        </BaseCard>
      </div>
    </div>
  </div>
</template>

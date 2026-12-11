<script setup lang="ts">
import { reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '../stores/auth'

const auth = useAuthStore()
const mode = ref<'login' | 'register'>('login')
const form = reactive({
  username: '',
  password: '',
  displayName: '',
})

async function handleSubmit() {
  if (!form.username.trim() || !form.password.trim()) {
    ElMessage.warning('Please enter username and password')
    return
  }
  try {
    if (mode.value === 'login') {
      await auth.login(form.username.trim(), form.password)
      ElMessage.success('Welcome back!')
    } else {
      await auth.register(form.username.trim(), form.password, form.displayName.trim() || form.username.trim())
      ElMessage.success('Account created & signed in')
    }
    form.password = ''
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : 'Authentication failed')
  }
}

async function quickLogin(username: string, password: string) {
  try {
    await auth.login(username, password)
    ElMessage.success(`Signed in as ${username}`)
  } catch (err) {
    ElMessage.error(err instanceof Error ? err.message : 'Sign in failed')
  }
}
</script>

<template>
  <el-dialog
    v-model="auth.authDialogOpen"
    width="420px"
    align-center
    :title="mode === 'login' ? 'Sign in to FlashTrade' : 'Create your account'"
  >
    <div class="mb-5 grid grid-cols-2 rounded-full bg-[#f5f5f0] p-1">
      <button
        type="button"
        class="h-9 cursor-pointer rounded-full border-0 text-[13px] font-bold transition"
        :class="mode === 'login' ? 'bg-white text-[#161719] shadow-xs' : 'bg-transparent text-[#585163]'"
        @click="mode = 'login'"
      >
        Sign in
      </button>
      <button
        type="button"
        class="h-9 cursor-pointer rounded-full border-0 text-[13px] font-bold transition"
        :class="mode === 'register' ? 'bg-white text-[#161719] shadow-xs' : 'bg-transparent text-[#585163]'"
        @click="mode = 'register'"
      >
        Create account
      </button>
    </div>

    <form class="space-y-4" @submit.prevent="handleSubmit">
      <div>
        <label class="mb-1.5 block text-[12px] font-bold text-[#39364f]">Username</label>
        <input
          v-model="form.username"
          type="text"
          placeholder="Enter username"
          class="h-11 w-full rounded-[10px] border border-[#e2ded5] bg-[#faf9f5] px-3.5 text-[14px] text-[#161719] outline-none transition focus:border-[#161719] focus:bg-white"
        />
      </div>

      <div v-if="mode === 'register'">
        <label class="mb-1.5 block text-[12px] font-bold text-[#39364f]">Display Name</label>
        <input
          v-model="form.displayName"
          type="text"
          placeholder="Optional public name"
          class="h-11 w-full rounded-[10px] border border-[#e2ded5] bg-[#faf9f5] px-3.5 text-[14px] text-[#161719] outline-none transition focus:border-[#161719] focus:bg-white"
        />
      </div>

      <div>
        <label class="mb-1.5 block text-[12px] font-bold text-[#39364f]">Password</label>
        <input
          v-model="form.password"
          type="password"
          placeholder="Enter password"
          class="h-11 w-full rounded-[10px] border border-[#e2ded5] bg-[#faf9f5] px-3.5 text-[14px] text-[#161719] outline-none transition focus:border-[#161719] focus:bg-white"
        />
      </div>

      <button
        type="submit"
        :disabled="auth.loading"
        class="h-11 w-full cursor-pointer rounded-full border-0 bg-[var(--eb-cta)] text-[14px] font-bold text-white transition hover:bg-[var(--eb-cta-hover)] disabled:opacity-60"
      >
        {{ auth.loading ? 'Please wait...' : mode === 'login' ? 'Sign in' : 'Create account' }}
      </button>
    </form>

    <div class="mt-6 border-t border-[#eeebe3] pt-4">
      <p class="mt-0 mb-2.5 text-[12px] font-semibold text-[#6f7287]">Quick demo access</p>
      <div class="grid grid-cols-2 gap-2.5">
        <button
          type="button"
          class="h-9 cursor-pointer rounded-full border border-[#e2ded5] bg-white px-3 text-[12px] font-bold text-[#161719] transition hover:bg-[#f5f5f0]"
          @click="quickLogin('alice', 'alice123')"
        >
          Attendee (alice)
        </button>
        <button
          type="button"
          class="h-9 cursor-pointer rounded-full border border-[#ff5010]/30 bg-[#fff2ee] px-3 text-[12px] font-bold text-[#d1410c] transition hover:bg-[#ffe4db]"
          @click="quickLogin('admin', 'admin123')"
        >
          Organizer (admin)
        </button>
      </div>
    </div>
  </el-dialog>
</template>

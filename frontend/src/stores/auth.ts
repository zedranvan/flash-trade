import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import { authApi, getToken, setToken } from '../api/client'
import type { AuthUser } from '../types'

export const useAuthStore = defineStore('auth', () => {
  const user = ref<AuthUser | null>(null)
  const bootstrapped = ref(false)
  const authDialogOpen = ref(false)
  const loading = ref(false)

  const isLoggedIn = computed(() => Boolean(user.value))
  const isAdmin = computed(() => user.value?.role === 'ADMIN')

  async function bootstrap() {
    if (bootstrapped.value) return
    bootstrapped.value = true
    if (!getToken()) {
      user.value = null
      return
    }
    try {
      user.value = await authApi.me()
    } catch {
      setToken(null)
      user.value = null
    }
  }

  async function login(username: string, password: string) {
    loading.value = true
    try {
      const res = await authApi.login(username, password)
      setToken(res.token)
      user.value = {
        userId: res.userId,
        username: res.username,
        displayName: res.displayName,
        role: res.role,
      }
      authDialogOpen.value = false
    } finally {
      loading.value = false
    }
  }

  async function register(username: string, password: string, displayName: string) {
    loading.value = true
    try {
      const res = await authApi.register(username, password, displayName)
      setToken(res.token)
      user.value = {
        userId: res.userId,
        username: res.username,
        displayName: res.displayName,
        role: res.role,
      }
      authDialogOpen.value = false
    } finally {
      loading.value = false
    }
  }

  function logout() {
    setToken(null)
    user.value = null
  }

  function openAuthDialog() {
    authDialogOpen.value = true
  }

  return {
    user,
    bootstrapped,
    authDialogOpen,
    loading,
    isLoggedIn,
    isAdmin,
    bootstrap,
    login,
    register,
    logout,
    openAuthDialog,
  }
})

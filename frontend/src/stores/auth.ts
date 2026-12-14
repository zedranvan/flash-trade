import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import router from '../router'
import { authApi, getToken, setToken } from '../api/client'
import type { AuthUser } from '../types'

export const useAuthStore = defineStore('auth', () => {
  const user = ref<AuthUser | null>(null)
  const bootstrapped = ref(false)
  const authDialogOpen = ref(false)
  const loading = ref(false)

  const isLoggedIn = computed(() => Boolean(user.value))
  const isAdmin = computed(() => user.value?.role === 'ADMIN')

  async function bootstrap(force = false) {
    if (bootstrapped.value && !force) return
    bootstrapped.value = true
    if (!getToken()) {
      user.value = null
      return
    }
    try {
      const profile = await authApi.getProfile()
      user.value = {
        userId: profile.userId,
        username: profile.username,
        displayName: profile.displayName,
        role: profile.role,
        email: profile.email,
        avatarUrl: profile.avatarUrl,
      }
    } catch {
      try {
        user.value = await authApi.me()
      } catch {
        setToken(null)
        user.value = null
      }
    }
  }

  async function loginWithToken(token: string) {
    setToken(token)
    await bootstrap(true)
    authDialogOpen.value = false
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
        email: res.email,
        avatarUrl: res.avatarUrl,
      }
      authDialogOpen.value = false
    } finally {
      loading.value = false
    }
  }

  async function register(username: string, password: string, displayName: string, email?: string) {
    loading.value = true
    try {
      const res = await authApi.register(username, password, displayName, email)
      setToken(res.token)
      user.value = {
        userId: res.userId,
        username: res.username,
        displayName: res.displayName,
        role: res.role,
        email: res.email,
        avatarUrl: res.avatarUrl,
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
    const currentPath = router.currentRoute.value.fullPath || '/'
    router.push({
      path: '/auth',
      query: currentPath.startsWith('/auth') ? undefined : { redirect: currentPath },
    })
  }

  return {
    user,
    bootstrapped,
    authDialogOpen,
    loading,
    isLoggedIn,
    isAdmin,
    bootstrap,
    loginWithToken,
    login,
    register,
    logout,
    openAuthDialog,
  }
})

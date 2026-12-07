import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import { adminLogin } from '@/api/auth'
import { ADMIN_PROFILE_KEY, ADMIN_TOKEN_KEY, clearSession, setToken } from '@/api/http'
import type { AdminInfo, AdminLoginPayload } from '@/types/auth'

function readProfile(): AdminInfo | null {
  try {
    const raw = localStorage.getItem(ADMIN_PROFILE_KEY)
    if (!raw) return null
    return JSON.parse(raw) as AdminInfo
  } catch {
    return null
  }
}

export const useAuthStore = defineStore('auth', () => {
  const token = ref<string>(localStorage.getItem(ADMIN_TOKEN_KEY) ?? '')
  const admin = ref<AdminInfo | null>(readProfile())

  const isLoggedIn = computed(() => Boolean(token.value))
  const displayName = computed(() => admin.value?.realName || admin.value?.username || '管理员')
  const roleLabel = computed(() => {
    switch (admin.value?.role) {
      case 'SUPER_ADMIN':
        return '超级管理员'
      case 'OPERATOR':
        return '运营专员'
      case 'AUDITOR':
        return '内容审核员'
      default:
        return '管理员'
    }
  })

  async function login(payload: AdminLoginPayload): Promise<void> {
    const result = await adminLogin(payload)
    token.value = result.token
    admin.value = result.admin
    setToken(result.token)
    localStorage.setItem(ADMIN_PROFILE_KEY, JSON.stringify(result.admin))
  }

  function logout(): void {
    token.value = ''
    admin.value = null
    clearSession()
  }

  return {
    token,
    admin,
    isLoggedIn,
    displayName,
    roleLabel,
    login,
    logout,
  }
})

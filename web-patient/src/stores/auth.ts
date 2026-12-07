import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import { patientLogin } from '@/api/auth'
import { clearToken, getToken, setToken } from '@/api/http'
import type { LoginPayload, LoginResult } from '@/types'

export const useAuthStore = defineStore('auth', () => {
  const token = ref(getToken())
  const isLoggedIn = computed(() => Boolean(token.value))

  async function login(payload: LoginPayload): Promise<LoginResult> {
    const result = await patientLogin(payload)
    token.value = result.token
    setToken(result.token)
    return result
  }

  function syncToken(): void {
    token.value = getToken()
  }

  function logout(): void {
    token.value = ''
    clearToken()
  }

  return {
    token,
    isLoggedIn,
    login,
    syncToken,
    logout
  }
})

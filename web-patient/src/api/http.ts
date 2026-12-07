import axios, { type AxiosError, type AxiosRequestConfig } from 'axios'
import { showToast } from 'vant'
import router from '@/router'
import type { ApiResponse } from '@/types'

export const TOKEN_KEY = 'gp_patient_token'
export const API_BASE_URL = import.meta.env.VITE_API_BASE_URL || '/api/v1'

const service = axios.create({
  baseURL: API_BASE_URL,
  timeout: 15000,
  headers: {
    'Content-Type': 'application/json'
  }
})

export function getToken(): string {
  return localStorage.getItem(TOKEN_KEY) ?? ''
}

export function setToken(token: string): void {
  localStorage.setItem(TOKEN_KEY, token)
}

export function clearToken(): void {
  localStorage.removeItem(TOKEN_KEY)
}

export class ApiError extends Error {
  readonly code: number

  constructor(code: number, message: string) {
    super(message)
    this.name = 'ApiError'
    this.code = code
  }
}

let redirecting = false

function handleUnauthorized(): void {
  clearToken()
  const current = router.currentRoute.value
  if (redirecting || current.name === 'login') return
  redirecting = true
  showToast({ message: '登录已过期，请重新登录', position: 'bottom' })
  void router
    .replace({
      name: 'login',
      query: current.fullPath && current.fullPath !== '/' ? { redirect: current.fullPath } : undefined
    })
    .finally(() => {
      redirecting = false
    })
}

service.interceptors.request.use((config) => {
  const token = getToken()
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

service.interceptors.response.use(
  (response) => {
    const body = response.data as ApiResponse<unknown> | null
    if (body && typeof body.code === 'number') {
      if (body.code === 0) return body.data
      if (body.code === 40100) {
        handleUnauthorized()
        return Promise.reject(new ApiError(body.code, body.message || '登录已过期'))
      }
      return Promise.reject(new ApiError(body.code, body.message || '请求失败'))
    }
    return response.data
  },
  (error: AxiosError<ApiResponse<unknown>>) => {
    if (axios.isCancel(error)) {
      return Promise.reject(error)
    }

    const status = error.response?.status
    const body = error.response?.data
    const code = body?.code ?? status ?? -1

    if (status === 401 || code === 40100) {
      handleUnauthorized()
      return Promise.reject(new ApiError(code, body?.message || '登录已过期，请重新登录'))
    }

    if (!error.response) {
      showToast({ message: '网络连接失败，请检查网络后重试', position: 'bottom' })
      return Promise.reject(new ApiError(-1, '网络连接失败'))
    }

    return Promise.reject(new ApiError(code, body?.message || `请求失败（${status ?? '未知'}）`))
  }
)

/** 统一解包 { code, message, data }，返回 data */
function requestData<T>(config: AxiosRequestConfig): Promise<T> {
  return service.request<unknown, unknown>(config) as unknown as Promise<T>
}

export function get<T>(url: string, params?: object): Promise<T> {
  return requestData<T>({ url, method: 'GET', params })
}

export function post<T>(url: string, data?: unknown): Promise<T> {
  return requestData<T>({ url, method: 'POST', data })
}

export function put<T>(url: string, data?: unknown): Promise<T> {
  return requestData<T>({ url, method: 'PUT', data })
}

export function del<T>(url: string, config?: AxiosRequestConfig): Promise<T> {
  return requestData<T>({ url, method: 'DELETE', ...config })
}

export default service

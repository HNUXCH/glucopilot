import axios, { type AxiosError } from 'axios'
import { ElMessage } from 'element-plus'
import { ref } from 'vue'
import type { ApiResponse } from '@/types/common'

export const ADMIN_TOKEN_KEY = 'gp_admin_token'
export const ADMIN_PROFILE_KEY = 'gp_admin_profile'

/** 全局请求计数，用于顶部细进度条 */
export const pendingRequestCount = ref(0)

let unauthorizedHandler: (() => void) | null = null
const recentErrorAt = new Map<string, number>()

export function setUnauthorizedHandler(handler: () => void): void {
  unauthorizedHandler = handler
}

export function getToken(): string {
  return localStorage.getItem(ADMIN_TOKEN_KEY) ?? ''
}

export function setToken(token: string): void {
  if (token) localStorage.setItem(ADMIN_TOKEN_KEY, token)
  else localStorage.removeItem(ADMIN_TOKEN_KEY)
}

export function clearToken(): void {
  localStorage.removeItem(ADMIN_TOKEN_KEY)
}

export function clearSession(): void {
  localStorage.removeItem(ADMIN_TOKEN_KEY)
  localStorage.removeItem(ADMIN_PROFILE_KEY)
}

declare module 'axios' {
  export interface AxiosRequestConfig {
    /** 静默请求：不展示全局进度条，也不弹出全局错误提示 */
    silent?: boolean
  }
}

export interface RequestOptions {
  silent?: boolean
  timeout?: number
  headers?: Record<string, string>
}

export class ApiError extends Error {
  readonly code: number
  readonly traceId?: string

  constructor(message: string, code: number, traceId?: string) {
    super(message)
    this.name = 'ApiError'
    this.code = code
    this.traceId = traceId
  }
}

function notifyError(message: string): void {
  const now = Date.now()
  const last = recentErrorAt.get(message) ?? 0
  if (now - last < 2000) return
  recentErrorAt.set(message, now)
  ElMessage({
    type: 'error',
    message,
    grouping: true,
    showClose: true,
    duration: 3600,
  })
}

function handleUnauthorized(): void {
  clearSession()
  if (unauthorizedHandler) unauthorizedHandler()
}

function decreasePending(): void {
  pendingRequestCount.value = Math.max(0, pendingRequestCount.value - 1)
}

const service = axios.create({
  baseURL: import.meta.env.VITE_API_BASE || '/api/v1',
  timeout: 20000,
  headers: {
    'Content-Type': 'application/json',
  },
})

service.interceptors.request.use((config) => {
  const token = getToken()
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  if (!config.silent) {
    pendingRequestCount.value += 1
  }
  return config
})

service.interceptors.response.use(
  (response) => {
    if (!response.config.silent) decreasePending()

    const payload = response.data as unknown
    if (payload && typeof payload === 'object' && 'code' in payload) {
      const body = payload as ApiResponse<unknown>
      if (body.code === 0) {
        return body.data as typeof response
      }
      if (body.code === 40100) {
        handleUnauthorized()
      }
      if (!response.config.silent) {
        notifyError(body.message || '请求失败')
      }
      return Promise.reject(new ApiError(body.message || '请求失败', body.code, body.traceId))
    }
    return payload as typeof response
  },
  (error: AxiosError<ApiResponse<unknown>>) => {
    if (!error.config?.silent) decreasePending()

    const status = error.response?.status
    const body = error.response?.data
    const isLoginRequest = error.config?.url?.includes('/auth/admin/login') ?? false
    let message = '请求失败，请稍后重试'

    if (error.code === 'ECONNABORTED' || error.message.toLowerCase().includes('timeout')) {
      message = '请求超时，请检查网络后重试'
    } else if (!error.response) {
      message = '无法连接服务器，请确认后端服务已启动'
    } else if (status === 401 && isLoginRequest) {
      message = body?.message || '账号或密码错误'
    } else if (status === 401 || body?.code === 40100) {
      message = '登录状态已失效，请重新登录'
      handleUnauthorized()
    } else if (status === 403) {
      message = '当前账号无权执行该操作'
    } else if (status === 404) {
      message = '接口不存在或资源已删除'
    } else if (status === 429) {
      message = '操作过于频繁，请稍后再试'
    } else if (status != null && status >= 500) {
      message = '服务异常，请稍后重试'
    } else if (body?.message) {
      message = body.message
    }

    if (!error.config?.silent) {
      notifyError(message)
    }
    return Promise.reject(error)
  },
)

// 拦截器已将响应解包为 data，因此这里断言为业务数据类型
export function get<T>(url: string, params?: object, options?: RequestOptions): Promise<T> {
  return service.get(url, { params, ...options }) as unknown as Promise<T>
}

export function post<T>(url: string, data?: unknown, options?: RequestOptions): Promise<T> {
  return service.post(url, data, options) as unknown as Promise<T>
}

export function put<T>(url: string, data?: unknown, options?: RequestOptions): Promise<T> {
  return service.put(url, data, options) as unknown as Promise<T>
}

export function del<T>(url: string, params?: object, options?: RequestOptions): Promise<T> {
  return service.delete(url, { params, ...options }) as unknown as Promise<T>
}

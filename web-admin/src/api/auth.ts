import { get, post } from './http'
import type { AdminLoginPayload, AdminLoginResult, MeResult } from '@/types/auth'

export function adminLogin(payload: AdminLoginPayload): Promise<AdminLoginResult> {
  return post<AdminLoginResult>('/auth/admin/login', payload)
}

export function fetchCurrentAdmin(): Promise<MeResult> {
  return get<MeResult>('/auth/me')
}

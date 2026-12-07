import { get, post } from './http'
import type { AuthMe, LoginPayload, LoginResult } from '@/types'

/** POST /auth/patient/login — 演示环境免 code，直接传 openId */
export function patientLogin(payload: LoginPayload): Promise<LoginResult> {
  return post<LoginResult>('/auth/patient/login', payload)
}

/** GET /auth/me */
export function getAuthMe(): Promise<AuthMe> {
  return get<AuthMe>('/auth/me')
}

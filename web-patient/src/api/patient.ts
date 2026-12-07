import { del, get, post, put } from './http'
import type { DeviceBindState, PatientProfile, PatientProfileUpdate } from '@/types'

/** GET /patient/profile */
export function getProfile(): Promise<PatientProfile> {
  return get<PatientProfile>('/patient/profile')
}

/** PUT /patient/profile */
export function updateProfile(payload: PatientProfileUpdate): Promise<PatientProfile> {
  return put<PatientProfile>('/patient/profile', payload)
}

/** GET /patient/device */
export function getDevice(): Promise<DeviceBindState> {
  return get<DeviceBindState>('/patient/device')
}

/** POST /patient/device/bind */
export function bindDevice(sn: string): Promise<DeviceBindState> {
  return post<DeviceBindState>('/patient/device/bind', { sn })
}

/** DELETE /patient/device */
export function unbindDevice(): Promise<void> {
  return del<void>('/patient/device')
}

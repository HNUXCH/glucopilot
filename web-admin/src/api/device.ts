import { del, get, post, put } from './http'
import type { PageResult } from '@/types/common'
import type {
  AdminDevice,
  DeviceCreatePayload,
  DeviceQuery,
  DeviceUpdatePayload,
} from '@/types/device'

export function fetchDevices(params: DeviceQuery): Promise<PageResult<AdminDevice>> {
  return get<PageResult<AdminDevice>>('/admin/devices', params)
}

export function fetchDeviceDetail(id: number): Promise<AdminDevice> {
  return get<AdminDevice>(`/admin/devices/${id}`)
}

export function createDevice(payload: DeviceCreatePayload): Promise<AdminDevice> {
  return post<AdminDevice>('/admin/devices', payload)
}

export function updateDevice(id: number, payload: DeviceUpdatePayload): Promise<AdminDevice> {
  return put<AdminDevice>(`/admin/devices/${id}`, payload)
}

export function deleteDevice(id: number): Promise<void> {
  return del<void>(`/admin/devices/${id}`)
}

export function unbindDevice(id: number): Promise<void> {
  return post<void>(`/admin/devices/${id}/unbind`)
}

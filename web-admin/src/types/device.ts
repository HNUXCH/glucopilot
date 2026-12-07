import type { PageQuery, PatientRef } from './common'

// 设备管理

export type DeviceStatus = 'ONLINE' | 'OFFLINE' | 'FAULT' | 'UNBOUND'

export interface AdminDevice {
  id: number
  sn: string
  model: string
  firmwareVersion?: string
  battery?: number
  status: DeviceStatus | string
  boundPatient?: PatientRef | null
  patientId?: number | null
  patientNickname?: string | null
  lastHeartbeatAt?: string | null
  createdAt?: string
  reports7d?: number
}

export interface DeviceQuery extends PageQuery {
  keyword?: string
  status?: DeviceStatus
}

export interface DeviceCreatePayload {
  sn: string
  model: string
  firmwareVersion?: string
}

export interface DeviceUpdatePayload {
  model: string
  firmwareVersion?: string
  status?: DeviceStatus | string
}

export interface DeviceStatusSummary {
  status: DeviceStatus | string
  count: number
}

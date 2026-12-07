import type { PageQuery } from './common'
import type { GlucoseReading, GlucoseSummary } from './glucose'

// 患者管理

export type PatientStatus = 'ACTIVE' | 'DISABLED'
export type DiabetesType = 'T1' | 'T2' | 'GESTATIONAL' | 'OTHER'

export interface PatientBoundDevice {
  id: number
  sn: string
  model?: string
  battery?: number
  status?: string
  lastHeartbeatAt?: string | null
}

export interface AdminPatient {
  id: number
  nickname: string
  avatar?: string | null
  phone?: string | null
  gender?: number
  birthYear?: number | null
  heightCm?: number | null
  weightKg?: number | null
  diabetesType?: DiabetesType | string
  diagnosedAt?: string | null
  yearsSinceDiagnosis?: number | null
  targetLow?: number | null
  targetHigh?: number | null
  city?: string | null
  pointsBalance?: number
  status: PatientStatus
  createdAt?: string
  deviceSn?: string | null
  device?: PatientBoundDevice | null
}

export interface PatientQuery extends PageQuery {
  keyword?: string
  status?: PatientStatus
}

/**
 * 详情接口契约：档案 + 绑定设备 + 最近 7 天统计。
 * 后端尚未定型，这里同时兼容 summary / summary7d 与 readings / recentReadings 命名。
 */
export interface AdminPatientDetail extends AdminPatient {
  summary?: GlucoseSummary | null
  summary7d?: GlucoseSummary | null
  recentReadings?: GlucoseReading[]
  readings?: GlucoseReading[]
  updatedAt?: string
}

export interface PatientStatusPayload {
  status: PatientStatus
}

// 运营仪表盘

export interface DashboardOverview {
  patientTotal: number
  patientNewToday: number
  deviceTotal: number
  deviceOnline: number
  deviceFault: number
  readingToday: number
  postPending: number
  aiChatToday: number
  abnormalRate: number
  tirAvg: number
}

export interface DashboardTrendPoint {
  date: string
  patients: number
  readings: number
  alerts: number
  aiChats: number
}

export interface GlucoseBucketCount {
  bucket: string
  count: number
}

export interface DeviceStatusCount {
  status: string
  count: number
}

export interface AbnormalPatient {
  patientId: number
  nickname: string
  abnormalCount: number
  tir: number
  avatar?: string | null
}

import { get } from './http'
import type {
  AbnormalPatient,
  DashboardOverview,
  DashboardTrendPoint,
  DeviceStatusCount,
  GlucoseBucketCount,
} from '@/types/dashboard'

export function fetchDashboardOverview(): Promise<DashboardOverview> {
  return get<DashboardOverview>('/admin/dashboard/overview')
}

export function fetchDashboardTrend(days = 30): Promise<DashboardTrendPoint[]> {
  return get<DashboardTrendPoint[]>('/admin/dashboard/trend', { days })
}

export function fetchGlucoseDistribution(days = 7): Promise<GlucoseBucketCount[]> {
  return get<GlucoseBucketCount[]>('/admin/dashboard/glucose-distribution', { days })
}

export function fetchDeviceStatus(): Promise<DeviceStatusCount[]> {
  return get<DeviceStatusCount[]>('/admin/dashboard/device-status')
}

export function fetchTopAbnormalPatients(limit = 5): Promise<AbnormalPatient[]> {
  return get<AbnormalPatient[]>('/admin/dashboard/top-abnormal-patients', { limit })
}

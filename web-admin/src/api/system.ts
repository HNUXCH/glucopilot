import { get, put } from './http'
import type { PageResult } from '@/types/common'
import type { AuditLog, ConfigItem } from '@/types/system'

export function fetchAuditLogs(params: { page?: number; size?: number }): Promise<PageResult<AuditLog>> {
  return get<PageResult<AuditLog>>('/admin/audit-logs', params)
}

export function fetchConfigs(): Promise<ConfigItem[]> {
  return get<ConfigItem[]>('/admin/config')
}

export function updateConfig(key: string, value: string): Promise<void> {
  return put<void>(`/admin/config/${encodeURIComponent(key)}`, { value })
}

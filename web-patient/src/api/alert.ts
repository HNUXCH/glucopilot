import { get, post } from './http'
import type { AlertItem, AlertStatus, PageResult } from '@/types'

export interface AlertQuery {
  status?: AlertStatus
  page?: number
  size?: number
}

/** GET /alerts */
export function getAlerts(query: AlertQuery = {}): Promise<PageResult<AlertItem>> {
  return get<PageResult<AlertItem>>('/alerts', query)
}

/** POST /alerts/{id}/read */
export function readAlert(id: number): Promise<void> {
  return post<void>(`/alerts/${id}/read`)
}

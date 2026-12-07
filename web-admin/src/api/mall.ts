import { del, get, post, put, type RequestOptions } from './http'
import type { ListOrPage, PageResult } from '@/types/common'
import type {
  ExchangeOrder,
  ExchangeOrderQuery,
  ExchangeOrderStatus,
  ExchangeOrderStatusPayload,
  MallItem,
  MallItemPayload,
} from '@/types/mall'

export function fetchMallItems(): Promise<ListOrPage<MallItem>> {
  return get<ListOrPage<MallItem>>('/admin/mall/items')
}

export function createMallItem(payload: MallItemPayload): Promise<MallItem> {
  return post<MallItem>('/admin/mall/items', payload)
}

export function updateMallItem(id: number, payload: MallItemPayload): Promise<MallItem> {
  return put<MallItem>(`/admin/mall/items/${id}`, payload)
}

export function deleteMallItem(id: number): Promise<void> {
  return del<void>(`/admin/mall/items/${id}`)
}

export function fetchMallOrders(
  params: ExchangeOrderQuery,
  options?: RequestOptions,
): Promise<PageResult<ExchangeOrder>> {
  return get<PageResult<ExchangeOrder>>('/admin/mall/orders', params, options)
}

export function updateMallOrderStatus(
  id: number,
  status: ExchangeOrderStatus,
): Promise<void> {
  const payload: ExchangeOrderStatusPayload = { status }
  return put<void>(`/admin/mall/orders/${id}/status`, payload)
}

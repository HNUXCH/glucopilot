import { get, post } from './http'
import type {
  ExchangePayload,
  ExchangeResult,
  ListQuery,
  MallItem,
  PageResult,
  PointsAccount,
  RewardOrder
} from '@/types'

/** GET /reward/points — 返回积分余额 + 明细 */
export function getPoints(query: ListQuery = {}): Promise<PointsAccount> {
  return get<PointsAccount>('/reward/points', query)
}

/** GET /reward/mall */
export function getMall(): Promise<MallItem[]> {
  return get<MallItem[]>('/reward/mall')
}

/** POST /reward/mall/{id}/exchange */
export function exchangeItem(id: number, payload: ExchangePayload): Promise<ExchangeResult> {
  return post<ExchangeResult>(`/reward/mall/${id}/exchange`, payload)
}

/** GET /reward/orders */
export function getOrders(query: ListQuery = {}): Promise<PageResult<RewardOrder>> {
  return get<PageResult<RewardOrder>>('/reward/orders', query)
}

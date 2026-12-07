import type { PageQuery } from './common'

// 积分商城运营

export type MallItemStatus = 'ON_SALE' | 'OFF_SHELF'
export type ExchangeOrderStatus = 'PENDING' | 'SHIPPED' | 'COMPLETED' | 'CANCELLED'

export interface MallItem {
  id: number
  name: string
  pointsCost: number
  stock: number
  image?: string | null
  description?: string | null
  status?: MallItemStatus | string
  enabled?: boolean
  sales?: number
  createdAt?: string
}

export interface MallItemPayload {
  name: string
  pointsCost: number
  stock: number
  image?: string | null
  description?: string | null
  status?: MallItemStatus
}

export interface MallOrderItem {
  id?: number
  name?: string
  itemName?: string
  pointsCost?: number
}

export interface ExchangeOrder {
  id: number
  orderNo: string
  patientId?: number
  patientNickname?: string
  patientName?: string
  itemId?: number
  itemName?: string
  item?: MallOrderItem | null
  quantity: number
  pointsCost: number
  status: ExchangeOrderStatus | string
  receiver?: string
  phone?: string
  address?: string
  createdAt: string
  updatedAt?: string
}

export interface ExchangeOrderQuery extends PageQuery {
  status?: ExchangeOrderStatus
}

export interface ExchangeOrderStatusPayload {
  status: ExchangeOrderStatus
}

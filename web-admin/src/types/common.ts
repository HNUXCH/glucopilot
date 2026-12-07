// 通用响应、分页与实体引用类型

export interface ApiResponse<T> {
  code: number
  message: string
  data: T
  traceId?: string
}

export interface PageQuery {
  page?: number
  size?: number
}

export interface PageResult<T> {
  records: T[]
  total: number
  page: number
  size: number
  pages: number
}

/** 分页接口在部分实现里可能直接返回数组，统一用该类型兼容 */
export type ListOrPage<T> = PageResult<T> | T[]

export interface PatientRef {
  id: number
  nickname: string
  avatar?: string | null
}

export interface DeviceRef {
  id: number
  sn: string
  model?: string
  status?: string
}

export interface SelectOption<T = string> {
  label: string
  value: T
}

export interface DistributionItem {
  name: string
  value: number
}

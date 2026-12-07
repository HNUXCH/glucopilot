// 系统管理：审计日志与配置

export interface AuditLog {
  id: number
  operator?: string
  operatorName?: string
  username?: string
  action: string
  resource?: string
  resourceType?: string
  ip?: string
  ipAddress?: string
  detail?: string | null
  createdAt: string
}

export interface ConfigItem {
  key: string
  value: string
  description?: string
  updatedAt?: string
}

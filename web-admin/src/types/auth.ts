// 认证与管理员信息

export interface AdminInfo {
  id: number
  username: string
  realName: string
  role: string
  avatar?: string | null
}

export interface AdminLoginPayload {
  username: string
  password: string
}

export interface AdminLoginResult {
  token: string
  expiresIn: number
  admin: AdminInfo
}

export interface MeResult {
  principalType: 'PATIENT' | 'ADMIN'
  id: number
  name: string
  role: string
  extra?: Record<string, unknown>
}

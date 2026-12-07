import type { PageQuery, PatientRef } from './common'

// 社区内容审核

export type PostStatus = 'PENDING' | 'PUBLISHED' | 'REJECTED'
export type PostAuditAction = 'APPROVE' | 'REJECT'

export interface AdminPost {
  id: number
  title: string
  content: string
  topic?: string
  images?: string[]
  status: PostStatus
  author: PatientRef
  likeCount?: number
  commentCount?: number
  viewCount?: number
  auditScore?: number | null
  auditReason?: string | null
  auditedAt?: string | null
  auditedBy?: string | null
  createdAt: string
}

export interface PostQuery extends PageQuery {
  status: PostStatus
  keyword?: string
}

export interface PostAuditPayload {
  action: PostAuditAction
  reason?: string
}

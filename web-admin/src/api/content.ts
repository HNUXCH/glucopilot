import { del, get, post, type RequestOptions } from './http'
import type { PageResult } from '@/types/common'
import type { AdminPost, PostAuditPayload, PostQuery } from '@/types/content'

export function fetchPosts(
  params: PostQuery,
  options?: RequestOptions,
): Promise<PageResult<AdminPost>> {
  return get<PageResult<AdminPost>>('/admin/posts', params, options)
}

export function auditPost(id: number, payload: PostAuditPayload): Promise<void> {
  return post<void>(`/admin/posts/${id}/audit`, payload)
}

export function deletePost(id: number): Promise<void> {
  return del<void>(`/admin/posts/${id}`)
}

/** 侧边栏待审核角标使用，出错时静默 */
export async function fetchPendingPostCount(): Promise<number> {
  const result = await get<PageResult<AdminPost>>(
    '/admin/posts',
    { status: 'PENDING', page: 1, size: 1 },
    { silent: true },
  )
  return result?.total ?? 0
}

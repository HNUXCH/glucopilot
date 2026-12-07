import { get, post } from './http'
import type {
  CommentCreatePayload,
  CommunityComment,
  CommunityPost,
  LikeResult,
  PageResult,
  PostCreatePayload,
  PostCreateResult,
  PostQuery,
  TopicStat
} from '@/types'

/** GET /community/posts */
export function getPosts(query: PostQuery = {}): Promise<PageResult<CommunityPost>> {
  return get<PageResult<CommunityPost>>('/community/posts', query)
}

/** GET /community/posts/{id} */
export function getPost(id: number): Promise<CommunityPost> {
  return get<CommunityPost>(`/community/posts/${id}`)
}

/** POST /community/posts */
export function createPost(payload: PostCreatePayload): Promise<PostCreateResult> {
  return post<PostCreateResult>('/community/posts', payload)
}

/** POST /community/posts/{id}/like */
export function likePost(id: number): Promise<LikeResult> {
  return post<LikeResult>(`/community/posts/${id}/like`)
}

/** GET /community/posts/{id}/comments */
export function getComments(id: number, page = 1, size = 20): Promise<PageResult<CommunityComment>> {
  return get<PageResult<CommunityComment>>(`/community/posts/${id}/comments`, { page, size })
}

/** POST /community/posts/{id}/comments */
export function createComment(
  id: number,
  payload: CommentCreatePayload
): Promise<CommunityComment> {
  return post<CommunityComment>(`/community/posts/${id}/comments`, payload)
}

/** GET /community/topics */
export function getTopics(): Promise<TopicStat[]> {
  return get<TopicStat[]>('/community/topics')
}

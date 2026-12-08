import { del, get, post } from './http'
import type { AiConversation, AiHistoryMessage, ListQuery } from '@/types'

/** SSE 聊天端点（POST，需自行用 fetch 流式解析） */
export const AI_CHAT_PATH = '/ai/chat'

/** GET /ai/conversations */
export function getConversations(query: ListQuery = {}): Promise<AiConversation[]> {
  return get<AiConversation[]>('/ai/conversations', query)
}

/** GET /ai/conversations/{sessionId}/messages */
export function getConversationMessages(sessionId: string): Promise<AiHistoryMessage[]> {
  return get<AiHistoryMessage[]>(`/ai/conversations/${encodeURIComponent(sessionId)}/messages`)
}

/** DELETE /ai/conversations/{sessionId} */
export function deleteConversation(sessionId: string): Promise<void> {
  return del<void>(`/ai/conversations/${encodeURIComponent(sessionId)}`)
}

/**
 * 对某条 AI 回答提交反馈。
 *
 * @param messageId 助手消息 ID（done 事件里返回）
 * @param rating    1 有用 / -1 没用
 * @param reason    点踩原因枚举，点赞时忽略
 */
export function submitFeedback(
  messageId: number,
  rating: 1 | -1,
  reason?: string,
  comment?: string
): Promise<void> {
  return post<void>(`/ai/messages/${messageId}/feedback`, { rating, reason, comment })
}

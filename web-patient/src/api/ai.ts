import { del, get } from './http'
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

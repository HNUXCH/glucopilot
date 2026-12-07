import { get, post, type RequestOptions } from './http'
import type { ListOrPage, PageQuery } from '@/types/common'
import type {
  AiConversation,
  AiConversationQuery,
  AiMessage,
  AiStats,
  EvalRunRecord,
  EvalRunResult,
  KbDoc,
  KbSearchHit,
  KbSearchPayload,
} from '@/types/ai'

export function fetchConversations(params: AiConversationQuery): Promise<ListOrPage<AiConversation>> {
  return get<ListOrPage<AiConversation>>('/admin/ai/conversations', params)
}

export function fetchConversationMessages(sessionId: string): Promise<AiMessage[]> {
  return get<AiMessage[]>(`/admin/ai/conversations/${encodeURIComponent(sessionId)}/messages`)
}

export function fetchAiStats(days = 7, options?: RequestOptions): Promise<AiStats> {
  return get<AiStats>('/admin/ai/stats', { days }, options)
}

export function fetchKbDocs(): Promise<KbDoc[]> {
  return get<KbDoc[]>('/admin/ai/kb/docs')
}

export function searchKnowledgeBase(payload: KbSearchPayload): Promise<KbSearchHit[]> {
  return post<KbSearchHit[]>('/admin/ai/kb/search', payload)
}

export function runAiEvaluation(): Promise<EvalRunResult> {
  return post<EvalRunResult>('/admin/ai/eval/run')
}

export function fetchEvalRuns(params: PageQuery): Promise<ListOrPage<EvalRunRecord>> {
  return get<ListOrPage<EvalRunRecord>>('/admin/ai/eval/runs', params)
}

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

export interface FeedbackStats {
  days: number
  total: number
  good: number
  bad: number
  goodRate: number
  badReasons: Array<{ reason: string; count: number }>
}

export interface FeedbackItem {
  id: number
  messageId: number
  patientId: number
  rating: number
  reason: string | null
  comment: string | null
  question: string | null
  answer: string | null
  intent: string | null
  retrievedDocs: string[]
  updatedAt: string
}

export interface GoldenDraft {
  query: string
  expected_docs: string[]
  intent: string
  difficulty: string
  should_refuse: boolean
  expected_tool: string | null
  must_include: string[]
  note: string
}

/** GET /admin/ai/feedback/stats */
export function fetchFeedbackStats(days = 7): Promise<FeedbackStats> {
  return get<FeedbackStats>('/admin/ai/feedback/stats', { days })
}

/** GET /admin/ai/feedback */
export function fetchFeedback(params: { page?: number; size?: number; rating?: number }): Promise<ListOrPage<FeedbackItem>> {
  return get<ListOrPage<FeedbackItem>>('/admin/ai/feedback', params)
}

/** GET /admin/ai/feedback/golden-drafts */
export function fetchGoldenDrafts(limit = 20): Promise<GoldenDraft[]> {
  return get<GoldenDraft[]>('/admin/ai/feedback/golden-drafts', { limit })
}

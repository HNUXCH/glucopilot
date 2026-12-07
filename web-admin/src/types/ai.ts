import type { PageQuery } from './common'

// AI 会话审计、知识库与评测

export type AiIntent =
  | 'NUTRITION'
  | 'GLUCOSE_QUERY'
  | 'MEDICATION'
  | 'EXERCISE'
  | 'EMOTION'
  | 'EMERGENCY'
  | 'OUT_OF_SCOPE'
  | 'GENERAL'

export interface AiConversation {
  sessionId: string
  title?: string
  messageCount: number
  lastMessageAt: string
  patientId?: number
  patientNickname?: string
  patientName?: string
  intent?: AiIntent | string
}

export interface AiCitation {
  docId: string
  title: string
  score: number
  snippet?: string
}

export interface AiToolCall {
  name: string
  arguments?: Record<string, unknown>
  result?: unknown
  latencyMs?: number
  status?: string
}

export interface AiMessage {
  id?: number
  role: 'user' | 'assistant' | 'system'
  content: string
  createdAt: string
  intent?: AiIntent | string
  retrievedChunks?: AiCitation[]
  toolCalls?: AiToolCall[]
  latencyMs?: number
  provider?: string
  promptTokens?: number
  completionTokens?: number
}

export interface AiIntentStat {
  intent?: string
  name?: string
  count: number
}

export interface AiProviderStat {
  provider?: string
  name?: string
  count: number
}

export interface AiStats {
  totalChats: number
  avgLatencyMs: number
  intentDistribution?: AiIntentStat[]
  providerUsage?: AiProviderStat[]
}

export interface AiConversationQuery extends PageQuery {
  patientId?: number
}

export interface KbDoc {
  docId: string
  title: string
  category?: string
  chunks?: number
  updatedAt?: string
}

export interface KbSearchPayload {
  query: string
  topK?: number
}

export interface KbSearchHit {
  docId: string
  title: string
  score: number
  snippet: string
  chunkId?: string
}

export interface EvalRunResult {
  runId: number
  total: number
  passed: number
  recallAtK: number
  mrr?: number
  faithfulness: number
  refusalAcc: number
}

export interface EvalRunRecord extends EvalRunResult {
  id?: number
  createdAt?: string
  finishedAt?: string
  durationMs?: number
  status?: string
}

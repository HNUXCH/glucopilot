import { ref } from 'vue'
import { showToast } from 'vant'
import router from '@/router'
import { API_BASE_URL, clearToken, getToken } from '@/api/http'
import type {
  AiChatPayload,
  AiCitationEvent,
  AiDoneEvent,
  AiErrorEvent,
  AiIntent,
  AiIntentEvent,
  AiMetaEvent,
  AiToolEvent
} from '@/types'

export interface AiSseHandlers {
  onOpen?: () => void
  onMeta?: (data: AiMetaEvent) => void
  onIntent?: (data: AiIntentEvent) => void
  onTool?: (data: AiToolEvent) => void
  onCitation?: (data: AiCitationEvent) => void
  onDelta?: (text: string) => void
  onDone?: (data: AiDoneEvent) => void
  onError?: (error: AiErrorEvent) => void
  /** 流正常结束（无论是否收到 done） */
  onClose?: () => void
}

const INTENTS: AiIntent[] = [
  'NUTRITION',
  'GLUCOSE_QUERY',
  'MEDICATION',
  'EXERCISE',
  'EMOTION',
  'EMERGENCY',
  'OUT_OF_SCOPE',
  'GENERAL'
]

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value)
}

function asString(value: unknown, fallback = ''): string {
  return typeof value === 'string' ? value : fallback
}

function asNumber(value: unknown, fallback = 0): number {
  return typeof value === 'number' && Number.isFinite(value) ? value : fallback
}

function asIntent(value: unknown): AiIntent | null {
  return typeof value === 'string' && INTENTS.includes(value as AiIntent) ? (value as AiIntent) : null
}

export function createClientMsgId(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID()
  }
  return `msg-${Date.now()}-${Math.random().toString(16).slice(2)}`
}

/** POST + SSE 流式请求封装 */
export function useSse() {
  const streaming = ref(false)
  let controller: AbortController | null = null

  function handleUnauthorized(): void {
    clearToken()
    showToast({ message: '登录已过期，请重新登录', position: 'bottom' })
    const current = router.currentRoute.value
    if (current.name !== 'login') {
      void router.replace({
        name: 'login',
        query: current.fullPath && current.fullPath !== '/' ? { redirect: current.fullPath } : undefined
      })
    }
  }

  function parseEventBlock(block: string): { event: string; data: string } | null {
    let event = 'message'
    const dataLines: string[] = []

    for (const rawLine of block.split('\n')) {
      if (!rawLine || rawLine.startsWith(':')) continue
      const colon = rawLine.indexOf(':')
      const field = colon === -1 ? rawLine : rawLine.slice(0, colon)
      let value = colon === -1 ? '' : rawLine.slice(colon + 1)
      if (value.startsWith(' ')) value = value.slice(1)

      if (field === 'event') {
        event = value.trim()
      } else if (field === 'data') {
        dataLines.push(value)
      }
    }

    if (dataLines.length === 0) return null
    // SSE 规范：多行 data 以换行拼接
    return { event, data: dataLines.join('\n') }
  }

  /** 返回 true 表示收到终止事件 done */
  function dispatchBlock(block: string, handlers: AiSseHandlers): boolean {
    const parsed = parseEventBlock(block)
    if (!parsed) return false

    let payload: unknown
    try {
      payload = JSON.parse(parsed.data)
    } catch {
      payload = parsed.data
    }

    switch (parsed.event) {
      case 'meta': {
        if (!isRecord(payload)) break
        handlers.onMeta?.({
          sessionId: asString(payload.sessionId),
          messageId: asNumber(payload.messageId),
          intent: asIntent(payload.intent),
          degraded: payload.degraded === true
        })
        break
      }
      case 'intent': {
        if (!isRecord(payload)) break
        const intent = asIntent(payload.intent)
        if (intent) handlers.onIntent?.({ intent })
        break
      }
      case 'tool': {
        if (!isRecord(payload)) break
        handlers.onTool?.({
          name: asString(payload.name),
          arguments: isRecord(payload.arguments) ? payload.arguments : {},
          result: payload.result,
          latencyMs: asNumber(payload.latencyMs)
        })
        break
      }
      case 'citation': {
        if (!isRecord(payload)) break
        handlers.onCitation?.({
          docId: asString(payload.docId),
          title: asString(payload.title),
          score: asNumber(payload.score),
          snippet: asString(payload.snippet)
        })
        break
      }
      case 'delta': {
        if (!isRecord(payload)) break
        const text = asString(payload.text)
        if (text) handlers.onDelta?.(text)
        break
      }
      case 'error': {
        handlers.onError?.({
          code: isRecord(payload) ? asString(payload.code, 'AI_ERROR') : 'AI_ERROR',
          message: isRecord(payload)
            ? asString(payload.message, 'AI 服务暂时不可用，请稍后再试')
            : 'AI 服务暂时不可用，请稍后再试'
        })
        break
      }
      case 'done': {
        if (!isRecord(payload)) break
        handlers.onDone?.({
          sessionId: asString(payload.sessionId),
          messageId: asNumber(payload.messageId),
          promptTokens: asNumber(payload.promptTokens),
          completionTokens: asNumber(payload.completionTokens),
          latencyMs: asNumber(payload.latencyMs),
          firstTokenMs: typeof payload.firstTokenMs === 'number' ? payload.firstTokenMs : undefined,
          provider: typeof payload.provider === 'string' ? payload.provider : undefined,
          degraded: payload.degraded === true
        })
        return true
      }
      default:
        break
    }

    return false
  }

  async function readHttpError(response: Response): Promise<string> {
    try {
      const text = await response.text()
      if (!text) return `AI 服务请求失败（${response.status}）`
      try {
        const body: unknown = JSON.parse(text)
        if (isRecord(body) && typeof body.message === 'string' && body.message) {
          return body.message
        }
      } catch {
        // 非 JSON 响应，继续使用纯文本判断
      }
      return text.length > 120 ? `AI 服务请求失败（${response.status}）` : text
    } catch {
      return `AI 服务请求失败（${response.status}）`
    }
  }

  /**
   * 发起一次流式对话。
   * 429 / 配额不足等场景后端会在建立流之前返回 JSON，这里先判断 content-type 再决定解析方式。
   */
  async function start(payload: AiChatPayload, handlers: AiSseHandlers): Promise<void> {
    abort()
    const ac = new AbortController()
    controller = ac
    streaming.value = true

    try {
      const token = getToken()
      const response = await fetch(`${API_BASE_URL}/ai/chat`, {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          Accept: 'text/event-stream',
          ...(token ? { Authorization: `Bearer ${token}` } : {})
        },
        body: JSON.stringify(payload),
        signal: ac.signal
      })

      const contentType = (response.headers.get('content-type') ?? '').toLowerCase()

      // 非 SSE：429 / 401 / 业务错误均以统一 JSON 返回
      if (!response.ok || !contentType.includes('text/event-stream')) {
        const message = await readHttpError(response)
        if (response.status === 401) {
          handleUnauthorized()
        }
        handlers.onError?.({ code: String(response.status), message })
        return
      }

      if (!response.body) {
        handlers.onError?.({ code: 'STREAM_UNSUPPORTED', message: '当前浏览器不支持流式响应' })
        return
      }

      handlers.onOpen?.()

      const reader = response.body.getReader()
      const decoder = new TextDecoder('utf-8')
      let buffer = ''
      let terminalReceived = false

      outer: while (true) {
        const { done, value } = await reader.read()
        if (done) break

        buffer += decoder.decode(value, { stream: true })
        buffer = buffer.replace(/\r\n/g, '\n')

        let boundary = buffer.indexOf('\n\n')
        while (boundary !== -1) {
          const block = buffer.slice(0, boundary)
          buffer = buffer.slice(boundary + 2)
          if (dispatchBlock(block, handlers)) {
            terminalReceived = true
            break outer
          }
          boundary = buffer.indexOf('\n\n')
        }
      }

      if (!terminalReceived) {
        buffer += decoder.decode()
        buffer = buffer.replace(/\r\n/g, '\n')
        if (buffer.trim()) {
          dispatchBlock(buffer, handlers)
        }
      } else {
        try {
          await reader.cancel()
        } catch {
          // 忽略取消流的异常
        }
      }

      handlers.onClose?.()
    } catch (error) {
      if (error instanceof DOMException && error.name === 'AbortError') return
      if (error instanceof Error && error.name === 'AbortError') return
      handlers.onError?.({
        code: 'NETWORK',
        message: error instanceof Error && error.message ? error.message : '网络连接异常，请稍后重试'
      })
    } finally {
      if (controller === ac) {
        controller = null
        streaming.value = false
      }
    }
  }

  function abort(): void {
    const current = controller
    controller = null
    streaming.value = false
    current?.abort()
  }

  return {
    start,
    abort,
    streaming
  }
}

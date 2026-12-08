<script setup lang="ts">
import {
  computed,
  nextTick,
  onBeforeUnmount,
  onMounted,
  ref,
  watch
} from 'vue'
import { showConfirmDialog, showToast } from 'vant'
import { deleteConversation, submitFeedback } from '@/api/ai'
import { createClientMsgId, useSse } from '@/composables/useSse'
import type { AiIntent, ChatMessage } from '@/types'
import { formatPercent, formatTime } from '@/utils/format'

const sse = useSse()
const streaming = sse.streaming

const messages = ref<ChatMessage[]>([])
const sessionId = ref('')
const draft = ref('')
const scrollRef = ref<HTMLElement | null>(null)
const textareaRef = ref<HTMLTextAreaElement | null>(null)
const expandedCitations = ref<Set<string>>(new Set())

const suggestions = [
  '我最近空腹血糖 7.8，早餐应该吃什么？',
  '餐后血糖总是偏高，怎么改善？',
  '睡前血糖多少才安全？'
]

const capabilities = [
  { icon: 'smile-o', title: '饮食规划', desc: '吃对每一餐' },
  { icon: 'chart-trending-o', title: '血糖解读', desc: '看懂波动' },
  { icon: 'bulb-o', title: '运动用药', desc: '日常指导' }
]

const TOOL_LABELS: Record<string, string> = {
  queryGlucoseSummary: '近 7 天血糖摘要',
  queryRecentReadings: '最近血糖记录',
  queryGlucoseTrend: '血糖趋势',
  queryGlucoseReport: '血糖报告',
  queryPatientProfile: '健康档案',
  searchKnowledge: '糖尿病知识库',
  queryMedication: '用药信息',
  computeStatistics: '血糖统计'
}

const INTENT_LABELS: Record<AiIntent, string> = {
  NUTRITION: '饮食营养',
  GLUCOSE_QUERY: '血糖解读',
  MEDICATION: '用药咨询',
  EXERCISE: '运动建议',
  EMOTION: '情绪支持',
  EMERGENCY: '紧急提醒',
  OUT_OF_SCOPE: '非健康话题',
  GENERAL: '健康咨询'
}

const canSend = computed(() => Boolean(draft.value.trim()) && !streaming.value)
const isEmpty = computed(() => messages.value.length === 0)

let scrollFrame = 0

function uid(): string {
  return `${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 8)}`
}

function toolLabel(name: string): string {
  return TOOL_LABELS[name] ?? name
}

function intentLabel(intent: AiIntent | null | undefined): string {
  return intent ? INTENT_LABELS[intent] : ''
}

function markToolsDone(message: ChatMessage): void {
  message.tools?.forEach((tool) => {
    tool.status = 'done'
  })
}

function scrollToBottom(force = false): void {
  cancelAnimationFrame(scrollFrame)
  scrollFrame = requestAnimationFrame(() => {
    const el = scrollRef.value
    if (!el) return
    const nearBottom = el.scrollHeight - el.scrollTop - el.clientHeight < 180
    if (force || nearBottom) {
      el.scrollTop = el.scrollHeight
    }
  })
}

function escapeHtml(input: string): string {
  return input
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
}

function renderInline(input: string): string {
  return input
    .replace(/\*\*(.+?)\*\*/g, '<strong>$1</strong>')
    .replace(/`([^`]+)`/g, '<code>$1</code>')
}

/** 极简 Markdown：加粗、行内代码、换行、无序/有序列表、小标题 */
function renderMarkdown(raw: string): string {
  const escaped = escapeHtml(raw)
  const lines = escaped.split('\n')
  let html = ''
  let listType: 'ul' | 'ol' | null = null

  const closeList = (): void => {
    if (listType) {
      html += `</${listType}>`
      listType = null
    }
  }

  for (const rawLine of lines) {
    const line = rawLine.trim()
    if (!line) {
      closeList()
      html += '<div class="md-gap"></div>'
      continue
    }

    const unordered = line.match(/^[-*•]\s+(.*)$/)
    if (unordered) {
      if (listType !== 'ul') {
        closeList()
        html += '<ul>'
        listType = 'ul'
      }
      html += `<li>${renderInline(unordered[1])}</li>`
      continue
    }

    const ordered = line.match(/^\d+[.、]\s*(.*)$/)
    if (ordered) {
      if (listType !== 'ol') {
        closeList()
        html += '<ol>'
        listType = 'ol'
      }
      html += `<li>${renderInline(ordered[1])}</li>`
      continue
    }

    closeList()

    if (/^#{1,3}\s+/.test(line)) {
      html += `<p class="md-heading">${renderInline(line.replace(/^#{1,3}\s+/, ''))}</p>`
      continue
    }

    html += `<p>${renderInline(line)}</p>`
  }

  closeList()
  return html
}

function messageHtml(message: ChatMessage): string {
  return renderMarkdown(message.content) + (message.streaming ? '<span class="ai-cursor"></span>' : '')
}

function toggleCitations(id: string): void {
  const next = new Set(expandedCitations.value)
  if (next.has(id)) next.delete(id)
  else next.add(id)
  expandedCitations.value = next
}

function isCitationsExpanded(id: string): boolean {
  return expandedCitations.value.has(id)
}

function autoGrow(): void {
  const el = textareaRef.value
  if (!el) return
  el.style.height = 'auto'
  el.style.height = `${Math.min(el.scrollHeight, 92)}px`
}

async function ask(
  text: string,
  options: { clientMsgId?: string; addUser?: boolean } = {}
): Promise<void> {
  const content = text.trim()
  if (!content || streaming.value) return

  if (options.addUser !== false) {
    messages.value.push({
      id: uid(),
      role: 'user',
      content,
      createdAt: new Date().toISOString()
    })
  }

  const clientMsgId = options.clientMsgId ?? createClientMsgId()
  messages.value.push({
    id: uid(),
    role: 'assistant',
    content: '',
    createdAt: new Date().toISOString(),
    streaming: true,
    tools: [],
    citations: [],
    clientMsgId
  })

  const target = messages.value[messages.value.length - 1]
  draft.value = ''
  await nextTick()
  autoGrow()
  scrollToBottom(true)

  const handlers = {
    onOpen: () => {
      target.streaming = true
    },
    onMeta: (data: { sessionId: string; intent: AiIntent | null; degraded?: boolean }) => {
      if (data.sessionId) sessionId.value = data.sessionId
      target.intent = data.intent
      if (data.degraded) target.degraded = true
    },
    onIntent: (data: { intent: AiIntent }) => {
      target.intent = data.intent
    },
    onTool: (data: {
      name: string
      latencyMs: number
    }) => {
      const trace = {
        id: uid(),
        name: data.name,
        label: toolLabel(data.name),
        status: 'loading' as const,
        latencyMs: data.latencyMs
      }
      target.tools = [...(target.tools ?? []), trace]
      const traceId = trace.id
      window.setTimeout(() => {
        const found = target.tools?.find((tool) => tool.id === traceId)
        if (found) found.status = 'done'
      }, 650)
      scrollToBottom()
    },
    onCitation: (data: {
      docId: string
      title: string
      score: number
      snippet: string
    }) => {
      if (!target.citations?.some((item) => item.docId === data.docId)) {
        target.citations = [...(target.citations ?? []), { ...data }]
      }
      scrollToBottom()
    },
    onDelta: (text: string) => {
      target.content += text
      target.streaming = true
      markToolsDone(target)
      scrollToBottom()
    },
    onDone: (data: {
      sessionId?: string
      degraded?: boolean
      provider?: string
      latencyMs: number
    }) => {
      target.streaming = false
      markToolsDone(target)
      target.degraded = data.degraded ?? target.degraded
      target.provider = data.provider
      target.latencyMs = data.latencyMs
      if (data.sessionId) sessionId.value = data.sessionId
      scrollToBottom()
    },
    onError: (error: { message: string }) => {
      target.streaming = false
      target.error = error.message
      markToolsDone(target)
      showToast({ message: error.message, position: 'bottom', duration: 2600 })
      scrollToBottom()
    },
    onClose: () => {
      target.streaming = false
      markToolsDone(target)
      if (!target.content && !target.error) {
        target.error = '回答中断了，请再试一次'
      }
      scrollToBottom()
    }
  }

  try {
    await sse.start(
      {
        sessionId: sessionId.value || undefined,
        message: content,
        clientMsgId
      },
      handlers
    )
  } finally {
    target.streaming = false
    markToolsDone(target)
    if (!target.content && !target.error) {
      target.error = '没有收到回答，请再试一次'
    }
    scrollToBottom()
  }
}

function send(): void {
  if (!canSend.value) return
  void ask(draft.value)
}

function retry(message: ChatMessage): void {
  if (streaming.value) return
  const index = messages.value.findIndex((item) => item.id === message.id)
  if (index < 1) return
  const userMessage = messages.value[index - 1]
  if (userMessage.role !== 'user') return
  const clientMsgId = message.clientMsgId
  messages.value.splice(index, 1)
  void ask(userMessage.content, { clientMsgId, addUser: false })
}

async function clearChat(): Promise<void> {
  if (!messages.value.length && !sessionId.value) {
    showToast({ message: '还没有对话内容', position: 'bottom' })
    return
  }
  try {
    await showConfirmDialog({
      title: '清空会话',
      message: '确定清空当前对话吗？清空后无法恢复。',
      confirmButtonText: '清空',
      confirmButtonColor: '#EF4444'
    })
  } catch {
    return
  }

  sse.abort()
  if (sessionId.value) {
    try {
      await deleteConversation(sessionId.value)
    } catch {
      // 会话可能已不存在，忽略即可
    }
  }
  messages.value = []
  sessionId.value = ''
  expandedCitations.value = new Set()
  draft.value = ''
  await nextTick()
  autoGrow()
  showToast({ message: '会话已清空', position: 'bottom' })
}

function onKeydown(event: KeyboardEvent): void {
  if (event.key === 'Enter' && !event.shiftKey && !event.isComposing) {
    event.preventDefault()
    send()
  }
}

watch(draft, () => {
  void nextTick(autoGrow)
})

onMounted(() => {
  autoGrow()
})

onBeforeUnmount(() => {
  cancelAnimationFrame(scrollFrame)
  sse.abort()
})

/** 点踩原因选项（与后端枚举保持一致） */
const FEEDBACK_REASONS = [
  { value: 'NOT_RELEVANT', label: '答非所问' },
  { value: 'WRONG_FACT', label: '事实错误' },
  { value: 'TOO_LONG', label: '太啰嗦' },
  { value: 'UNSAFE', label: '建议有风险' },
  { value: 'OTHER', label: '其他' }
]

const reasonVisible = ref(false)
const pendingMessage = ref<ChatMessage | null>(null)

async function sendFeedback(message: ChatMessage, rating: 1 | -1, reason?: string): Promise<void> {
  if (!message.messageId) {
    showToast({ message: '这条回答还没保存完成，请稍后再试', position: 'bottom' })
    return
  }
  try {
    await submitFeedback(message.messageId, rating, reason)
    message.feedback = rating
    showToast({
      message: rating === 1 ? '感谢反馈' : '已记录，我们会持续优化',
      position: 'bottom'
    })
  } catch {
    showToast({ message: '提交失败，请稍后重试', position: 'bottom' })
  }
}

function onThumbUp(message: ChatMessage): void {
  void sendFeedback(message, 1)
}

function onThumbDown(message: ChatMessage): void {
  pendingMessage.value = message
  reasonVisible.value = true
}

function pickReason(action: { value: string; name: string }): void {
  reasonVisible.value = false
  if (pendingMessage.value) {
    void sendFeedback(pendingMessage.value, -1, action.value)
  }
  pendingMessage.value = null
}

</script>

<template>
  <div class="ai-page">
    <header class="ai-header">
      <span class="ai-header__bot">
        <svg viewBox="0 0 24 24" width="23" height="23" fill="none" aria-hidden="true">
          <path
            d="M12 3.3c-4.8 0-8.7 3.45-8.7 7.7 0 2.32 1.16 4.4 3 5.8l-.62 3.34 3.6-1.73c.85.2 1.76.3 2.72.3 4.8 0 8.7-3.45 8.7-7.7S16.8 3.3 12 3.3Z"
            stroke="currentColor"
            stroke-width="1.6"
            stroke-linejoin="round"
          />
          <path
            d="M8.3 11h.01M12 11h.01M15.7 11h.01"
            stroke="currentColor"
            stroke-width="2.2"
            stroke-linecap="round"
          />
        </svg>
        <i class="ai-header__spark" />
      </span>
      <div class="ai-header__info">
        <h1 class="ai-header__name">
          糖糖
          <span class="ai-header__badge">AI</span>
        </h1>
        <p class="ai-header__status"><i />在线 · 你的 AI 健康顾问</p>
      </div>
      <button
        class="ai-header__clear"
        type="button"
        aria-label="清空会话"
        @click="clearChat"
      >
        <van-icon name="delete-o" size="18" />
      </button>
    </header>

    <div ref="scrollRef" class="ai-scroll">
      <div v-if="isEmpty" class="welcome">
        <div class="welcome__bot">
          <span class="welcome__ring" />
          <span class="welcome__avatar">
            <svg viewBox="0 0 24 24" width="34" height="34" fill="none" aria-hidden="true">
              <path
                d="M12 3.3c-4.8 0-8.7 3.45-8.7 7.7 0 2.32 1.16 4.4 3 5.8l-.62 3.34 3.6-1.73c.85.2 1.76.3 2.72.3 4.8 0 8.7-3.45 8.7-7.7S16.8 3.3 12 3.3Z"
                stroke="currentColor"
                stroke-width="1.6"
                stroke-linejoin="round"
              />
              <path
                d="M8.3 11h.01M12 11h.01M15.7 11h.01"
                stroke="currentColor"
                stroke-width="2.2"
                stroke-linecap="round"
              />
            </svg>
          </span>
        </div>

        <h2 class="welcome__title">你好，我是糖糖</h2>
        <p class="welcome__desc">
          我会结合你的血糖记录，聊饮食、运动和用药<br />
          每一次回答，都尽量说得明白、做得具体
        </p>

        <div class="capability-grid">
          <div v-for="item in capabilities" :key="item.title" class="capability-card">
            <span class="capability-card__icon">
              <van-icon :name="item.icon" />
            </span>
            <span class="capability-card__title">{{ item.title }}</span>
            <span class="capability-card__desc">{{ item.desc }}</span>
          </div>
        </div>

        <div class="suggestions">
          <p class="suggestions__label">猜你想问</p>
          <button
            v-for="question in suggestions"
            :key="question"
            class="suggestion"
            type="button"
            @click="ask(question)"
          >
            <span>{{ question }}</span>
            <van-icon name="arrow" size="11" />
          </button>
        </div>
      </div>

      <div v-else class="messages">
        <div
          v-for="message in messages"
          :key="message.id"
          class="message"
          :class="`message--${message.role}`"
        >
          <span v-if="message.role === 'assistant'" class="message__avatar">
            <svg viewBox="0 0 24 24" width="17" height="17" fill="none" aria-hidden="true">
              <path
                d="M12 3.3c-4.8 0-8.7 3.45-8.7 7.7 0 2.32 1.16 4.4 3 5.8l-.62 3.34 3.6-1.73c.85.2 1.76.3 2.72.3 4.8 0 8.7-3.45 8.7-7.7S16.8 3.3 12 3.3Z"
                stroke="currentColor"
                stroke-width="1.9"
                stroke-linejoin="round"
              />
              <path
                d="M8.3 11h.01M12 11h.01M15.7 11h.01"
                stroke="currentColor"
                stroke-width="2.4"
                stroke-linecap="round"
              />
            </svg>
          </span>

          <div class="message__body">
            <div class="bubble" :class="{ 'bubble--error': message.error }">
              <template v-if="message.role === 'user'">
                <p class="user-text">{{ message.content }}</p>
              </template>

              <template v-else>
                <div v-if="!message.content && message.streaming" class="typing">
                  <i />
                  <i />
                  <i />
                </div>

                <div
                  v-else-if="message.content"
                  class="md-body"
                  v-html="messageHtml(message)"
                />

                <p v-else-if="!message.error" class="empty-reply">糖糖正在整理回答…</p>

                <div v-if="message.tools?.length" class="tool-list">
                  <span
                    v-for="tool in message.tools"
                    :key="tool.id"
                    class="tool-chip"
                    :class="{ 'is-done': tool.status === 'done' }"
                  >
                    <i v-if="tool.status === 'loading'" class="tool-spinner" />
                    <van-icon v-else name="success" size="11" />
                    {{ tool.status === 'loading' ? '正在查询：' : '已查询：' }}{{ tool.label }}
                    <em v-if="tool.latencyMs">{{ tool.latencyMs }}ms</em>
                  </span>
                </div>

                <div v-if="message.citations?.length" class="citations">
                  <button
                    class="citations__toggle"
                    type="button"
                    @click="toggleCitations(message.id)"
                  >
                    <van-icon name="bookmark-o" size="12" />
                    参考 {{ message.citations.length }} 篇资料
                    <van-icon
                      :name="isCitationsExpanded(message.id) ? 'arrow-up' : 'arrow-down'"
                      size="10"
                    />
                  </button>
                  <ul v-if="isCitationsExpanded(message.id)" class="citations__list">
                    <li v-for="citation in message.citations" :key="citation.docId">
                      <div class="citations__head">
                        <span class="citations__title">{{ citation.title }}</span>
                        <span class="citations__score">{{ formatPercent(citation.score) }}</span>
                      </div>
                      <p class="citations__snippet">{{ citation.snippet }}</p>
                    </li>
                  </ul>
                </div>

                <div v-if="!message.streaming && message.messageId" class="feedback-bar">
                  <span class="feedback-bar__label">这个回答有帮助吗？</span>
                  <button
                    type="button"
                    class="feedback-btn"
                    :class="{ 'is-active': message.feedback === 1 }"
                    @click="onThumbUp(message)"
                  >
                    <van-icon name="good-job-o" size="14" /> 有用
                  </button>
                  <button
                    type="button"
                    class="feedback-btn"
                    :class="{ 'is-active': message.feedback === -1 }"
                    @click="onThumbDown(message)"
                  >
                    <van-icon name="good-job" size="14" /> 没用
                  </button>
                </div>

                <div v-if="message.degraded" class="degraded-note">
                  <van-icon name="info-o" size="12" />
                  本次由本地规则生成，建议结合医生意见
                </div>

                <div v-if="message.error" class="message-error">
                  <div class="message-error__text">
                    <van-icon name="warning-o" size="13" />
                    <span>{{ message.error }}</span>
                  </div>
                  <button type="button" @click="retry(message)">重新发送</button>
                </div>

                <div
                  v-if="message.intent && !message.streaming && !message.error"
                  class="intent-tag"
                >
                  <van-icon name="star-o" size="10" />
                  {{ intentLabel(message.intent) }}
                </div>
              </template>
            </div>

            <div class="message__meta">
              <span>{{ formatTime(message.createdAt) }}</span>
              <span v-if="message.role === 'assistant' && message.provider" class="message__provider">
                {{ message.provider }}
              </span>
            </div>
          </div>
        </div>
      </div>
    </div>

    <div class="ai-composer">
      <div class="composer">
        <textarea
          ref="textareaRef"
          v-model="draft"
          class="composer__input"
          rows="1"
          maxlength="300"
          placeholder="问问糖糖，比如：早餐吃什么…"
          @input="autoGrow"
          @keydown="onKeydown"
        />
        <button
          class="composer__send"
          type="button"
          :disabled="!canSend"
          aria-label="发送"
          @click="send"
        >
          <svg viewBox="0 0 24 24" width="19" height="19" fill="none" aria-hidden="true">
            <path
              d="M20.2 3.8 4.1 10.3c-.8.3-.8 1.4 0 1.7l5.2 2 2 5.2c.3.8 1.4.8 1.7 0l6.5-16.1c.3-.8-.5-1.1-1.3-.3Z"
              fill="currentColor"
            />
          </svg>
        </button>
      </div>
      <p class="composer__tip">AI 建议仅供参考，紧急情况请及时就医</p>
    </div>
  </div>

    <van-action-sheet
      v-model:show="reasonVisible"
      title="哪里不合适？"
      :actions="FEEDBACK_REASONS.map((item) => ({ name: item.label, value: item.value }))"
      cancel-text="取消"
      close-on-click-action
      @select="pickReason"
    />
</template>

<style scoped lang="scss">
.ai-page {
  display: flex;
  flex-direction: column;
  height: calc(100vh - var(--gp-tabbar-height) - env(safe-area-inset-bottom, 0px));
  height: calc(100dvh - var(--gp-tabbar-height) - env(safe-area-inset-bottom, 0px));
  padding-bottom: 0;
  overflow: hidden;
  background: #f4f7f9;
  animation: gp-page-in 0.35s ease both;
}

.ai-header {
  position: relative;
  z-index: 5;
  display: flex;
  align-items: center;
  gap: 11px;
  flex-shrink: 0;
  height: calc(68px + env(safe-area-inset-top, 0px));
  padding: env(safe-area-inset-top, 0px) 16px 0;
  background: rgba(255, 255, 255, 0.94);
  border-bottom: 1px solid #edf2f3;
  backdrop-filter: blur(16px);
  -webkit-backdrop-filter: blur(16px);
}

.ai-header__bot {
  position: relative;
  display: grid;
  place-items: center;
  flex-shrink: 0;
  width: 42px;
  height: 42px;
  border-radius: 14px;
  color: #fff;
  background: linear-gradient(135deg, #12b5a5, #38d9c0);
  box-shadow: 0 5px 14px rgba(18, 181, 165, 0.28);
}

.ai-header__spark {
  position: absolute;
  top: 7px;
  right: 7px;
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: #fff;
  box-shadow: 0 0 6px rgba(255, 255, 255, 0.9);
}

.ai-header__info {
  flex: 1;
  min-width: 0;
}

.ai-header__name {
  display: flex;
  align-items: center;
  gap: 5px;
  color: #16323a;
  font-size: 16px;
  font-weight: 600;
}

.ai-header__badge {
  padding: 1px 5px;
  border-radius: 5px;
  color: #0e9e91;
  background: #e7f8f5;
  font-size: 8px;
  font-weight: 700;
  letter-spacing: 0.5px;
}

.ai-header__status {
  display: flex;
  align-items: center;
  gap: 4px;
  margin-top: 2px;
  color: #9aafb7;
  font-size: 10px;

  i {
    width: 6px;
    height: 6px;
    border-radius: 50%;
    background: #22c55e;
    animation: gp-pulse-ring 2.4s ease-out infinite;
  }
}

.ai-header__clear {
  display: grid;
  place-items: center;
  flex-shrink: 0;
  width: 34px;
  height: 34px;
  padding: 0;
  border: none;
  border-radius: 50%;
  color: #9aafb7;
  background: #f4f8f8;
  transition:
    color 0.18s ease,
    transform 0.16s ease;

  &:active {
    color: #ef4444;
    transform: scale(0.92);
  }
}

.ai-scroll {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  overscroll-behavior: contain;
  background-image: radial-gradient(rgba(18, 181, 165, 0.05) 0.8px, transparent 0.8px);
  background-size: 18px 18px;
}

.welcome {
  display: flex;
  flex-direction: column;
  align-items: center;
  padding: 28px 20px 24px;
}

.welcome__bot {
  position: relative;
  display: grid;
  place-items: center;
  width: 86px;
  height: 86px;
}

.welcome__ring {
  position: absolute;
  inset: 0;
  border-radius: 50%;
  background: radial-gradient(circle, rgba(18, 181, 165, 0.14), transparent 66%);
  animation: gp-pulse 4s ease-in-out infinite;
}

.welcome__avatar {
  position: relative;
  display: grid;
  place-items: center;
  width: 66px;
  height: 66px;
  border: 4px solid #fff;
  border-radius: 22px;
  color: #fff;
  background: linear-gradient(135deg, #12b5a5, #38d9c0);
  box-shadow: 0 12px 28px rgba(18, 181, 165, 0.3);
}

.welcome__title {
  margin-top: 10px;
  color: #16323a;
  font-size: 20px;
  font-weight: 600;
  letter-spacing: 0.2px;
}

.welcome__desc {
  margin-top: 6px;
  color: #9aafb7;
  font-size: 11px;
  line-height: 1.7;
  text-align: center;
}

.capability-grid {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 8px;
  width: 100%;
  margin-top: 18px;
}

.capability-card {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 5px;
  padding: 12px 10px;
  border: 1px solid rgba(18, 181, 165, 0.08);
  border-radius: 14px;
  background: #fff;
  box-shadow: 0 4px 14px rgba(12, 74, 74, 0.04);
}

.capability-card__icon {
  display: grid;
  place-items: center;
  width: 28px;
  height: 28px;
  border-radius: 9px;
  color: #0e9e91;
  background: #e7f8f5;
  font-size: 15px;
}

.capability-card__title {
  color: #16323a;
  font-size: 11px;
  font-weight: 600;
}

.capability-card__desc {
  color: #b2c3c9;
  font-size: 9px;
}

.suggestions {
  width: 100%;
  margin-top: 20px;
}

.suggestions__label {
  margin: 0 2px 8px;
  color: #9aafb7;
  font-size: 10px;
  letter-spacing: 0.3px;
}

.suggestion {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  width: 100%;
  margin-bottom: 7px;
  padding: 12px 14px;
  border: 1px solid #e8f1f0;
  border-radius: 14px 14px 14px 4px;
  color: #4d666f;
  background: #fff;
  box-shadow: 0 3px 12px rgba(12, 74, 74, 0.04);
  font-size: 12px;
  text-align: left;
  transition:
    border-color 0.18s ease,
    transform 0.16s ease;

  &:active {
    border-color: rgba(18, 181, 165, 0.35);
    transform: scale(0.985);
  }

  :deep(.van-icon) {
    flex-shrink: 0;
    color: #12b5a5;
  }
}

.messages {
  display: flex;
  flex-direction: column;
  gap: 16px;
  padding: 18px 14px 22px;
}

.message {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  animation: gp-fade-up 0.32s cubic-bezier(0.22, 1, 0.36, 1) both;

  &--user {
    justify-content: flex-end;
  }
}

.message__avatar {
  display: grid;
  place-items: center;
  flex-shrink: 0;
  width: 30px;
  height: 30px;
  margin-top: 2px;
  border: 2px solid #fff;
  border-radius: 10px;
  color: #fff;
  background: linear-gradient(135deg, #12b5a5, #38d9c0);
  box-shadow: 0 4px 10px rgba(18, 181, 165, 0.2);
}

.message__body {
  display: flex;
  flex-direction: column;
  max-width: 82%;
  min-width: 0;

  .message--user & {
    align-items: flex-end;
  }
}

.bubble {
  position: relative;
  max-width: 100%;
  padding: 11px 13px;
  border-radius: 4px 15px 15px 15px;
  color: #16323a;
  background: #fff;
  box-shadow: 0 4px 14px rgba(12, 74, 74, 0.06);
  font-size: 13px;
  line-height: 1.7;
  word-break: break-word;
  overflow-wrap: anywhere;

  .message--user & {
    border-radius: 15px 4px 15px 15px;
    color: #fff;
    background: linear-gradient(135deg, #12b5a5, #38d9c0);
    box-shadow: 0 6px 16px rgba(18, 181, 165, 0.22);
  }

  &--error {
    border: 1px solid rgba(239, 68, 68, 0.14);
  }
}

.user-text {
  margin: 0;
  white-space: pre-wrap;
  line-height: 1.65;
}

.md-body {
  margin: 0;

  :deep(p) {
    margin: 0;
  }

  :deep(.md-gap) {
    height: 6px;
  }

  :deep(.md-heading) {
    margin: 2px 0 4px;
    color: #0e9e91;
    font-size: 13px;
    font-weight: 600;
  }

  :deep(strong) {
    color: #0b7c72;
    font-weight: 600;
  }

  :deep(ul),
  :deep(ol) {
    margin: 5px 0 3px;
    padding-left: 16px;
  }

  :deep(ul li) {
    list-style: none;
    position: relative;
    padding-left: 10px;
    margin: 3px 0;

    &::before {
      content: '';
      position: absolute;
      left: 0;
      top: 9px;
      width: 4px;
      height: 4px;
      border-radius: 50%;
      background: #38d9c0;
    }
  }

  :deep(ol) {
    list-style: decimal;
    padding-left: 18px;
  }

  :deep(ol li) {
    margin: 3px 0;
    padding-left: 2px;
  }

  :deep(code) {
    padding: 1px 5px;
    border-radius: 5px;
    color: #0b7c72;
    background: #eefaf8;
    font-size: 12px;
  }

  :deep(.ai-cursor) {
    display: inline-block;
    width: 2px;
    height: 13px;
    margin-left: 2px;
    vertical-align: -2px;
    border-radius: 1px;
    background: #12b5a5;
    animation: gp-blink 0.9s step-end infinite;
  }
}

.typing {
  display: flex;
  align-items: center;
  gap: 4px;
  height: 18px;

  i {
    width: 6px;
    height: 6px;
    border-radius: 50%;
    background: #12b5a5;
    opacity: 0.35;
    animation: typing-bounce 1.1s ease-in-out infinite;

    &:nth-child(2) {
      animation-delay: 0.15s;
    }

    &:nth-child(3) {
      animation-delay: 0.3s;
    }
  }
}

@keyframes typing-bounce {
  0%,
  60%,
  100% {
    transform: translateY(0);
    opacity: 0.3;
  }
  30% {
    transform: translateY(-4px);
    opacity: 0.9;
  }
}

.empty-reply {
  margin: 0;
  color: #9aafb7;
  font-size: 12px;
}

.tool-list {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 5px;
  margin-top: 10px;
  padding-top: 9px;
  border-top: 1px dashed #edf3f4;
}

.tool-chip {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 4px 8px;
  border-radius: 8px;
  color: #6b8089;
  background: #f4f8f8;
  font-size: 10px;
  line-height: 1.4;

  &.is-done {
    color: #0e9e91;
    background: #eefaf8;
  }

  em {
    margin-left: 2px;
    color: #b2c3c9;
    font-style: normal;
    font-size: 9px;
  }
}

.tool-spinner {
  width: 10px;
  height: 10px;
  border: 1.5px solid rgba(18, 181, 165, 0.2);
  border-top-color: #12b5a5;
  border-radius: 50%;
  animation: gp-spin 0.7s linear infinite;
}

.citations {
  margin-top: 10px;
  padding-top: 8px;
  border-top: 1px dashed #edf3f4;
}

.citations__toggle {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 0;
  border: none;
  color: #0e9e91;
  background: transparent;
  font-size: 10px;
}

.citations__list {
  margin-top: 7px;

  li {
    padding: 7px 9px;
    border-radius: 9px;
    background: #f7fbfb;

    & + li {
      margin-top: 5px;
    }
  }
}

.citations__head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 6px;
}

.citations__title {
  color: #4d666f;
  font-size: 10px;
  font-weight: 600;
  line-height: 1.5;
}

.citations__score {
  flex-shrink: 0;
  color: #9aafb7;
  font-size: 9px;
}

.citations__snippet {
  margin-top: 2px;
  color: #9aafb7;
  font-size: 9px;
  line-height: 1.55;
}

.degraded-note {
  display: flex;
  align-items: flex-start;
  gap: 4px;
  margin-top: 10px;
  padding: 7px 9px;
  border-radius: 8px;
  color: #a16207;
  background: #fffbeb;
  font-size: 9px;
  line-height: 1.5;
}

.message-error {
  margin-top: 9px;
  padding-top: 8px;
  border-top: 1px dashed rgba(239, 68, 68, 0.16);
}

.message-error__text {
  display: flex;
  align-items: flex-start;
  gap: 4px;
  color: #dc2626;
  font-size: 10px;
  line-height: 1.5;
}

.message-error button {
  margin-top: 6px;
  padding: 3px 9px;
  border: 1px solid rgba(18, 181, 165, 0.25);
  border-radius: 999px;
  color: #0e9e91;
  background: #fff;
  font-size: 9px;
}

.intent-tag {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  margin-top: 9px;
  padding: 2px 7px;
  border-radius: 999px;
  color: #8aa0a8;
  background: #f4f8f8;
  font-size: 9px;
}

.message__meta {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-top: 4px;
  padding: 0 3px;
  color: #b2c3c9;
  font-size: 9px;
}

.message__provider {
  padding: 0 4px;
  border-radius: 4px;
  background: #eef4f4;
  color: #9aafb7;
  font-size: 8px;
}

.ai-composer {
  flex-shrink: 0;
  padding: 9px 14px;
  background: rgba(255, 255, 255, 0.96);
  border-top: 1px solid #edf2f3;
  backdrop-filter: blur(14px);
  -webkit-backdrop-filter: blur(14px);
}

.composer {
  display: flex;
  align-items: flex-end;
  gap: 8px;
  padding: 5px 5px 5px 13px;
  border: 1px solid #e8f0f0;
  border-radius: 22px;
  background: #f6fafa;
  transition: border-color 0.2s ease;

  &:focus-within {
    border-color: rgba(18, 181, 165, 0.4);
    background: #fff;
  }
}

.composer__input {
  flex: 1;
  min-height: 26px;
  max-height: 92px;
  padding: 6px 0;
  border: none;
  outline: none;
  resize: none;
  color: #16323a;
  background: transparent;
  font-size: 13px;
  line-height: 1.55;

  &::placeholder {
    color: #b2c3c9;
  }
}

.composer__send {
  display: grid;
  place-items: center;
  flex-shrink: 0;
  width: 38px;
  height: 38px;
  padding: 0;
  border: none;
  border-radius: 50%;
  color: #fff;
  background: linear-gradient(135deg, #12b5a5, #38d9c0);
  box-shadow: 0 5px 12px rgba(18, 181, 165, 0.28);
  transition:
    opacity 0.18s ease,
    transform 0.16s ease;

  &:disabled {
    color: #b2c3c9;
    background: #edf3f4;
    box-shadow: none;
  }

  &:not(:disabled):active {
    transform: scale(0.9);
  }
}

.composer__tip {
  margin-top: 5px;
  color: #b2c3c9;
  font-size: 8px;
  text-align: center;
  letter-spacing: 0.2px;
}

.feedback-bar {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 10px;
  padding-top: 10px;
  border-top: 1px dashed rgba(18, 181, 165, 0.18);
  font-size: 12px;
  color: #8aa0a8;
}

.feedback-bar__label {
  flex: 1;
}

.feedback-btn {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  padding: 3px 10px;
  border: 1px solid rgba(18, 181, 165, 0.24);
  border-radius: 999px;
  background: #fff;
  color: #5c7a83;
  font-size: 12px;
  cursor: pointer;
  transition: all 0.16s ease;
}

.feedback-btn.is-active {
  border-color: #12b5a5;
  color: #0e9487;
  background: rgba(18, 181, 165, 0.1);
}

</style>

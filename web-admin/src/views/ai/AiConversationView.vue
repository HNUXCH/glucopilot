<template>
  <div class="gp-view ai-view">
    <PageHeader
      eyebrow="AI Conversation Audit"
      title="AI 会话审计"
      description="追溯 AI 健康顾问的回复、知识引用与工具调用链路"
    >
      <el-button :loading="refreshing" @click="refreshAll">
        <el-icon v-if="!refreshing"><Refresh /></el-icon>
        刷新
      </el-button>
    </PageHeader>

    <section class="ai-summary">
      <div v-if="statsLoading" class="summary-metric">
        <span class="sk sk--icon" />
        <div class="summary-metric__body">
          <span class="sk sk--label" />
          <span class="sk sk--value" />
          <span class="sk sk--hint" />
        </div>
      </div>
      <div v-else class="summary-metric">
        <span class="summary-metric__icon is-primary">
          <el-icon :size="20"><ChatDotRound /></el-icon>
        </span>
        <div class="summary-metric__body">
          <span class="summary-metric__label">总对话量</span>
          <b class="summary-metric__value">
            {{ statsFailed ? '—' : formatNumber(stats?.totalChats ?? 0) }}
            <small>次</small>
          </b>
          <span class="summary-metric__hint">近 7 天 AI 健康咨询</span>
        </div>
      </div>

      <div v-if="statsLoading" class="summary-metric summary-metric--second">
        <span class="sk sk--icon" />
        <div class="summary-metric__body">
          <span class="sk sk--label" />
          <span class="sk sk--value" />
          <span class="sk sk--hint" />
        </div>
      </div>
      <div v-else class="summary-metric summary-metric--second">
        <span class="summary-metric__icon is-info">
          <el-icon :size="20"><Timer /></el-icon>
        </span>
        <div class="summary-metric__body">
          <span class="summary-metric__label">平均响应延迟</span>
          <b class="summary-metric__value">
            {{ statsFailed ? '—' : formatDuration(stats?.avgLatencyMs) }}
          </b>
          <span class="summary-metric__hint">{{ statsFailed ? '统计接口暂不可用' : providerSummary }}</span>
        </div>
      </div>

      <div class="summary-chart">
        <div class="summary-chart__head">
          <b>意图分布</b>
          <span>近 7 天占比</span>
        </div>
        <div class="summary-chart__body">
          <div ref="intentChartEl" class="chart-fill" />
          <div v-if="statsLoading" class="mini-mask">
            <span class="mini-spinner" />
            正在加载统计
          </div>
          <div v-else-if="intentItems.length === 0" class="mini-mask">
            <span>暂无意图数据</span>
            <button v-if="statsFailed" type="button" @click="loadStats">重试</button>
          </div>
        </div>
      </div>
    </section>

    <div class="chat-layout">
      <aside class="conversation-panel">
        <header class="conversation-panel__head">
          <div>
            <h3>会话列表</h3>
            <span>{{ filteredConversations.length }} 个会话</span>
          </div>
          <button
            type="button"
            class="mini-icon-btn"
            title="刷新会话"
            :disabled="listLoading"
            @click="loadConversations"
          >
            <el-icon :size="14"><Refresh /></el-icon>
          </button>
        </header>

        <div class="conversation-panel__search">
          <el-input v-model="searchKeyword" placeholder="搜索患者 / 会话" clearable>
            <template #prefix>
              <el-icon><Search /></el-icon>
            </template>
          </el-input>
        </div>

        <div class="conversation-panel__list">
          <div v-if="listLoading" class="conv-skeleton">
            <div v-for="index in 6" :key="index" class="conv-skeleton__row">
              <span class="conv-skeleton__avatar" />
              <div class="conv-skeleton__lines">
                <span />
                <span />
              </div>
            </div>
          </div>

          <EmptyState
            v-else-if="listFailed"
            compact
            tone="error"
            title="会话加载失败"
            description="请确认后端服务或稍后重试"
          >
            <el-button size="small" @click="loadConversations">重新加载</el-button>
          </EmptyState>

          <EmptyState
            v-else-if="filteredConversations.length === 0"
            compact
            title="暂无会话"
            description="患者发起 AI 咨询后会出现在这里"
          />

          <template v-else>
            <button
              v-for="conversation in filteredConversations"
              :key="conversation.sessionId"
              type="button"
              class="conv-item"
              :class="{ 'is-active': conversation.sessionId === selectedSessionId }"
              @click="selectConversation(conversation)"
            >
              <el-avatar :size="34" class="conv-item__avatar">
                {{ initialOf(patientName(conversation)) }}
              </el-avatar>
              <span class="conv-item__main">
                <span class="conv-item__top">
                  <b>{{ patientName(conversation) }}</b>
                  <small>{{ formatRelativeTime(conversation.lastMessageAt) }}</small>
                </span>
                <span class="conv-item__title">{{ conversation.title || 'AI 健康咨询' }}</span>
                <span class="conv-item__meta">
                  <span class="conv-item__count">{{ conversation.messageCount ?? 0 }} 条消息</span>
                  <span v-if="conversation.intent" class="conv-item__intent">
                    {{ aiIntentLabel(conversation.intent) }}
                  </span>
                </span>
              </span>
            </button>
          </template>
        </div>
      </aside>

      <section class="chat-panel">
        <template v-if="selectedConversation">
          <header class="chat-head">
            <div class="chat-head__patient">
              <el-avatar :size="34" class="chat-head__avatar">
                {{ initialOf(chatPatientName) }}
              </el-avatar>
              <div class="chat-head__info">
                <b>{{ chatPatientName }}</b>
                <span class="gp-mono" :title="selectedConversation.sessionId">
                  {{ selectedConversation.sessionId }}
                </span>
              </div>
            </div>
            <div class="chat-head__meta">
              <span>{{ messages.length }} 条消息</span>
              <span v-if="currentProvider" class="provider-chip">{{ currentProvider }}</span>
            </div>
          </header>

          <div ref="messageScrollEl" class="chat-body">
            <div v-if="messagesLoading" class="msg-skeleton">
              <div
                v-for="index in 4"
                :key="index"
                class="msg-skeleton__row"
                :class="{ 'is-user': index % 2 === 0 }"
              >
                <span class="msg-skeleton__avatar" />
                <div class="msg-skeleton__bubble">
                  <span />
                  <span />
                </div>
              </div>
            </div>

            <EmptyState
              v-else-if="messagesFailed"
              tone="error"
              title="对话记录加载失败"
              description="请重试，或检查后端会话审计接口"
            >
              <el-button size="small" @click="reloadMessages">重新加载</el-button>
            </EmptyState>

            <EmptyState
              v-else-if="messages.length === 0"
              compact
              title="该会话暂无消息"
              description="会话可能已被清空或数据尚未落库"
            />

            <div v-else class="message-list">
              <div
                v-for="(message, index) in messages"
                :key="message.id ?? `${message.role}-${index}`"
                class="message"
                :class="message.role === 'user' ? 'is-user' : 'is-assistant'"
              >
                <div class="message__avatar" :class="message.role === 'user' ? 'is-user' : 'is-ai'">
                  <el-icon v-if="message.role !== 'user'" :size="15"><MagicStick /></el-icon>
                  <template v-else>{{ initialOf(chatPatientName) }}</template>
                </div>

                <div class="message__body">
                  <div class="message__bubble">{{ message.content }}</div>

                  <div v-if="message.role !== 'user'" class="message__tags">
                    <span v-if="message.intent" class="meta-tag is-intent">
                      {{ aiIntentLabel(message.intent) }}
                    </span>
                    <span v-if="message.provider" class="meta-tag">{{ message.provider }}</span>
                    <span v-if="message.latencyMs != null" class="meta-tag">
                      <el-icon :size="10"><Timer /></el-icon>
                      {{ formatDuration(message.latencyMs) }}
                    </span>
                  </div>

                  <div
                    v-if="message.retrievedChunks && message.retrievedChunks.length > 0"
                    class="message__section"
                  >
                    <span class="message__section-label">
                      知识库引用 · {{ message.retrievedChunks.length }}
                    </span>
                    <div class="citation-list">
                      <button
                        v-for="chunk in message.retrievedChunks"
                        :key="`${chunk.docId}-${chunk.title}`"
                        type="button"
                        class="citation-chip"
                        :title="citationTooltip(chunk)"
                      >
                        <el-icon :size="11"><Document /></el-icon>
                        <span class="citation-chip__title">{{ chunk.title }}</span>
                        <b>{{ formatPercent(chunk.score, 0) }}</b>
                      </button>
                    </div>
                  </div>

                  <div
                    v-if="message.toolCalls && message.toolCalls.length > 0"
                    class="message__section"
                  >
                    <span class="message__section-label">
                      工具调用 · {{ message.toolCalls.length }}
                    </span>
                    <div class="tool-list">
                      <span
                        v-for="(tool, toolIndex) in message.toolCalls"
                        :key="`${tool.name}-${toolIndex}`"
                        class="tool-chip"
                        :title="toolTooltip(tool)"
                      >
                        <el-icon :size="11"><Tools /></el-icon>
                        <span>{{ tool.name }}</span>
                        <small v-if="tool.latencyMs != null">{{ formatDuration(tool.latencyMs) }}</small>
                      </span>
                    </div>
                  </div>

                  <span class="message__time">
                    {{ formatDateTime(message.createdAt, 'MM-DD HH:mm') }}
                  </span>
                </div>
              </div>
            </div>
          </div>

          <footer class="chat-foot">
            <el-icon :size="12"><Lock /></el-icon>
            审计只读模式 · 消息不可编辑或撤回
          </footer>
        </template>

        <EmptyState
          v-else
          title="选择一个会话"
          description="从左侧选择患者对话，查看 AI 回复、知识引用与工具调用链路"
        />
      </section>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onMounted, ref } from 'vue'
import {
  ChatDotRound,
  Document,
  Lock,
  MagicStick,
  Refresh,
  Search,
  Timer,
  Tools,
} from '@element-plus/icons-vue'
import PageHeader from '@/components/PageHeader.vue'
import EmptyState from '@/components/EmptyState.vue'
import {
  fetchAiStats,
  fetchConversationMessages,
  fetchConversations,
} from '@/api/ai'
import type {
  AiCitation,
  AiConversation,
  AiMessage,
  AiStats,
  AiToolCall,
} from '@/types/ai'
import type { ListOrPage } from '@/types/common'
import {
  aiIntentLabel,
  formatDateTime,
  formatDuration,
  formatNumber,
  formatPercent,
  formatRelativeTime,
  initialOf,
} from '@/utils/format'
import { baseTooltip, chartPalette, useChart, type ChartOption } from '@/utils/chart'

const conversations = ref<AiConversation[]>([])
const stats = ref<AiStats | null>(null)
const selectedSessionId = ref('')
const messages = ref<AiMessage[]>([])
const searchKeyword = ref('')

const listLoading = ref(false)
const listFailed = ref(false)
const messagesLoading = ref(false)
const messagesFailed = ref(false)
const statsLoading = ref(false)
const statsFailed = ref(false)

const intentChartEl = ref<HTMLElement | null>(null)
const messageScrollEl = ref<HTMLElement | null>(null)

function toList<T>(value: ListOrPage<T>): T[] {
  return Array.isArray(value) ? value : value.records ?? []
}

function patientName(conversation: AiConversation): string {
  return (
    conversation.patientNickname ||
    conversation.patientName ||
    (conversation.patientId ? `患者 #${conversation.patientId}` : '匿名患者')
  )
}

const filteredConversations = computed(() => {
  const keyword = searchKeyword.value.trim().toLowerCase()
  if (!keyword) return conversations.value
  return conversations.value.filter((conversation) => {
    const text = `${patientName(conversation)} ${conversation.title ?? ''} ${conversation.sessionId}`.toLowerCase()
    return text.includes(keyword)
  })
})

const selectedConversation = computed(() =>
  conversations.value.find((conversation) => conversation.sessionId === selectedSessionId.value),
)

const chatPatientName = computed(() =>
  selectedConversation.value ? patientName(selectedConversation.value) : '患者',
)

const currentProvider = computed(() => {
  const message = messages.value.find((item) => Boolean(item.provider))
  return message?.provider ?? ''
})

const providerSummary = computed(() => {
  const list = stats.value?.providerUsage ?? []
  if (list.length === 0) return '端到端响应耗时'
  return list
    .slice(0, 3)
    .map((item) => `${item.provider ?? item.name ?? '未知'} ${formatNumber(item.count)}`)
    .join(' · ')
})

const intentItems = computed<Array<{ name: string; value: number }>>(() => {
  const list = (stats.value?.intentDistribution ?? [])
    .map((item) => ({
      name: aiIntentLabel(item.intent ?? item.name),
      value: item.count ?? 0,
    }))
    .filter((item) => item.value > 0)
    .sort((a, b) => b.value - a.value)

  if (list.length <= 6) return list
  const top = list.slice(0, 5)
  const rest = list.slice(5).reduce((sum, item) => sum + item.value, 0)
  return [...top, { name: '其他意图', value: rest }]
})

const intentCountMap = computed(
  () => new Map(intentItems.value.map((item) => [item.name, item.value])),
)

const intentOption = computed<ChartOption>(() => ({
  color: chartPalette,
  tooltip: baseTooltip({
    trigger: 'item',
    formatter: '{b}<br/><b>{c}</b> 次（{d}%）',
  }),
  title: {
    text: statsFailed.value ? '' : formatNumber(stats.value?.totalChats ?? 0),
    subtext: '总对话',
    left: '30%',
    top: '35%',
    textAlign: 'center',
    textStyle: {
      color: '#1F2D3D',
      fontSize: 16,
      fontWeight: 700,
    },
    subtextStyle: {
      color: '#94A3B8',
      fontSize: 8,
    },
  },
  legend: {
    right: 2,
    top: 'middle',
    orient: 'vertical',
    itemWidth: 6,
    itemHeight: 6,
    icon: 'circle',
    itemGap: 7,
    textStyle: { color: '#5E6D82', fontSize: 9.5 },
    formatter: (name: string) => {
      const count = intentCountMap.value.get(name)
      return count == null ? name : `${name}  ${count}`
    },
  },
  series: [
    {
      name: '意图分布',
      type: 'pie',
      center: ['30%', '50%'],
      radius: ['45%', '68%'],
      avoidLabelOverlap: true,
      itemStyle: { borderColor: '#fff', borderWidth: 2, borderRadius: 4 },
      label: { show: false },
      labelLine: { show: false },
      emphasis: { scale: true, scaleSize: 4 },
      data: intentItems.value,
    },
  ],
}))

useChart(intentChartEl, intentOption)

const refreshing = computed(() => listLoading.value || statsLoading.value)

async function loadStats(): Promise<void> {
  statsLoading.value = true
  statsFailed.value = false
  try {
    stats.value = await fetchAiStats(7)
  } catch {
    stats.value = null
    statsFailed.value = true
  } finally {
    statsLoading.value = false
  }
}

async function loadConversations(): Promise<void> {
  listLoading.value = true
  listFailed.value = false
  try {
    const result = await fetchConversations({ page: 1, size: 50 })
    conversations.value = toList(result)

    if (conversations.value.length === 0) {
      selectedSessionId.value = ''
      messages.value = []
      return
    }

    const selectedExists = conversations.value.some(
      (conversation) => conversation.sessionId === selectedSessionId.value,
    )
    if (!selectedExists) {
      selectedSessionId.value = conversations.value[0].sessionId
    }
    await loadMessages(selectedSessionId.value)
  } catch {
    conversations.value = []
    messages.value = []
    selectedSessionId.value = ''
    listFailed.value = true
  } finally {
    listLoading.value = false
  }
}

let messageRequestId = 0

async function loadMessages(sessionId: string): Promise<void> {
  const requestId = (messageRequestId += 1)
  messagesLoading.value = true
  messagesFailed.value = false
  messages.value = []

  try {
    const result = await fetchConversationMessages(sessionId)
    if (requestId !== messageRequestId) return
    messages.value = result ?? []
  } catch {
    if (requestId !== messageRequestId) return
    messagesFailed.value = true
    messages.value = []
  } finally {
    if (requestId === messageRequestId) {
      messagesLoading.value = false
      resetMessageScroll()
    }
  }
}

function reloadMessages(): void {
  if (selectedSessionId.value) {
    void loadMessages(selectedSessionId.value)
  }
}

function selectConversation(conversation: AiConversation): void {
  if (conversation.sessionId === selectedSessionId.value) return
  selectedSessionId.value = conversation.sessionId
  void loadMessages(conversation.sessionId)
}

function resetMessageScroll(): void {
  void nextTick(() => {
    requestAnimationFrame(() => {
      const element = messageScrollEl.value
      if (element) element.scrollTop = 0
    })
  })
}

function citationTooltip(chunk: AiCitation): string {
  const snippet = chunk.snippet ? `\n${chunk.snippet}` : ''
  return `${chunk.title}${snippet}\n\n相关度 ${formatPercent(chunk.score, 0)}`
}

function toolTooltip(tool: AiToolCall): string {
  const args = tool.arguments ? JSON.stringify(tool.arguments) : ''
  return `${tool.name}${args ? `\n参数：${args}` : ''}`.slice(0, 400)
}

async function refreshAll(): Promise<void> {
  if (refreshing.value) return
  await Promise.all([loadStats(), loadConversations()])
}

onMounted(() => {
  void refreshAll()
})
</script>

<style scoped lang="scss">
.ai-summary {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(0, 1fr) minmax(0, 1.42fr);
  min-height: 168px;
  overflow: hidden;
  background: var(--gp-card);
  border: 1px solid var(--gp-border);
  border-radius: var(--gp-radius-card);
  box-shadow: var(--gp-shadow-card);
}

.summary-metric {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 18px 20px;

  &--second {
    border-left: 1px solid var(--gp-border);
  }

  &__icon {
    display: grid;
    width: 42px;
    height: 42px;
    flex-shrink: 0;
    border-radius: 12px;
    place-items: center;

    &.is-primary {
      color: var(--gp-primary-dark);
      background: linear-gradient(145deg, #eafaf7, #d6f2ee);
    }

    &.is-info {
      color: #1d4ed8;
      background: linear-gradient(145deg, #eff6ff, #dbeafe);
    }
  }

  &__body {
    display: flex;
    flex-direction: column;
    min-width: 0;
  }

  &__label {
    color: var(--gp-text-secondary);
    font-size: 11.5px;
    font-weight: 500;
  }

  &__value {
    margin-top: 2px;
    color: var(--gp-text);
    font-size: 28px;
    font-weight: 700;
    line-height: 1.25;
    letter-spacing: -0.025em;
    font-variant-numeric: tabular-nums;

    small {
      margin-left: 3px;
      color: var(--gp-text-muted);
      font-size: 10px;
      font-weight: 400;
    }
  }

  &__hint {
    max-width: 190px;
    margin-top: 3px;
    overflow: hidden;
    color: var(--gp-text-muted);
    font-size: 10px;
    line-height: 1.5;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
}

.sk {
  display: block;
  background: linear-gradient(90deg, #f2f5f8 25%, #fafcfc 37%, #f2f5f8 63%);
  background-size: 400% 100%;
  border-radius: 5px;
  animation: gp-shimmer 1.4s ease infinite;

  &--icon {
    width: 42px;
    height: 42px;
    flex-shrink: 0;
    border-radius: 12px;
  }

  &--label {
    width: 64px;
    height: 9px;
  }

  &--value {
    width: 100px;
    height: 24px;
    margin-top: 6px;
  }

  &--hint {
    width: 120px;
    height: 8px;
    margin-top: 7px;
  }
}

.summary-chart {
  display: flex;
  flex-direction: column;
  min-width: 0;
  padding: 16px 16px 12px;
  border-left: 1px solid var(--gp-border);
  background: linear-gradient(180deg, #fff 0%, #fbfdfd 100%);

  &__head {
    display: flex;
    align-items: baseline;
    justify-content: space-between;
    padding: 0 2px 4px;

    b {
      color: var(--gp-text);
      font-size: 12.5px;
      font-weight: 600;
    }

    span {
      color: var(--gp-text-muted);
      font-size: 9.5px;
    }
  }

  &__body {
    position: relative;
    flex: 1;
    min-height: 116px;
  }
}

.chart-fill {
  width: 100%;
  height: 100%;
}

.mini-mask {
  position: absolute;
  inset: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 6px;
  color: var(--gp-text-muted);
  font-size: 10px;
  background: rgba(255, 255, 255, 0.92);

  button {
    padding: 2px 8px;
    color: var(--gp-primary-dark);
    font-size: 10px;
    background: var(--gp-primary-light);
    border: none;
    border-radius: 4px;
  }
}

.mini-spinner {
  width: 12px;
  height: 12px;
  border: 2px solid #e2ecea;
  border-top-color: var(--gp-primary);
  border-radius: 50%;
  animation: gp-spin 0.8s linear infinite;
}

.chat-layout {
  display: grid;
  grid-template-columns: 314px minmax(0, 1fr);
  gap: 16px;
  height: clamp(520px, calc(100vh - 360px), 720px);
}

.conversation-panel {
  display: flex;
  flex-direction: column;
  min-height: 0;
  overflow: hidden;
  background: var(--gp-card);
  border: 1px solid var(--gp-border);
  border-radius: var(--gp-radius-card);
  box-shadow: var(--gp-shadow-card);

  &__head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 10px;
    flex-shrink: 0;
    padding: 15px 16px 12px;

    h3 {
      color: var(--gp-text);
      font-size: 13.5px;
      font-weight: 600;
    }

    span {
      display: block;
      margin-top: 1px;
      color: var(--gp-text-muted);
      font-size: 9.5px;
    }
  }

  &__search {
    flex-shrink: 0;
    padding: 0 12px 10px;

    :deep(.el-input__wrapper) {
      background: #f7fafb;
    }

    :deep(.el-input__inner) {
      font-size: 12px;
    }

    :deep(.el-input__wrapper) {
      padding: 0 10px;
    }

    :deep(.el-input__inner) {
      height: 32px;
    }
  }

  &__list {
    flex: 1;
    min-height: 0;
    padding: 0 8px 8px;
    overflow-y: auto;
  }
}

.mini-icon-btn {
  display: grid;
  width: 26px;
  height: 26px;
  color: var(--gp-text-muted);
  background: #f5f8fa;
  border: none;
  border-radius: 6px;
  transition: all 0.18s var(--gp-ease);
  place-items: center;

  &:hover:not(:disabled) {
    color: var(--gp-primary-dark);
    background: var(--gp-primary-light);
  }

  &:disabled {
    cursor: not-allowed;
    opacity: 0.5;
  }
}

.conv-item {
  position: relative;
  display: flex;
  align-items: flex-start;
  gap: 10px;
  width: 100%;
  padding: 10px 9px;
  text-align: left;
  background: transparent;
  border: 1px solid transparent;
  border-radius: 9px;
  transition: all 0.18s var(--gp-ease);

  &:hover {
    background: #f7fbfa;
  }

  &.is-active {
    background: linear-gradient(90deg, rgba(18, 181, 165, 0.1), rgba(18, 181, 165, 0.03));
    border-color: #d8efeb;

    &::before {
      position: absolute;
      top: 50%;
      left: -1px;
      width: 3px;
      height: 20px;
      content: '';
      background: var(--gp-primary);
      border-radius: 0 3px 3px 0;
      transform: translateY(-50%);
    }

    .conv-item__top b {
      color: var(--gp-primary-dark);
    }
  }

  &__avatar {
    flex-shrink: 0;
    color: var(--gp-primary-dark);
    font-size: 11px;
    font-weight: 600;
    background: linear-gradient(135deg, #e6f7f5, #d0efec);
  }

  &__main {
    display: flex;
    flex-direction: column;
    min-width: 0;
    flex: 1;
  }

  &__top {
    display: flex;
    align-items: baseline;
    justify-content: space-between;
    gap: 6px;

    b {
      overflow: hidden;
      color: var(--gp-text);
      font-size: 11.5px;
      font-weight: 600;
      text-overflow: ellipsis;
      white-space: nowrap;
    }

    small {
      flex-shrink: 0;
      color: #b2bfcd;
      font-size: 8.5px;
      white-space: nowrap;
    }
  }

  &__title {
    margin-top: 1px;
    overflow: hidden;
    color: var(--gp-text-secondary);
    font-size: 10.5px;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  &__meta {
    display: flex;
    align-items: center;
    gap: 5px;
    margin-top: 5px;
  }

  &__count {
    color: var(--gp-text-muted);
    font-size: 8.5px;
    font-variant-numeric: tabular-nums;
  }

  &__intent {
    padding: 0 4px;
    color: var(--gp-primary-dark);
    font-size: 8px;
    background: var(--gp-primary-light);
    border-radius: 3px;
  }
}

.conv-skeleton {
  padding: 4px;

  &__row {
    display: flex;
    gap: 10px;
    padding: 11px 6px;
    border-bottom: 1px solid #f4f8f9;
  }

  span {
    display: block;
    background: linear-gradient(90deg, #f2f5f8 25%, #fafcfc 37%, #f2f5f8 63%);
    background-size: 400% 100%;
    border-radius: 4px;
    animation: gp-shimmer 1.4s ease infinite;
  }

  &__avatar {
    width: 34px;
    height: 34px;
    flex-shrink: 0;
    border-radius: 50% !important;
  }

  &__lines {
    display: flex;
    flex-direction: column;
    gap: 8px;
    flex: 1;

    span:first-child {
      width: 60%;
      height: 9px;
    }

    span:last-child {
      width: 82%;
      height: 8px;
    }
  }
}

.chat-panel {
  display: flex;
  flex-direction: column;
  min-width: 0;
  min-height: 0;
  overflow: hidden;
  background: var(--gp-card);
  border: 1px solid var(--gp-border);
  border-radius: var(--gp-radius-card);
  box-shadow: var(--gp-shadow-card);

  > :deep(.empty-state) {
    flex: 1;
  }
}

.chat-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-shrink: 0;
  height: 58px;
  padding: 0 18px;
  background: #fff;
  border-bottom: 1px solid var(--gp-border);

  &__patient {
    display: flex;
    align-items: center;
    gap: 9px;
    min-width: 0;
  }

  &__avatar {
    flex-shrink: 0;
    color: var(--gp-primary-dark);
    font-size: 11px;
    font-weight: 600;
    background: linear-gradient(135deg, #e6f7f5, #d0efec);
  }

  &__info {
    display: flex;
    flex-direction: column;
    min-width: 0;
    line-height: 1.35;

    b {
      color: var(--gp-text);
      font-size: 12px;
      font-weight: 600;
    }

    span {
      max-width: 340px;
      overflow: hidden;
      color: var(--gp-text-muted);
      font-size: 8.5px;
      text-overflow: ellipsis;
      white-space: nowrap;
    }
  }

  &__meta {
    display: flex;
    align-items: center;
    gap: 10px;
    flex-shrink: 0;
    color: var(--gp-text-muted);
    font-size: 9.5px;
  }
}

.provider-chip {
  padding: 2px 7px;
  color: #1d4ed8;
  font-size: 9px;
  font-weight: 500;
  background: #eff6ff;
  border-radius: 4px;
}

.chat-body {
  flex: 1;
  min-height: 0;
  padding: 18px 22px;
  overflow-y: auto;
  background:
    radial-gradient(rgba(18, 181, 165, 0.055) 1px, transparent 1px),
    linear-gradient(180deg, #fbfdfd 0%, #f8fbfc 100%);
  background-size:
    18px 18px,
    auto;
}

.message-list {
  display: flex;
  flex-direction: column;
  gap: 18px;
  width: 100%;
  max-width: 920px;
  margin: 0 auto;
}

.message {
  display: flex;
  align-items: flex-start;
  gap: 9px;
  animation: gp-fade-up 0.3s var(--gp-ease) both;

  &.is-user {
    flex-direction: row-reverse;
  }

  &__avatar {
    display: grid;
    width: 30px;
    height: 30px;
    flex-shrink: 0;
    font-size: 10px;
    font-weight: 600;
    border-radius: 9px;
    place-items: center;

    &.is-ai {
      color: #fff;
      background: linear-gradient(145deg, #23c7b5, #0e9487);
      box-shadow: 0 3px 10px rgba(18, 181, 165, 0.22);
    }

    &.is-user {
      color: var(--gp-text-secondary);
      background: #e9eef3;
    }
  }

  &__body {
    display: flex;
    flex-direction: column;
    align-items: flex-start;
    min-width: 0;
    max-width: 78%;
  }

  &.is-user &__body {
    align-items: flex-end;
  }

  &__bubble {
    padding: 9px 13px;
    color: var(--gp-text);
    font-size: 12px;
    line-height: 1.72;
    white-space: pre-wrap;
    word-break: break-word;
    background: #fff;
    border: 1px solid #e9eff3;
    border-radius: 3px 12px 12px 12px;
    box-shadow: 0 2px 8px rgba(16, 40, 60, 0.035);
  }

  &.is-user &__bubble {
    color: #fff;
    background: linear-gradient(135deg, #14c5b3, #0e9487);
    border-color: transparent;
    border-radius: 12px 3px 12px 12px;
    box-shadow: 0 4px 14px rgba(18, 181, 165, 0.2);
  }

  &__tags {
    display: flex;
    align-items: center;
    flex-wrap: wrap;
    gap: 4px;
    margin-top: 5px;
  }

  &__section {
    width: 100%;
    margin-top: 8px;
    padding: 8px 10px;
    background: rgba(255, 255, 255, 0.78);
    border: 1px solid #e8f1ef;
    border-radius: 8px;
  }

  &__section-label {
    display: block;
    margin-bottom: 5px;
    color: var(--gp-text-muted);
    font-size: 9px;
    font-weight: 500;
    letter-spacing: 0.04em;
  }

  &__time {
    margin-top: 5px;
    color: #b2bfcd;
    font-size: 9px;
    font-variant-numeric: tabular-nums;
  }
}

.meta-tag {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  height: 18px;
  padding: 0 6px;
  color: var(--gp-text-muted);
  font-size: 9px;
  background: #f5f8fa;
  border: 1px solid #edf2f6;
  border-radius: 4px;

  &.is-intent {
    color: var(--gp-primary-dark);
    background: var(--gp-primary-light);
    border-color: #d8efeb;
  }
}

.citation-list,
.tool-list {
  display: flex;
  flex-wrap: wrap;
  gap: 5px;
}

.citation-chip {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  max-width: 100%;
  padding: 3px 7px;
  color: var(--gp-primary-dark);
  font-size: 9.5px;
  background: #f2fbf9;
  border: 1px solid #dcf1ed;
  border-radius: 5px;
  transition: all 0.16s var(--gp-ease);

  &:hover {
    background: #e8f8f5;
    border-color: #c5eae4;
  }

  &__title {
    overflow: hidden;
    max-width: 220px;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  b {
    color: var(--gp-primary);
    font-size: 8.5px;
    font-weight: 700;
    font-variant-numeric: tabular-nums;
  }
}

.tool-chip {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 3px 7px;
  color: #6d28d9;
  font-size: 9.5px;
  background: #f7f4ff;
  border: 1px solid #ece5ff;
  border-radius: 5px;

  small {
    color: #a78bfa;
    font-size: 8px;
    font-variant-numeric: tabular-nums;
  }
}

.chat-foot {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 5px;
  flex-shrink: 0;
  height: 36px;
  color: #b2bfcd;
  font-size: 9px;
  background: #fff;
  border-top: 1px solid var(--gp-border);
}

.msg-skeleton {
  display: flex;
  flex-direction: column;
  gap: 18px;
  max-width: 900px;
  margin: 0 auto;

  &__row {
    display: flex;
    gap: 9px;

    &.is-user {
      flex-direction: row-reverse;
    }
  }

  &__avatar {
    width: 30px;
    height: 30px;
    flex-shrink: 0;
    background: linear-gradient(90deg, #f2f5f8 25%, #fafcfc 37%, #f2f5f8 63%);
    background-size: 400% 100%;
    border-radius: 9px;
    animation: gp-shimmer 1.4s ease infinite;
  }

  &__bubble {
    display: flex;
    flex-direction: column;
    gap: 7px;
    width: 56%;
    padding: 11px 13px;
    background: #fff;
    border: 1px solid #edf2f6;
    border-radius: 10px;

    span {
      display: block;
      height: 9px;
      background: linear-gradient(90deg, #f2f5f8 25%, #fafcfc 37%, #f2f5f8 63%);
      background-size: 400% 100%;
      border-radius: 4px;
      animation: gp-shimmer 1.4s ease infinite;

      &:last-child {
        width: 62%;
      }
    }
  }
}

@media (max-width: 1180px) {
  .ai-summary {
    grid-template-columns: minmax(0, 1fr) minmax(0, 1fr);
  }

  .summary-chart {
    grid-column: 1 / -1;
    border-top: 1px solid var(--gp-border);
    border-left: none;
  }

  .chat-layout {
    grid-template-columns: 280px minmax(0, 1fr);
  }
}

@media (max-width: 900px) {
  .chat-layout {
    grid-template-columns: minmax(0, 1fr);
    height: auto;
  }

  .conversation-panel {
    height: 320px;
  }

  .chat-panel {
    height: 620px;
  }
}

@media (max-width: 680px) {
  .ai-summary {
    grid-template-columns: minmax(0, 1fr);
  }

  .summary-metric--second {
    border-top: 1px solid var(--gp-border);
    border-left: none;
  }

  .message__body {
    max-width: 88%;
  }

  .chat-head__meta {
    display: none;
  }

  .chat-body {
    padding: 14px;
  }
}
</style>

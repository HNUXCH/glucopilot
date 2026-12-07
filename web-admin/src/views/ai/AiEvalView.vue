<template>
  <div class="gp-view eval-view">
    <PageHeader
      eyebrow="RAG Evaluation"
      title="AI 评测"
      description="知识库检索验证与 RAG 质量评测，持续追踪 AI 回答可信度"
    >
      <el-button :loading="runsLoading" @click="loadRuns">
        <el-icon v-if="!runsLoading"><Refresh /></el-icon>
        刷新记录
      </el-button>
      <el-button type="primary" :loading="evalRunning" @click="runEvaluation">
        <el-icon v-if="!evalRunning"><VideoPlay /></el-icon>
        运行评测
      </el-button>
    </PageHeader>

    <div class="eval-top">
      <section class="doc-card">
        <header class="panel-head">
          <div>
            <h3>知识库文档</h3>
            <p>共 {{ docs.length }} 篇文档，{{ docChunkTotal }} 个分片</p>
          </div>
          <span class="panel-head__badge">{{ formatNumber(docChunkTotal) }} chunks</span>
        </header>

        <div class="doc-search">
          <el-input v-model="docKeyword" placeholder="搜索文档标题 / 分类" clearable>
            <template #prefix>
              <el-icon><Search /></el-icon>
            </template>
          </el-input>
        </div>

        <div class="doc-list">
          <div v-if="docsLoading" class="doc-skeleton">
            <div v-for="index in 5" :key="index" class="doc-skeleton__row">
              <span class="doc-skeleton__icon" />
              <div class="doc-skeleton__lines">
                <span />
                <span />
              </div>
            </div>
          </div>

          <EmptyState
            v-else-if="docsFailed"
            compact
            tone="error"
            title="知识库加载失败"
            description="请确认 AI 服务与知识库接口已启动"
          >
            <el-button size="small" @click="loadDocs">重新加载</el-button>
          </EmptyState>

          <EmptyState
            v-else-if="filteredDocs.length === 0"
            compact
            title="暂无知识库文档"
            description="上传诊疗指南与科普资料后将在此展示"
          />

          <template v-else>
            <article v-for="doc in filteredDocs" :key="doc.docId" class="doc-item">
              <span class="doc-item__icon">
                <el-icon :size="16"><Document /></el-icon>
              </span>
              <div class="doc-item__main">
                <b>{{ doc.title }}</b>
                <div class="doc-item__meta">
                  <span class="doc-item__category">{{ doc.category || '未分类' }}</span>
                  <span class="gp-mono">{{ doc.docId }}</span>
                  <span>{{ doc.chunks ?? 0 }} 个分片</span>
                </div>
              </div>
            </article>
          </template>
        </div>
      </section>

      <div class="eval-right">
        <section class="search-card">
          <header class="panel-head">
            <div>
              <h3>检索测试</h3>
              <p>输入患者问题，验证知识库召回片段与相关度</p>
            </div>
            <span class="panel-head__badge">Top {{ topK }}</span>
          </header>

          <div class="search-row">
            <el-input
              v-model="query"
              placeholder="例如：低血糖怎么办？"
              clearable
              @keyup.enter="runSearch"
            >
              <template #prefix>
                <el-icon><Search /></el-icon>
              </template>
            </el-input>
            <el-select v-model="topK" class="topk-select">
              <el-option v-for="k in topKOptions" :key="k" :label="`Top ${k}`" :value="k" />
            </el-select>
            <el-button type="primary" :loading="searching" @click="runSearch">检索</el-button>
          </div>

          <div class="search-results">
            <div v-if="searching" class="hit-skeleton">
              <div v-for="index in 3" :key="index" class="hit-skeleton__row">
                <span />
                <span />
              </div>
            </div>

            <EmptyState
              v-else-if="searchError"
              compact
              tone="error"
              title="检索失败"
              description="知识库检索接口暂不可用，请稍后重试"
            >
              <el-button size="small" @click="runSearch">重新检索</el-button>
            </EmptyState>

            <EmptyState
              v-else-if="!hasSearched"
              compact
              title="输入问题，验证召回效果"
              description="检索结果会展示命中片段与相关度分数"
            />

            <EmptyState
              v-else-if="searchHits.length === 0"
              compact
              title="未命中相关片段"
              description="尝试换用更具体的医学问题，或补充知识库文档"
            />

            <template v-else>
              <div class="search-results__head">
                命中 {{ searchHits.length }} 条片段
                <span>按相关度降序</span>
              </div>
              <article v-for="hit in searchHits" :key="`${hit.docId}-${hit.title}`" class="hit">
                <div class="hit__top">
                  <b>{{ hit.title }}</b>
                  <span class="hit__score" :class="scoreClass(hit.score)">
                    {{ formatPercent(hit.score, 0) }}
                  </span>
                </div>
                <div class="hit__meta">
                  <span class="gp-mono">{{ hit.docId }}</span>
                  <span>相关度</span>
                </div>
                <p class="hit__snippet">{{ hit.snippet }}</p>
                <div class="hit__bar">
                  <span
                    :style="{
                      width: `${Math.min(100, Math.max(0, hit.score * 100))}%`,
                      background: scoreColor(hit.score),
                    }"
                  />
                </div>
              </article>
            </template>
          </div>
        </section>

        <section class="metrics-card">
          <header class="panel-head">
            <div>
              <h3>评测指标</h3>
              <p v-if="lastRun">
                Run #{{ lastRunId }} · {{ lastRun.total }} 条用例 · 通过 {{ lastRun.passed }} 条
              </p>
              <p v-else>运行评测后展示 RAG 质量指标</p>
            </div>
            <span v-if="lastRun" class="run-badge">最近一次</span>
          </header>

          <div v-if="evalRunning" class="metric-skeleton">
            <div v-for="index in 4" :key="index" class="metric-skeleton__tile">
              <span />
              <span />
            </div>
          </div>

          <div v-else-if="lastRun" class="metric-grid">
            <div class="eval-metric is-primary">
              <div class="eval-metric__top">
                <span>Recall@K</span>
                <b>{{ formatPercent(lastRun.recallAtK) }}</b>
              </div>
              <div class="eval-metric__bar">
                <span :style="{ width: percentWidth(lastRun.recallAtK) }" />
              </div>
              <small>Top-K 召回率 · MRR {{ formatPercent(lastRun.mrr) }}</small>
            </div>
            <div class="eval-metric is-info">
              <div class="eval-metric__top">
                <span>Faithfulness</span>
                <b>{{ formatPercent(lastRun.faithfulness) }}</b>
              </div>
              <div class="eval-metric__bar">
                <span :style="{ width: percentWidth(lastRun.faithfulness) }" />
              </div>
              <small>回答忠实度</small>
            </div>
            <div class="eval-metric is-violet">
              <div class="eval-metric__top">
                <span>拒答准确率</span>
                <b>{{ formatPercent(lastRun.refusalAcc) }}</b>
              </div>
              <div class="eval-metric__bar">
                <span :style="{ width: percentWidth(lastRun.refusalAcc) }" />
              </div>
              <small>超范围问题拒答</small>
            </div>
            <div class="eval-metric is-success">
              <div class="eval-metric__top">
                <span>通过率</span>
                <b>{{ formatPercent(passRate) }}</b>
              </div>
              <div class="eval-metric__bar">
                <span :style="{ width: percentWidth(passRate) }" />
              </div>
              <small>{{ lastRun.passed }} / {{ lastRun.total }} 通过</small>
            </div>
          </div>

          <EmptyState
            v-else
            compact
            title="尚未运行评测"
            description="点击右上角「运行评测」，对当前知识库执行回归测试"
          >
            <el-button size="small" type="primary" :loading="evalRunning" @click="runEvaluation">
              运行评测
            </el-button>
          </EmptyState>
        </section>
      </div>
    </div>

    <DataTableWrapper
      :loading="runsLoading"
      :empty="!runsLoading && runs.length === 0"
      :total="runTotal"
      :page="runPage"
      :size="runSize"
      :empty-title="runsFailed ? '评测历史加载失败' : '暂无评测记录'"
      :empty-description="
        runsFailed ? '请确认评测接口已启用' : '运行一次评测后，历史记录会保留在这里'
      "
      :empty-tone="runsFailed ? 'error' : 'default'"
      @page-change="handleRunPageChange"
      @size-change="handleRunSizeChange"
    >
      <template #toolbar>
        <div class="history-toolbar">
          <div class="history-toolbar__title">
            <h3>评测历史</h3>
            <span>点击任意记录可回看对应指标</span>
          </div>
          <span class="history-toolbar__count">共 <b>{{ formatNumber(runTotal) }}</b> 次</span>
        </div>
      </template>

      <template #empty-action>
        <el-button v-if="runsFailed" size="small" @click="loadRuns">重新加载</el-button>
        <el-button v-else size="small" type="primary" @click="runEvaluation">运行评测</el-button>
      </template>

      <el-table
        :data="runs"
        :row-key="runRowKey"
        size="large"
        :row-class-name="runRowClass"
        @row-click="selectRun"
      >
        <el-table-column label="Run" width="94">
          <template #default="{ row }">
            <span class="gp-mono run-id">#{{ (row as EvalRunRecord).runId ?? (row as EvalRunRecord).id }}</span>
          </template>
        </el-table-column>

        <el-table-column label="运行时间" width="164">
          <template #default="{ row }">
            <span class="time-text">
              {{ formatDateTime((row as EvalRunRecord).createdAt ?? (row as EvalRunRecord).finishedAt) }}
            </span>
          </template>
        </el-table-column>

        <el-table-column label="用例数" width="90" align="right">
          <template #default="{ row }">
            <span class="num-text">{{ formatNumber((row as EvalRunRecord).total) }}</span>
          </template>
        </el-table-column>

        <el-table-column label="通过" width="88" align="right">
          <template #default="{ row }">
            <span class="num-text is-success">{{ formatNumber((row as EvalRunRecord).passed) }}</span>
          </template>
        </el-table-column>

        <el-table-column label="通过率" width="112" align="center">
          <template #default="{ row }">
            <span
              class="pass-pill"
              :class="passTone((row as EvalRunRecord).passed, (row as EvalRunRecord).total)"
            >
              {{ formatPercent((row as EvalRunRecord).total ? (row as EvalRunRecord).passed / (row as EvalRunRecord).total : 0, 0) }}
            </span>
          </template>
        </el-table-column>

        <el-table-column label="Recall@K" width="112" align="right">
          <template #default="{ row }">
            <span class="num-text">{{ formatPercent((row as EvalRunRecord).recallAtK) }}</span>
          </template>
        </el-table-column>

        <el-table-column label="Faithfulness" width="122" align="right">
          <template #default="{ row }">
            <span class="num-text">{{ formatPercent((row as EvalRunRecord).faithfulness) }}</span>
          </template>
        </el-table-column>

        <el-table-column label="拒答准确率" width="118" align="right">
          <template #default="{ row }">
            <span class="num-text">{{ formatPercent((row as EvalRunRecord).refusalAcc) }}</span>
          </template>
        </el-table-column>

        <el-table-column label="耗时" width="92" align="right">
          <template #default="{ row }">
            <span class="muted-text">{{ formatDuration((row as EvalRunRecord).durationMs) }}</span>
          </template>
        </el-table-column>
      </el-table>
    </DataTableWrapper>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  Document,
  Refresh,
  Search,
  VideoPlay,
} from '@element-plus/icons-vue'
import PageHeader from '@/components/PageHeader.vue'
import DataTableWrapper from '@/components/DataTableWrapper.vue'
import EmptyState from '@/components/EmptyState.vue'
import {
  fetchEvalRuns,
  fetchKbDocs,
  runAiEvaluation,
  searchKnowledgeBase,
} from '@/api/ai'
import type {
  EvalRunRecord,
  KbDoc,
  KbSearchHit,
} from '@/types/ai'
import type { ListOrPage } from '@/types/common'
import {
  formatDateTime,
  formatDuration,
  formatNumber,
  formatPercent,
} from '@/utils/format'

const docs = ref<KbDoc[]>([])
const docsLoading = ref(false)
const docsFailed = ref(false)
const docKeyword = ref('')

const topK = ref(5)
const topKOptions = [3, 5, 8, 10]
const query = ref('')
const searching = ref(false)
const searchHits = ref<KbSearchHit[]>([])
const searchError = ref(false)
const hasSearched = ref(false)

const evalRunning = ref(false)
const lastRun = ref<EvalRunRecord | null>(null)

const runs = ref<EvalRunRecord[]>([])
const runsLoading = ref(false)
const runsFailed = ref(false)
const runPage = ref(1)
const runSize = ref(10)
const runTotal = ref(0)

function toList<T>(value: ListOrPage<T>): T[] {
  return Array.isArray(value) ? value : value.records ?? []
}

const filteredDocs = computed(() => {
  const keyword = docKeyword.value.trim().toLowerCase()
  if (!keyword) return docs.value
  return docs.value.filter((doc) =>
    `${doc.title} ${doc.category ?? ''} ${doc.docId}`.toLowerCase().includes(keyword),
  )
})

const docChunkTotal = computed(() =>
  docs.value.reduce((sum, doc) => sum + (doc.chunks ?? 0), 0),
)

const lastRunId = computed(() => lastRun.value?.runId ?? lastRun.value?.id ?? '—')

const passRate = computed(() => {
  if (!lastRun.value || !lastRun.value.total) return 0
  return lastRun.value.passed / lastRun.value.total
})

async function loadDocs(): Promise<void> {
  docsLoading.value = true
  docsFailed.value = false
  try {
    docs.value = (await fetchKbDocs()) ?? []
  } catch {
    docs.value = []
    docsFailed.value = true
  } finally {
    docsLoading.value = false
  }
}

async function loadRuns(): Promise<void> {
  runsLoading.value = true
  runsFailed.value = false
  try {
    const result = await fetchEvalRuns({ page: runPage.value, size: runSize.value })
    const list = toList(result)
    runs.value = list
    runTotal.value = Array.isArray(result) ? list.length : result.total ?? list.length
    if (!lastRun.value && list.length > 0) {
      lastRun.value = list[0]
    }
  } catch {
    runs.value = []
    runTotal.value = 0
    runsFailed.value = true
  } finally {
    runsLoading.value = false
  }
}

function handleRunPageChange(nextPage: number): void {
  runPage.value = nextPage
  void loadRuns()
}

function handleRunSizeChange(nextSize: number): void {
  runSize.value = nextSize
  runPage.value = 1
  void loadRuns()
}

function selectRun(run: EvalRunRecord): void {
  lastRun.value = run
}

async function runSearch(): Promise<void> {
  const text = query.value.trim()
  if (!text) {
    ElMessage.warning('请输入需要检索的问题')
    return
  }
  if (searching.value) return

  searching.value = true
  searchError.value = false
  hasSearched.value = true

  try {
    const result = await searchKnowledgeBase({ query: text, topK: topK.value })
    searchHits.value = [...(result ?? [])].sort((a, b) => b.score - a.score)
  } catch {
    searchHits.value = []
    searchError.value = true
  } finally {
    searching.value = false
  }
}

async function runEvaluation(): Promise<void> {
  if (evalRunning.value) return
  try {
    await ElMessageBox.confirm(
      '评测将调用模型对评测集执行完整回归，可能耗时 1 - 2 分钟。确认开始吗？',
      '运行 AI 评测',
      {
        confirmButtonText: '开始评测',
        cancelButtonText: '取消',
        type: 'info',
      },
    )
  } catch {
    return
  }

  evalRunning.value = true
  try {
    const result = await runAiEvaluation()
    lastRun.value = result
    ElMessage.success(`评测完成：${result.passed}/${result.total} 条用例通过`)
    runPage.value = 1
    await loadRuns()
  } catch {
    // 全局错误提示
  } finally {
    evalRunning.value = false
  }
}

function percentWidth(value: number): string {
  return `${Math.min(100, Math.max(0, (Number.isFinite(value) ? value : 0) * 100))}%`
}

function scoreColor(score: number): string {
  if (score >= 0.85) return '#12B5A5'
  if (score >= 0.7) return '#F59E0B'
  return '#EF4444'
}

function scoreClass(score: number): string {
  if (score >= 0.85) return 'is-high'
  if (score >= 0.7) return 'is-mid'
  return 'is-low'
}

function passTone(passed: number, total: number): string {
  const rate = total ? passed / total : 0
  if (rate >= 0.9) return 'is-high'
  if (rate >= 0.75) return 'is-mid'
  return 'is-low'
}

function runRowKey(row: EvalRunRecord): string {
  return String(row.runId ?? row.id ?? '')
}

function runRowClass({ row }: { row: EvalRunRecord }): string {
  const id = row.runId ?? row.id
  if (id != null && String(id) === String(lastRun.value?.runId ?? lastRun.value?.id)) {
    return 'is-current-run'
  }
  return ''
}

onMounted(() => {
  void Promise.all([loadDocs(), loadRuns()])
})
</script>

<style scoped lang="scss">
.eval-top {
  display: grid;
  grid-template-columns: 336px minmax(0, 1fr);
  gap: 16px;
  align-items: stretch;
}

.doc-card,
.search-card,
.metrics-card {
  display: flex;
  flex-direction: column;
  min-width: 0;
  background: var(--gp-card);
  border: 1px solid var(--gp-border);
  border-radius: var(--gp-radius-card);
  box-shadow: var(--gp-shadow-card);
}

.doc-card {
  min-height: 480px;
}

.panel-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px;
  flex-shrink: 0;
  padding: 17px 18px 10px;

  h3 {
    color: var(--gp-text);
    font-size: 14px;
    font-weight: 600;
    line-height: 1.4;
  }

  p {
    margin-top: 2px;
    color: var(--gp-text-muted);
    font-size: 10.5px;
  }

  &__badge {
    flex-shrink: 0;
    padding: 2px 7px;
    color: var(--gp-primary-dark);
    font-size: 9px;
    font-weight: 500;
    background: var(--gp-primary-light);
    border-radius: 4px;
    font-variant-numeric: tabular-nums;
  }
}

.doc-search {
  flex-shrink: 0;
  padding: 0 14px 10px;

  :deep(.el-input__wrapper) {
    background: #f8fafb;
  }

  :deep(.el-input__inner) {
    height: 32px;
    font-size: 12px;
  }
}

.doc-list {
  flex: 1;
  min-height: 0;
  padding: 0 10px 12px;
  overflow-y: auto;
}

.doc-item {
  display: flex;
  align-items: flex-start;
  gap: 9px;
  padding: 9px;
  border-radius: 8px;
  transition: background-color 0.18s var(--gp-ease);

  &:hover {
    background: #f7fbfa;
  }

  &__icon {
    display: grid;
    width: 30px;
    height: 30px;
    flex-shrink: 0;
    color: var(--gp-primary-dark);
    background: var(--gp-primary-light);
    border-radius: 7px;
    place-items: center;
  }

  &__main {
    min-width: 0;
    flex: 1;
  }

  &__main b {
    display: -webkit-box;
    overflow: hidden;
    color: var(--gp-text);
    font-size: 11.5px;
    font-weight: 500;
    line-height: 1.45;
    -webkit-box-orient: vertical;
    -webkit-line-clamp: 2;
  }

  &__meta {
    display: flex;
    align-items: center;
    flex-wrap: wrap;
    gap: 5px;
    margin-top: 4px;
    color: var(--gp-text-muted);
    font-size: 8.5px;
  }

  &__category {
    padding: 0 4px;
    color: var(--gp-primary-dark);
    font-size: 8px;
    background: var(--gp-primary-light);
    border-radius: 3px;
  }
}

.doc-skeleton {
  padding: 4px;

  &__row {
    display: flex;
    gap: 9px;
    padding: 10px 6px;
  }

  span {
    display: block;
    background: linear-gradient(90deg, #f2f5f8 25%, #fafcfc 37%, #f2f5f8 63%);
    background-size: 400% 100%;
    border-radius: 4px;
    animation: gp-shimmer 1.4s ease infinite;
  }

  &__icon {
    width: 30px;
    height: 30px;
    flex-shrink: 0;
    border-radius: 7px !important;
  }

  &__lines {
    display: flex;
    flex-direction: column;
    gap: 7px;
    flex: 1;

    span:first-child {
      width: 86%;
      height: 9px;
    }

    span:last-child {
      width: 48%;
      height: 8px;
    }
  }
}

.eval-right {
  display: flex;
  flex-direction: column;
  gap: 16px;
  min-width: 0;
}

.search-card {
  flex: 1;
  min-height: 270px;
}

.search-row {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 0 18px 12px;

  :deep(.el-input__wrapper) {
    background: #f8fafb;
  }

  :deep(.el-input__inner) {
    height: 34px;
    font-size: 12px;
  }
}

.topk-select {
  width: 92px;
  flex-shrink: 0;
}

.search-results {
  flex: 1;
  min-height: 120px;
  max-height: 250px;
  padding: 0 18px 16px;
  overflow-y: auto;

  &__head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    margin-bottom: 7px;
    padding-top: 9px;
    color: var(--gp-text-secondary);
    font-size: 10px;
    border-top: 1px dashed var(--gp-border);

    span {
      color: var(--gp-text-muted);
      font-size: 9px;
    }
  }
}

.hit {
  padding: 9px 10px;
  margin-bottom: 6px;
  background: #fbfdfd;
  border: 1px solid #edf3f2;
  border-radius: 8px;

  &__top {
    display: flex;
    align-items: baseline;
    gap: 8px;

    b {
      flex: 1;
      overflow: hidden;
      color: var(--gp-text);
      font-size: 11px;
      font-weight: 600;
      text-overflow: ellipsis;
      white-space: nowrap;
    }
  }

  &__score {
    flex-shrink: 0;
    font-size: 10.5px;
    font-weight: 700;
    font-variant-numeric: tabular-nums;

    &.is-high {
      color: var(--gp-primary-dark);
    }

    &.is-mid {
      color: #b45309;
    }

    &.is-low {
      color: var(--gp-danger);
    }
  }

  &__meta {
    display: flex;
    align-items: center;
    gap: 6px;
    margin-top: 1px;
    color: var(--gp-text-muted);
    font-size: 8px;
  }

  &__snippet {
    display: -webkit-box;
    margin-top: 4px;
    overflow: hidden;
    color: var(--gp-text-secondary);
    font-size: 10px;
    line-height: 1.55;
    -webkit-box-orient: vertical;
    -webkit-line-clamp: 2;
  }

  &__bar {
    height: 3px;
    margin-top: 6px;
    overflow: hidden;
    background: #eef3f2;
    border-radius: 999px;

    span {
      display: block;
      height: 100%;
      border-radius: 999px;
    }
  }
}

.hit-skeleton {
  padding-top: 12px;

  &__row {
    display: flex;
    flex-direction: column;
    gap: 6px;
    padding: 10px;
    margin-bottom: 6px;
    border: 1px solid #f1f5f4;
    border-radius: 8px;

    span {
      display: block;
      height: 9px;
      background: linear-gradient(90deg, #f2f5f8 25%, #fafcfc 37%, #f2f5f8 63%);
      background-size: 400% 100%;
      border-radius: 4px;
      animation: gp-shimmer 1.4s ease infinite;

      &:first-child {
        width: 58%;
      }

      &:last-child {
        width: 82%;
      }
    }
  }
}

.metrics-card {
  flex-shrink: 0;
}

.run-badge {
  padding: 2px 6px;
  color: #15803d;
  font-size: 8.5px;
  background: #f0fdf4;
  border-radius: 4px;
}

.metric-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 9px;
  padding: 0 18px 18px;
}

.eval-metric {
  --metric-color: var(--gp-primary);

  padding: 10px;
  background: #fafcfd;
  border: 1px solid #eef3f6;
  border-radius: 9px;

  &.is-primary {
    --metric-color: #12b5a5;
  }

  &.is-info {
    --metric-color: #3b82f6;
  }

  &.is-violet {
    --metric-color: #8b5cf6;
  }

  &.is-success {
    --metric-color: #22c55e;
  }

  &__top {
    display: flex;
    align-items: baseline;
    justify-content: space-between;
    gap: 6px;

    span {
      color: var(--gp-text-muted);
      font-size: 8.5px;
    }

    b {
      color: var(--gp-text);
      font-size: 15px;
      font-weight: 700;
      letter-spacing: -0.02em;
      font-variant-numeric: tabular-nums;
    }
  }

  &__bar {
    height: 4px;
    margin: 7px 0 5px;
    overflow: hidden;
    background: #eef2f6;
    border-radius: 999px;

    span {
      display: block;
      height: 100%;
      background: var(--metric-color);
      border-radius: 999px;
      transition: width 0.5s var(--gp-ease);
    }
  }

  small {
    color: #b2bfcd;
    font-size: 8px;
  }
}

.metric-skeleton {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 9px;
  padding: 0 18px 18px;

  &__tile {
    display: flex;
    flex-direction: column;
    gap: 7px;
    padding: 10px;
    background: #fafcfd;
    border: 1px solid #eef3f6;
    border-radius: 9px;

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

.history-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  width: 100%;

  &__title {
    display: flex;
    align-items: baseline;
    gap: 9px;

    h3 {
      color: var(--gp-text);
      font-size: 14px;
      font-weight: 600;
    }

    span {
      color: var(--gp-text-muted);
      font-size: 10px;
    }
  }

  &__count {
    color: var(--gp-text-muted);
    font-size: 11px;

    b {
      color: var(--gp-text);
      font-weight: 600;
      font-variant-numeric: tabular-nums;
    }
  }
}

.run-id {
  color: var(--gp-primary-dark);
  font-size: 11px;
  font-weight: 600;
}

.time-text {
  color: var(--gp-text-muted);
  font-size: 10.5px;
  font-variant-numeric: tabular-nums;
}

.num-text {
  color: var(--gp-text);
  font-size: 11.5px;
  font-weight: 500;
  font-variant-numeric: tabular-nums;

  &.is-success {
    color: #15803d;
  }
}

.muted-text {
  color: var(--gp-text-muted);
  font-size: 10.5px;
  font-variant-numeric: tabular-nums;
}

.pass-pill {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 42px;
  height: 20px;
  padding: 0 6px;
  font-size: 9.5px;
  font-weight: 600;
  border-radius: 999px;
  font-variant-numeric: tabular-nums;

  &.is-high {
    color: #15803d;
    background: #f0fdf4;
  }

  &.is-mid {
    color: #b45309;
    background: #fffbeb;
  }

  &.is-low {
    color: #b91c1c;
    background: #fef2f2;
  }
}

:deep(.el-table__row) {
  cursor: pointer;
}

:deep(.el-table__row.is-current-run) {
  background: #f3fbf9;

  td.el-table__cell {
    background: #f3fbf9;
  }
}

@media (max-width: 1180px) {
  .eval-top {
    grid-template-columns: minmax(0, 1fr);
  }

  .doc-card {
    min-height: 360px;
  }

  .doc-list {
    max-height: 300px;
  }

  .metric-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 680px) {
  .search-row {
    flex-wrap: wrap;
  }

  .topk-select {
    width: 100%;
  }

  .metric-grid,
  .metric-skeleton {
    grid-template-columns: minmax(0, 1fr);
  }

  .search-results {
    max-height: none;
  }
}
</style>

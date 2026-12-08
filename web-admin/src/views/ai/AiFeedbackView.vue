<template>
  <div class="gp-view feedback-view">
    <PageHeader
      eyebrow="Answer Feedback"
      title="AI 反馈"
      description="用户对回答的点赞与点踩：点踩样本就是 badcase 池，可导出为评测用例草稿"
    >
      <el-button :loading="loading" @click="refresh">
        <el-icon v-if="!loading"><Refresh /></el-icon>
        刷新
      </el-button>
      <el-button type="primary" :disabled="!badList.length" @click="exportDrafts">
        导出评测草稿
      </el-button>
    </PageHeader>

    <section class="stat-row">
      <div class="stat-card">
        <span class="stat-card__label">近 {{ stats?.days ?? 7 }} 天反馈</span>
        <b>{{ stats?.total ?? 0 }}</b>
      </div>
      <div class="stat-card is-good">
        <span class="stat-card__label">好评率</span>
        <b>{{ ((stats?.goodRate ?? 0) * 100).toFixed(1) }}%</b>
      </div>
      <div class="stat-card is-bad">
        <span class="stat-card__label">点踩</span>
        <b>{{ stats?.bad ?? 0 }}</b>
      </div>
      <div class="stat-card">
        <span class="stat-card__label">待优化样本</span>
        <b>{{ badList.length }}</b>
      </div>
    </section>

    <section v-if="stats?.badReasons?.length" class="reason-row">
      <span class="reason-row__label">点踩原因</span>
      <el-tag v-for="item in stats.badReasons" :key="item.reason" type="warning" effect="plain">
        {{ reasonLabel(item.reason) }} · {{ item.count }}
      </el-tag>
    </section>

    <el-table :data="badList" v-loading="loading" stripe class="feedback-table">
      <el-table-column label="问题" min-width="220">
        <template #default="{ row }">
          <div class="cell-question">{{ row.question || '—' }}</div>
          <div class="cell-answer">{{ row.answer || '' }}</div>
        </template>
      </el-table-column>
      <el-table-column label="原因" width="120">
        <template #default="{ row }">
          <el-tag size="small" type="danger" effect="plain">{{ reasonLabel(row.reason) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="意图" width="140" prop="intent" />
      <el-table-column label="引用" width="160">
        <template #default="{ row }">
          <span class="cell-docs">{{ (row.retrievedDocs || []).join(' / ') || '—' }}</span>
        </template>
      </el-table-column>
      <el-table-column label="时间" width="170" prop="updatedAt" />
    </el-table>

    <el-empty v-if="!loading && !badList.length" description="还没有点踩样本" />

    <el-dialog v-model="dialogVisible" title="评测用例草稿（需人工补 must_include）" width="720px">
      <pre class="draft-json">{{ draftJson }}</pre>
      <template #footer>
        <el-button @click="dialogVisible = false">关闭</el-button>
        <el-button type="primary" @click="copyDrafts">复制</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import PageHeader from '@/components/PageHeader.vue'
import { fetchFeedback, fetchFeedbackStats, fetchGoldenDrafts } from '@/api/ai'
import type { FeedbackItem, FeedbackStats, GoldenDraft } from '@/api/ai'

const REASON_LABELS: Record<string, string> = {
  NOT_RELEVANT: '答非所问',
  WRONG_FACT: '事实错误',
  TOO_LONG: '太啰嗦',
  UNSAFE: '建议有风险',
  OTHER: '其他'
}

const loading = ref(false)
const stats = ref<FeedbackStats | null>(null)
const badList = ref<FeedbackItem[]>([])
const draftJson = ref('')
const dialogVisible = ref(false)

function reasonLabel(reason: string | null): string {
  return reason ? (REASON_LABELS[reason] ?? reason) : '未标注'
}

async function refresh(): Promise<void> {
  loading.value = true
  try {
    const [statsData, page] = await Promise.all([
      fetchFeedbackStats(7),
      fetchFeedback({ page: 1, size: 20, rating: -1 })
    ])
    stats.value = statsData
    badList.value = Array.isArray(page) ? page : (page.records ?? [])
  } catch {
    ElMessage.error('加载反馈失败')
  } finally {
    loading.value = false
  }
}

async function exportDrafts(): Promise<void> {
  try {
    const drafts: GoldenDraft[] = await fetchGoldenDrafts(20)
    draftJson.value = drafts.map((item) => JSON.stringify(item)).join('\n')
    dialogVisible.value = true
  } catch {
    ElMessage.error('导出失败')
  }
}

async function copyDrafts(): Promise<void> {
  try {
    await navigator.clipboard.writeText(draftJson.value)
    ElMessage.success('已复制')
  } catch {
    ElMessage.warning('浏览器不允许访问剪贴板，请手动复制')
  }
}

onMounted(refresh)
</script>

<style scoped>
.stat-row {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
  margin-bottom: 14px;
}

.stat-card {
  padding: 14px 16px;
  border: 1px solid #e6eef0;
  border-radius: 12px;
  background: #fff;
}

.stat-card__label {
  display: block;
  color: #7b9199;
  font-size: 12px;
}

.stat-card b {
  font-size: 22px;
  color: #12333b;
}

.stat-card.is-good b {
  color: #12b5a5;
}

.stat-card.is-bad b {
  color: #e0654b;
}

.reason-row {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 14px;
  flex-wrap: wrap;
}

.reason-row__label {
  color: #7b9199;
  font-size: 12px;
}

.cell-question {
  font-weight: 600;
  color: #12333b;
}

.cell-answer {
  margin-top: 4px;
  color: #7b9199;
  font-size: 12px;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.cell-docs {
  color: #7b9199;
  font-size: 12px;
}

.draft-json {
  max-height: 380px;
  overflow: auto;
  padding: 12px;
  border-radius: 8px;
  background: #0f2b33;
  color: #c8e6e2;
  font-size: 12px;
  line-height: 1.7;
}
</style>

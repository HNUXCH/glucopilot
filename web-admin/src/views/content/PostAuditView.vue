<template>
  <div class="gp-view audit-view">
    <PageHeader
      eyebrow="Content Moderation"
      title="内容审核"
      description="社区内容合规审核与 AI 初审结果复核"
    >
      <el-button :loading="loading" @click="refreshAll">
        <el-icon v-if="!loading"><Refresh /></el-icon>
        刷新
      </el-button>
    </PageHeader>

    <div class="audit-tabs">
      <button
        v-for="tab in tabs"
        :key="tab.value"
        type="button"
        class="audit-tab"
        :class="{ 'is-active': activeTab === tab.value }"
        @click="selectTab(tab.value)"
      >
        {{ tab.label }}
        <span class="audit-tab__count" :class="{ 'is-warn': tab.value === 'PENDING' && counts[tab.value] > 0 }">
          {{ counts[tab.value] }}
        </span>
      </button>
    </div>

    <DataTableWrapper
      :loading="loading && activeTab !== 'PENDING'"
      :empty="!loading && rows.length === 0"
      :total="total"
      :page="page"
      :size="size"
      :empty-title="emptyTitle"
      :empty-description="emptyDescription"
      :empty-tone="failed ? 'error' : 'default'"
      @page-change="handlePageChange"
      @size-change="handleSizeChange"
    >
      <template #toolbar>
        <div class="table-toolbar">
          <div class="table-toolbar__left">
            <el-input
              v-model="keyword"
              class="search-input"
              placeholder="搜索帖子标题 / 内容"
              clearable
            >
              <template #prefix>
                <el-icon><Search /></el-icon>
              </template>
            </el-input>
            <span v-if="activeTab === 'PENDING'" class="ai-hint">
              <el-icon :size="12"><MagicStick /></el-icon>
              AI 初审已完成，等待人工复核
            </span>
          </div>
          <div class="table-toolbar__right">
            <span class="result-count">共 <b>{{ formatNumber(total) }}</b> 篇</span>
          </div>
        </div>
      </template>

      <template #empty-action>
        <el-button v-if="failed" size="small" @click="refreshAll">重新加载</el-button>
        <el-button v-else size="small" plain @click="refreshAll">刷新列表</el-button>
      </template>

      <template v-if="activeTab === 'PENDING'">
        <div v-if="loading" class="pending-grid">
          <div v-for="index in 4" :key="index" class="audit-skeleton">
            <div class="audit-skeleton__head">
              <span class="audit-skeleton__avatar" />
              <span class="audit-skeleton__name" />
              <span class="audit-skeleton__ring" />
            </div>
            <span class="audit-skeleton__title" />
            <span class="audit-skeleton__line" />
            <span class="audit-skeleton__line audit-skeleton__line--short" />
            <div class="audit-skeleton__footer">
              <span />
              <span />
            </div>
          </div>
        </div>

        <div v-else class="pending-grid">
          <article v-for="post in rows" :key="post.id" class="audit-card">
            <header class="audit-card__head">
              <div class="author">
                <el-avatar :size="32" :src="post.author?.avatar || undefined" class="author__avatar">
                  {{ initialOf(post.author?.nickname) }}
                </el-avatar>
                <div class="author__meta">
                  <b>{{ post.author?.nickname || '匿名患者' }}</b>
                  <span>
                    <span class="topic-chip">{{ post.topic || '综合' }}</span>
                    {{ formatRelativeTime(post.createdAt) }}
                  </span>
                </div>
              </div>
              <div class="score">
                <div class="score-ring" :style="ringStyle(post.auditScore)">
                  <div class="score-ring__inner">
                    <b>{{ displayScore(post.auditScore) ?? '—' }}</b>
                    <small>AI 分</small>
                  </div>
                </div>
              </div>
            </header>

            <h3 class="audit-card__title">{{ post.title }}</h3>
            <p class="audit-card__content">{{ post.content }}</p>

            <div v-if="post.images && post.images.length > 0" class="audit-card__images">
              <el-image
                v-for="(image, index) in post.images.slice(0, 3)"
                :key="`${post.id}-${index}`"
                :src="image"
                :preview-src-list="post.images"
                fit="cover"
                class="audit-card__image"
                preview-teleported
              />
            </div>

            <div class="ai-note" :class="{ 'is-empty': !post.auditReason }">
              <span class="ai-note__icon">
                <el-icon :size="14"><MagicStick /></el-icon>
              </span>
              <div class="ai-note__text">
                <b>AI 审核意见</b>
                <p>{{ post.auditReason || '暂无审核理由，建议人工重点复核' }}</p>
              </div>
            </div>

            <footer class="audit-card__footer">
              <div class="engagement">
                <span><el-icon :size="12"><Star /></el-icon>{{ formatNumber(post.likeCount ?? 0) }}</span>
                <span><el-icon :size="12"><ChatDotSquare /></el-icon>{{ formatNumber(post.commentCount ?? 0) }}</span>
              </div>
              <div class="audit-card__actions">
                <el-button size="small" @click="openReject(post)">
                  <el-icon><Close /></el-icon>
                  拒绝
                </el-button>
                <el-button type="primary" size="small" @click="approve(post)">
                  <el-icon><Check /></el-icon>
                  通过
                </el-button>
              </div>
            </footer>
          </article>
        </div>
      </template>

      <el-table v-else :data="rows" row-key="id" size="large">
        <el-table-column label="内容" min-width="320">
          <template #default="{ row }">
            <div class="content-cell">
              <div class="content-cell__title">{{ (row as AdminPost).title }}</div>
              <div class="content-cell__meta">
                <span class="topic-chip">{{ (row as AdminPost).topic || '综合' }}</span>
                <span class="content-cell__preview">{{ (row as AdminPost).content }}</span>
              </div>
            </div>
          </template>
        </el-table-column>

        <el-table-column label="作者" width="150">
          <template #default="{ row }">
            <div class="mini-author">
              <el-avatar
                :size="24"
                :src="(row as AdminPost).author?.avatar || undefined"
                class="mini-author__avatar"
              >
                {{ initialOf((row as AdminPost).author?.nickname) }}
              </el-avatar>
              <span>{{ (row as AdminPost).author?.nickname || '匿名患者' }}</span>
            </div>
          </template>
        </el-table-column>

        <el-table-column label="互动" width="104" align="center">
          <template #default="{ row }">
            <span class="engagement-text">
              {{ formatNumber((row as AdminPost).likeCount ?? 0) }} 赞 ·
              {{ formatNumber((row as AdminPost).commentCount ?? 0) }} 评
            </span>
          </template>
        </el-table-column>

        <el-table-column label="审核信息" min-width="220">
          <template #default="{ row }">
            <div v-if="(row as AdminPost).status === 'REJECTED'" class="audit-info">
              <span class="audit-info__badge is-rejected">已拒绝</span>
              <el-tooltip
                :content="(row as AdminPost).auditReason || '未填写拒绝理由'"
                placement="top"
              >
                <span class="audit-info__reason">
                  {{ (row as AdminPost).auditReason || '未填写拒绝理由' }}
                </span>
              </el-tooltip>
            </div>
            <div v-else class="audit-info">
              <span class="audit-info__badge is-passed">已通过</span>
              <span class="audit-info__time">
                {{ formatDateTime((row as AdminPost).auditedAt) }}
              </span>
            </div>
          </template>
        </el-table-column>

        <el-table-column label="发布时间" width="150">
          <template #default="{ row }">
            <span class="time-text">{{ formatDateTime((row as AdminPost).createdAt) }}</span>
          </template>
        </el-table-column>

        <el-table-column label="操作" width="88" fixed="right">
          <template #default="{ row }">
            <button
              type="button"
              class="gp-link gp-link--danger"
              @click="removePost(row as AdminPost)"
            >
              删除
            </button>
          </template>
        </el-table-column>
      </el-table>
    </DataTableWrapper>

    <el-dialog
      v-model="rejectVisible"
      title="拒绝发布"
      width="520px"
      :close-on-click-modal="false"
      @closed="handleRejectClosed"
    >
      <div v-if="rejectTarget" class="reject-target">
        <span class="reject-target__label">待审核内容</span>
        <p>{{ rejectTarget.title }}</p>
        <span class="reject-target__author">
          {{ rejectTarget.author?.nickname || '匿名患者' }} ·
          {{ rejectTarget.topic || '综合' }}
        </span>
      </div>

      <p class="reject-hint">拒绝理由将同步给患者，请使用清晰、可理解的表述。</p>

      <el-input
        v-model="rejectReason"
        type="textarea"
        :rows="4"
        maxlength="200"
        show-word-limit
        placeholder="例如：内容涉及未经证实的医疗建议，建议咨询专业医生后重新发布"
      />

      <div class="quick-reasons">
        <button
          v-for="reason in quickReasons"
          :key="reason"
          type="button"
          class="quick-reason"
          @click="rejectReason = reason"
        >
          {{ reason }}
        </button>
      </div>

      <template #footer>
        <el-button @click="rejectVisible = false">取消</el-button>
        <el-button type="danger" :loading="rejecting" @click="submitReject">
          确认拒绝
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  ChatDotSquare,
  Check,
  Close,
  MagicStick,
  Refresh,
  Search,
  Star,
} from '@element-plus/icons-vue'
import PageHeader from '@/components/PageHeader.vue'
import DataTableWrapper from '@/components/DataTableWrapper.vue'
import { auditPost, deletePost, fetchPosts } from '@/api/content'
import { useAppStore } from '@/stores/app'
import type { AdminPost, PostStatus } from '@/types/content'
import type { PageResult } from '@/types/common'
import {
  formatDateTime,
  formatNumber,
  formatRelativeTime,
  initialOf,
} from '@/utils/format'

const appStore = useAppStore()

const tabs: Array<{ label: string; value: PostStatus }> = [
  { label: '待审核', value: 'PENDING' },
  { label: '已发布', value: 'PUBLISHED' },
  { label: '已拒绝', value: 'REJECTED' },
]

const activeTab = ref<PostStatus>('PENDING')
const keyword = ref('')
const page = ref(1)
const size = ref(10)
const total = ref(0)
const rows = ref<AdminPost[]>([])
const loading = ref(false)
const failed = ref(false)

const counts = reactive<Record<PostStatus, number>>({
  PENDING: 0,
  PUBLISHED: 0,
  REJECTED: 0,
})

let searchTimer: number | undefined

async function load(): Promise<void> {
  loading.value = true
  failed.value = false
  try {
    const result = await fetchPosts({
      status: activeTab.value,
      keyword: keyword.value.trim() || undefined,
      page: page.value,
      size: size.value,
    })
    rows.value = result.records ?? []
    total.value = result.total ?? 0
  } catch {
    rows.value = []
    total.value = 0
    failed.value = true
  } finally {
    loading.value = false
  }
}

async function loadCounts(): Promise<void> {
  const requests: Array<[PostStatus, Promise<PageResult<AdminPost>>]> = [
    ['PENDING', fetchPosts({ status: 'PENDING', page: 1, size: 1 }, { silent: true })],
    ['PUBLISHED', fetchPosts({ status: 'PUBLISHED', page: 1, size: 1 }, { silent: true })],
    ['REJECTED', fetchPosts({ status: 'REJECTED', page: 1, size: 1 }, { silent: true })],
  ]
  const results = await Promise.allSettled(requests.map(([, request]) => request))
  results.forEach((result, index) => {
    const status = requests[index][0]
    if (result.status === 'fulfilled') {
      counts[status] = result.value.total ?? 0
    }
  })
  appStore.setPendingPosts(counts.PENDING)
}

async function refreshAll(): Promise<void> {
  await Promise.all([load(), loadCounts()])
}

function selectTab(tab: PostStatus): void {
  if (activeTab.value === tab) return
  activeTab.value = tab
  page.value = 1
  void load()
}

watch(keyword, () => {
  const value = keyword.value
  if (searchTimer) window.clearTimeout(searchTimer)
  searchTimer = window.setTimeout(() => {
    if (value === keyword.value) {
      page.value = 1
      void load()
    }
  }, 350)
})

function handlePageChange(nextPage: number): void {
  page.value = nextPage
  void load()
}

function handleSizeChange(nextSize: number): void {
  size.value = nextSize
  page.value = 1
  void load()
}

const tabEmptyMap: Record<PostStatus, { title: string; description: string }> = {
  PENDING: {
    title: '暂无待审核内容',
    description: '所有社区帖子均已完成人工复核',
  },
  PUBLISHED: {
    title: '暂无已发布内容',
    description: '通过审核的帖子会展示在这里',
  },
  REJECTED: {
    title: '暂无已拒绝内容',
    description: '被拒绝的帖子会保留在这里以便追溯',
  },
}

const emptyTitle = computed(() =>
  failed.value ? '内容数据加载失败' : tabEmptyMap[activeTab.value].title,
)
const emptyDescription = computed(() =>
  failed.value ? '请确认后端服务已启动，或稍后重试' : tabEmptyMap[activeTab.value].description,
)

// ---------------- AI 审核分 ----------------
function normalizeScore(score?: number | null): number | null {
  if (score == null || !Number.isFinite(score)) return null
  return score <= 1 ? Math.round(score * 100) : Math.round(score)
}

function displayScore(score?: number | null): number | null {
  return normalizeScore(score)
}

function scoreColor(score?: number | null): string {
  const value = normalizeScore(score)
  if (value == null) return '#CBD5E1'
  if (value >= 85) return '#12B5A5'
  if (value >= 70) return '#F59E0B'
  return '#EF4444'
}

function ringStyle(score?: number | null): Record<string, string> {
  const value = normalizeScore(score)
  const color = scoreColor(score)
  if (value == null) {
    return { background: 'conic-gradient(#E8EDF2 0deg 360deg)' }
  }
  return {
    background: `conic-gradient(${color} ${value * 3.6}deg, #EEF2F6 0deg)`,
  }
}

// ---------------- 审核操作 ----------------
async function approve(post: AdminPost): Promise<void> {
  try {
    await ElMessageBox.confirm(
      `确认通过「${post.title}」并发布到社区吗？通过后患者可见。`,
      '通过审核',
      {
        confirmButtonText: '通过并发布',
        cancelButtonText: '取消',
        type: 'success',
      },
    )
  } catch {
    return
  }

  try {
    await auditPost(post.id, { action: 'APPROVE' })
    ElMessage.success('内容已通过审核并发布')
    await refreshAll()
  } catch {
    // 全局错误提示
  }
}

const rejectVisible = ref(false)
const rejecting = ref(false)
const rejectReason = ref('')
const rejectTarget = ref<AdminPost | null>(null)

const quickReasons = [
  '内容涉及未经证实的医疗建议',
  '包含广告或导流信息',
  '信息不实，存在误导风险',
  '格式不规范，缺少必要信息',
]

function openReject(post: AdminPost): void {
  rejectTarget.value = post
  rejectReason.value = ''
  rejectVisible.value = true
}

function handleRejectClosed(): void {
  rejectTarget.value = null
  rejectReason.value = ''
}

async function submitReject(): Promise<void> {
  const target = rejectTarget.value
  if (!target || rejecting.value) return
  const reason = rejectReason.value.trim()
  if (!reason) {
    ElMessage.warning('请填写拒绝理由')
    return
  }

  rejecting.value = true
  try {
    await auditPost(target.id, { action: 'REJECT', reason })
    ElMessage.success('已拒绝该内容并通知患者')
    rejectVisible.value = false
    await refreshAll()
  } catch {
    // 全局错误提示
  } finally {
    rejecting.value = false
  }
}

async function removePost(post: AdminPost): Promise<void> {
  try {
    await ElMessageBox.confirm(
      `删除后「${post.title}」将从社区与后台移除，且不可恢复。确认删除吗？`,
      '删除帖子',
      {
        confirmButtonText: '删除',
        cancelButtonText: '取消',
        type: 'warning',
      },
    )
  } catch {
    return
  }

  try {
    await deletePost(post.id)
    ElMessage.success('帖子已删除')
    await refreshAll()
  } catch {
    // 全局错误提示
  }
}

onMounted(() => {
  void refreshAll()
})
</script>

<style scoped lang="scss">
.audit-tabs {
  display: inline-flex;
  align-self: flex-start;
  gap: 4px;
  padding: 4px;
  background: #fff;
  border: 1px solid var(--gp-border);
  border-radius: 11px;
  box-shadow: var(--gp-shadow-card);
}

.audit-tab {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 32px;
  padding: 0 12px;
  color: var(--gp-text-secondary);
  font-size: 12.5px;
  font-weight: 500;
  background: transparent;
  border: none;
  border-radius: 7px;
  transition: all 0.2s var(--gp-ease);

  &:hover {
    color: var(--gp-text);
    background: #f6f9fa;
  }

  &.is-active {
    color: var(--gp-primary-dark);
    background: var(--gp-primary-light);
  }

  &__count {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    min-width: 18px;
    height: 17px;
    padding: 0 5px;
    color: var(--gp-text-muted);
    font-size: 9.5px;
    font-weight: 600;
    background: #f1f5f9;
    border-radius: 999px;
    font-variant-numeric: tabular-nums;

    &.is-warn {
      color: #b45309;
      background: #fef3c7;
    }
  }
}

.table-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  width: 100%;
  flex-wrap: wrap;

  &__left,
  &__right {
    display: flex;
    align-items: center;
    gap: 12px;
  }
}

.search-input {
  width: 270px;
}

.ai-hint {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  color: var(--gp-text-muted);
  font-size: 10.5px;
}

.result-count {
  color: var(--gp-text-muted);
  font-size: 12px;

  b {
    color: var(--gp-text);
    font-weight: 600;
    font-variant-numeric: tabular-nums;
  }
}

.pending-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px;
  padding: 16px;
  background: #fafcfd;
}

.audit-card {
  display: flex;
  flex-direction: column;
  padding: 16px;
  background: #fff;
  border: 1px solid var(--gp-border);
  border-radius: 12px;
  transition:
    border-color 0.2s var(--gp-ease),
    box-shadow 0.2s var(--gp-ease),
    transform 0.2s var(--gp-ease);

  &:hover {
    border-color: #d3ebe7;
    box-shadow: 0 8px 24px rgba(16, 40, 60, 0.07);
    transform: translateY(-1px);
  }

  &__head {
    display: flex;
    align-items: flex-start;
    justify-content: space-between;
    gap: 12px;
  }

  &__title {
    margin-top: 12px;
    color: var(--gp-text);
    font-size: 14px;
    font-weight: 600;
    line-height: 1.5;
  }

  &__content {
    display: -webkit-box;
    margin-top: 5px;
    overflow: hidden;
    color: var(--gp-text-secondary);
    font-size: 11.5px;
    line-height: 1.75;
    -webkit-box-orient: vertical;
    -webkit-line-clamp: 3;
  }

  &__images {
    display: flex;
    gap: 6px;
    margin-top: 10px;
  }

  &__image {
    width: 62px;
    height: 62px;
    overflow: hidden;
    border: 1px solid var(--gp-border);
    border-radius: 8px;
  }

  &__footer {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 10px;
    margin-top: auto;
    padding-top: 13px;
  }

  &__actions {
    display: flex;
    align-items: center;
    gap: 6px;

    :deep(.el-button + .el-button) {
      margin-left: 0;
    }
  }
}

.author {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;

  &__avatar {
    flex-shrink: 0;
    color: var(--gp-primary-dark);
    font-size: 11px;
    font-weight: 600;
    background: linear-gradient(135deg, #e6f7f5, #d0efec);
  }

  &__meta {
    display: flex;
    flex-direction: column;
    min-width: 0;
    line-height: 1.35;

    b {
      color: var(--gp-text);
      font-size: 11.5px;
      font-weight: 600;
    }

    span {
      display: flex;
      align-items: center;
      gap: 5px;
      color: var(--gp-text-muted);
      font-size: 9.5px;
    }
  }
}

.topic-chip {
  display: inline-flex;
  align-items: center;
  height: 17px;
  padding: 0 5px;
  color: var(--gp-primary-dark);
  font-size: 9px;
  font-weight: 500;
  background: var(--gp-primary-light);
  border-radius: 4px;
}

.score-ring {
  display: grid;
  width: 48px;
  height: 48px;
  flex-shrink: 0;
  border-radius: 50%;
  place-items: center;

  &__inner {
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    width: 38px;
    height: 38px;
    background: #fff;
    border-radius: 50%;
    line-height: 1;

    b {
      color: var(--gp-text);
      font-size: 14px;
      font-weight: 700;
      font-variant-numeric: tabular-nums;
    }

    small {
      margin-top: 2px;
      color: var(--gp-text-muted);
      font-size: 7.5px;
      letter-spacing: 0.02em;
    }
  }
}

.ai-note {
  display: flex;
  gap: 7px;
  margin-top: 11px;
  padding: 8px 10px;
  background: #f6fbfa;
  border: 1px solid #e3f2ef;
  border-radius: 8px;

  &.is-empty {
    background: #fafbfc;
    border-color: #eef2f6;
  }

  &__icon {
    flex-shrink: 0;
    margin-top: 1px;
    color: var(--gp-primary);
  }

  &__text {
    min-width: 0;

    b {
      display: block;
      color: var(--gp-primary-dark);
      font-size: 9.5px;
      font-weight: 600;
      letter-spacing: 0.02em;
    }

    p {
      margin-top: 1px;
      color: var(--gp-text-secondary);
      font-size: 10.5px;
      line-height: 1.55;
    }
  }

  &.is-empty &__text b {
    color: var(--gp-text-muted);
  }
}

.engagement {
  display: flex;
  align-items: center;
  gap: 12px;
  color: var(--gp-text-muted);
  font-size: 10px;

  span {
    display: inline-flex;
    align-items: center;
    gap: 3px;
    font-variant-numeric: tabular-nums;
  }
}

.engagement-text {
  color: var(--gp-text-muted);
  font-size: 10px;
  font-variant-numeric: tabular-nums;
}

.content-cell {
  min-width: 0;

  &__title {
    overflow: hidden;
    color: var(--gp-text);
    font-size: 12.5px;
    font-weight: 600;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  &__meta {
    display: flex;
    align-items: center;
    gap: 6px;
    margin-top: 3px;
    min-width: 0;
  }

  &__preview {
    overflow: hidden;
    color: var(--gp-text-muted);
    font-size: 10.5px;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
}

.mini-author {
  display: flex;
  align-items: center;
  gap: 6px;
  color: var(--gp-text-secondary);
  font-size: 11px;

  &__avatar {
    flex-shrink: 0;
    color: var(--gp-primary-dark);
    font-size: 9px;
    font-weight: 600;
    background: linear-gradient(135deg, #e6f7f5, #d0efec);
  }
}

.audit-info {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;

  &__badge {
    flex-shrink: 0;
    padding: 1px 5px;
    font-size: 9px;
    border-radius: 4px;

    &.is-rejected {
      color: #b91c1c;
      background: #fef2f2;
    }

    &.is-passed {
      color: #15803d;
      background: #f0fdf4;
    }
  }

  &__reason {
    overflow: hidden;
    color: var(--gp-text-muted);
    font-size: 10.5px;
    text-overflow: ellipsis;
    white-space: nowrap;
    cursor: help;
  }

  &__time {
    color: var(--gp-text-muted);
    font-size: 10px;
    font-variant-numeric: tabular-nums;
  }
}

.time-text {
  color: var(--gp-text-muted);
  font-size: 11px;
  font-variant-numeric: tabular-nums;
}

.reject-target {
  padding: 11px 13px;
  background: #f8fafc;
  border: 1px solid var(--gp-border);
  border-radius: 9px;

  &__label {
    color: var(--gp-text-muted);
    font-size: 9.5px;
    letter-spacing: 0.04em;
  }

  p {
    margin-top: 2px;
    color: var(--gp-text);
    font-size: 12.5px;
    font-weight: 500;
  }

  &__author {
    display: block;
    margin-top: 2px;
    color: var(--gp-text-muted);
    font-size: 9.5px;
  }
}

.reject-hint {
  margin: 14px 0 8px;
  color: var(--gp-text-secondary);
  font-size: 11.5px;
}

.quick-reasons {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 10px;
}

.quick-reason {
  padding: 4px 8px;
  color: var(--gp-text-secondary);
  font-size: 10.5px;
  background: #f8fafc;
  border: 1px solid var(--gp-border);
  border-radius: 5px;
  transition: all 0.16s var(--gp-ease);

  &:hover {
    color: var(--gp-primary-dark);
    background: var(--gp-primary-light);
    border-color: #cdece7;
  }
}

.audit-skeleton {
  padding: 16px;
  background: #fff;
  border: 1px solid var(--gp-border);
  border-radius: 12px;

  &__head {
    display: flex;
    align-items: center;
    gap: 8px;
  }

  span {
    display: block;
    background: linear-gradient(90deg, #f2f5f8 25%, #fafcfc 37%, #f2f5f8 63%);
    background-size: 400% 100%;
    border-radius: 5px;
    animation: gp-shimmer 1.4s ease infinite;
  }

  &__avatar {
    width: 32px;
    height: 32px;
    border-radius: 50% !important;
  }

  &__name {
    width: 80px;
    height: 9px;
  }

  &__ring {
    width: 48px;
    height: 48px;
    margin-left: auto;
    border-radius: 50% !important;
  }

  &__title {
    width: 62%;
    height: 13px;
    margin-top: 14px;
  }

  &__line {
    width: 100%;
    height: 9px;
    margin-top: 9px;

    &--short {
      width: 74%;
    }
  }

  &__footer {
    display: flex;
    justify-content: space-between;
    margin-top: 20px;

    span {
      width: 70px;
      height: 24px;
      border-radius: 6px;
    }
  }
}

@media (max-width: 1100px) {
  .pending-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}

@media (max-width: 680px) {
  .search-input {
    width: 100%;
  }

  .table-toolbar__left {
    flex-wrap: wrap;
  }

  .ai-hint {
    display: none;
  }

  .pending-grid {
    padding: 12px;
  }
}
</style>

<template>
  <div class="gp-view audit-log-view">
    <PageHeader
      eyebrow="Operation Audit"
      title="操作日志"
      description="运营后台关键操作留痕，支持安全审计与问题追溯"
    >
      <el-button :loading="loading" @click="load">
        <el-icon v-if="!loading"><Refresh /></el-icon>
        刷新
      </el-button>
    </PageHeader>

    <DataTableWrapper
      :loading="loading"
      :empty="rows.length === 0"
      :total="total"
      :page="page"
      :size="size"
      :page-sizes="[10, 20, 50]"
      :empty-title="failed ? '操作日志加载失败' : '暂无操作日志'"
      :empty-description="
        failed ? '请确认后端服务已启动，或稍后重试' : '运营人员的后台操作会自动记录在这里'
      "
      :empty-tone="failed ? 'error' : 'default'"
      @page-change="handlePageChange"
      @size-change="handleSizeChange"
    >
      <template #toolbar>
        <div class="table-toolbar">
          <div class="table-toolbar__left">
            <span class="table-toolbar__icon">
              <el-icon :size="15"><Document /></el-icon>
            </span>
            <div class="table-toolbar__text">
              <b>审计流水</b>
              <span>记录操作人、动作、资源与来源 IP，日志只读不可修改</span>
            </div>
          </div>
          <div class="table-toolbar__right">
            <span class="result-count">共 <b>{{ formatNumber(total) }}</b> 条</span>
          </div>
        </div>
      </template>

      <template #empty-action>
        <el-button v-if="failed" size="small" @click="load">重新加载</el-button>
        <el-button v-else size="small" plain @click="load">刷新列表</el-button>
      </template>

      <el-table :data="rows" row-key="id" size="large">
        <el-table-column label="操作人" min-width="180">
          <template #default="{ row }">
            <div class="operator-cell">
              <span class="operator-cell__avatar">{{ initialOf(operatorName(row as AuditLog)) }}</span>
              <div class="operator-cell__meta">
                <b>{{ operatorName(row as AuditLog) }}</b>
                <small>{{ (row as AuditLog).username || '后台账号' }}</small>
              </div>
            </div>
          </template>
        </el-table-column>

        <el-table-column label="动作" width="154">
          <template #default="{ row }">
            <div class="action-cell">
              <span
                class="action-tag"
                :class="`action-tag--${actionMeta((row as AuditLog).action).tone}`"
              >
                <i />
                {{ actionMeta((row as AuditLog).action).label }}
              </span>
              <span v-if="actionMeta((row as AuditLog).action).label !== (row as AuditLog).action" class="action-raw">
                {{ (row as AuditLog).action }}
              </span>
            </div>
          </template>
        </el-table-column>

        <el-table-column label="资源" min-width="240">
          <template #default="{ row }">
            <div class="resource-cell">
              <span class="resource-cell__name gp-mono">{{ (row as AuditLog).resource || '—' }}</span>
              <span v-if="(row as AuditLog).resourceType" class="resource-cell__type">
                {{ (row as AuditLog).resourceType }}
              </span>
            </div>
          </template>
        </el-table-column>

        <el-table-column label="来源 IP" width="140">
          <template #default="{ row }">
            <span class="gp-mono ip-text">{{ ipOf(row as AuditLog) }}</span>
          </template>
        </el-table-column>

        <el-table-column label="操作时间" width="182">
          <template #default="{ row }">
            <div class="time-cell">
              <b>{{ formatDateTime((row as AuditLog).createdAt) }}</b>
              <span>{{ formatRelativeTime((row as AuditLog).createdAt) }}</span>
            </div>
          </template>
        </el-table-column>
      </el-table>
    </DataTableWrapper>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { Document, Refresh } from '@element-plus/icons-vue'
import PageHeader from '@/components/PageHeader.vue'
import DataTableWrapper from '@/components/DataTableWrapper.vue'
import { fetchAuditLogs } from '@/api/system'
import type { AuditLog } from '@/types/system'
import {
  formatDateTime,
  formatNumber,
  formatRelativeTime,
  initialOf,
} from '@/utils/format'

const page = ref(1)
const size = ref(20)
const total = ref(0)
const rows = ref<AuditLog[]>([])
const loading = ref(false)
const failed = ref(false)

async function load(): Promise<void> {
  loading.value = true
  failed.value = false
  try {
    const result = await fetchAuditLogs({ page: page.value, size: size.value })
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

function handlePageChange(nextPage: number): void {
  page.value = nextPage
  void load()
}

function handleSizeChange(nextSize: number): void {
  size.value = nextSize
  page.value = 1
  void load()
}

function operatorName(log: AuditLog): string {
  return log.operatorName || log.operator || log.username || '系统'
}

function ipOf(log: AuditLog): string {
  return log.ip || log.ipAddress || '—'
}

interface ActionMeta {
  label: string
  tone: 'success' | 'primary' | 'danger' | 'warning' | 'info' | 'neutral' | 'violet'
}

function actionMeta(action?: string): ActionMeta {
  const raw = (action ?? '').trim()
  const value = raw.toUpperCase()

  if (!raw) return { label: '—', tone: 'neutral' }
  if (value.includes('DELETE') || value.includes('REMOVE') || raw.includes('删除')) {
    return { label: '删除', tone: 'danger' }
  }
  if (value.includes('CREATE') || value.includes('ADD') || raw.includes('新增')) {
    return { label: '创建', tone: 'success' }
  }
  if (value.includes('CONFIG') || raw.includes('配置')) {
    return { label: '配置修改', tone: 'primary' }
  }
  if (value.includes('UPDATE') || value.includes('EDIT') || value.includes('MODIFY') || raw.includes('修改')) {
    return { label: '更新', tone: 'primary' }
  }
  if (value.includes('AUDIT') || value.includes('APPROVE') || value.includes('REJECT') || raw.includes('审核')) {
    return { label: '审核', tone: 'warning' }
  }
  if (value.includes('UNBIND') || raw.includes('解绑')) {
    return { label: '解绑', tone: 'violet' }
  }
  if (value.includes('BIND') || raw.includes('绑定')) {
    return { label: '绑定', tone: 'info' }
  }
  if (value.includes('DISABLE') || raw.includes('禁用')) {
    return { label: '禁用', tone: 'danger' }
  }
  if (value.includes('ENABLE') || raw.includes('启用')) {
    return { label: '启用', tone: 'success' }
  }
  if (value.includes('SHIP') || raw.includes('发货')) {
    return { label: '发货', tone: 'info' }
  }
  if (value.includes('COMPLETE') || raw.includes('完成')) {
    return { label: '完成', tone: 'success' }
  }
  if (value.includes('CANCEL') || raw.includes('取消')) {
    return { label: '取消', tone: 'neutral' }
  }
  if (value.includes('LOGIN') || raw.includes('登录')) {
    return { label: '登录', tone: 'info' }
  }
  if (value.includes('LOGOUT') || raw.includes('退出')) {
    return { label: '退出', tone: 'neutral' }
  }
  if (value.includes('EXPORT') || raw.includes('导出')) {
    return { label: '导出', tone: 'info' }
  }
  return { label: raw, tone: 'neutral' }
}

onMounted(() => {
  void load()
})
</script>

<style scoped lang="scss">
.table-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  width: 100%;

  &__left {
    display: flex;
    align-items: center;
    gap: 9px;
    min-width: 0;
  }

  &__icon {
    display: grid;
    width: 30px;
    height: 30px;
    flex-shrink: 0;
    color: var(--gp-primary-dark);
    background: var(--gp-primary-light);
    border-radius: 8px;
    place-items: center;
  }

  &__text {
    display: flex;
    flex-direction: column;
    min-width: 0;
    line-height: 1.4;

    b {
      color: var(--gp-text);
      font-size: 12.5px;
      font-weight: 600;
    }

    span {
      color: var(--gp-text-muted);
      font-size: 10px;
    }
  }

  &__right {
    flex-shrink: 0;
  }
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

.operator-cell {
  display: flex;
  align-items: center;
  gap: 9px;

  &__avatar {
    display: grid;
    width: 30px;
    height: 30px;
    flex-shrink: 0;
    color: var(--gp-primary-dark);
    font-size: 10.5px;
    font-weight: 600;
    background: linear-gradient(135deg, #e6f7f5, #d0efec);
    border-radius: 8px;
    place-items: center;
  }

  &__meta {
    display: flex;
    flex-direction: column;
    min-width: 0;
    line-height: 1.35;

    b {
      color: var(--gp-text);
      font-size: 11.5px;
      font-weight: 500;
    }

    small {
      color: var(--gp-text-muted);
      font-size: 9px;
      font-family: var(--gp-font-mono);
    }
  }
}

.action-cell {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
}

.action-tag {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  flex-shrink: 0;
  height: 21px;
  padding: 0 7px;
  font-size: 10px;
  font-weight: 500;
  border-radius: 5px;

  i {
    width: 4px;
    height: 4px;
    border-radius: 50%;
    background: currentColor;
    opacity: 0.7;
  }

  &--success {
    color: #15803d;
    background: #f0fdf4;
  }

  &--primary {
    color: var(--gp-primary-dark);
    background: var(--gp-primary-light);
  }

  &--danger {
    color: #b91c1c;
    background: #fef2f2;
  }

  &--warning {
    color: #b45309;
    background: #fffbeb;
  }

  &--info {
    color: #1d4ed8;
    background: #eff6ff;
  }

  &--violet {
    color: #6d28d9;
    background: #f5f3ff;
  }

  &--neutral {
    color: #64748b;
    background: #f1f5f9;
  }
}

.action-raw {
  overflow: hidden;
  color: #b2bfcd;
  font-family: var(--gp-font-mono);
  font-size: 8.5px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.resource-cell {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;

  &__name {
    overflow: hidden;
    color: var(--gp-text-secondary);
    font-size: 10.5px;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  &__type {
    flex-shrink: 0;
    padding: 0 4px;
    color: var(--gp-text-muted);
    font-size: 8px;
    background: #f1f5f9;
    border-radius: 3px;
  }
}

.ip-text {
  color: var(--gp-text-muted);
  font-size: 10.5px;
}

.time-cell {
  display: flex;
  flex-direction: column;
  line-height: 1.4;

  b {
    color: var(--gp-text-secondary);
    font-size: 10.5px;
    font-weight: 500;
    font-variant-numeric: tabular-nums;
  }

  span {
    color: #b2bfcd;
    font-size: 9px;
  }
}

@media (max-width: 768px) {
  .table-toolbar__text span {
    display: none;
  }
}
</style>

<template>
  <div class="gp-view order-view">
    <PageHeader
      eyebrow="Exchange Orders"
      title="兑换订单"
      description="积分商城订单履约、发货与状态流转"
    >
      <el-button :loading="loading" @click="refreshAll">
        <el-icon v-if="!loading"><Refresh /></el-icon>
        刷新
      </el-button>
    </PageHeader>

    <div class="order-tabs">
      <button
        v-for="tab in statusTabs"
        :key="tab.value"
        type="button"
        class="order-tab"
        :class="{ 'is-active': statusFilter === tab.value }"
        @click="selectStatus(tab.value)"
      >
        {{ tab.label }}
        <span class="order-tab__count">{{ tabCount(tab.value) }}</span>
      </button>
    </div>

    <DataTableWrapper
      :loading="loading"
      :empty="rows.length === 0"
      :total="total"
      :page="page"
      :size="size"
      :empty-title="failed ? '订单数据加载失败' : '暂无订单'"
      :empty-description="
        failed
          ? '请确认后端服务已启动，或稍后重试'
          : statusFilter === 'ALL'
            ? '患者兑换商品后订单会出现在这里'
            : '当前状态筛选下没有订单'
      "
      :empty-tone="failed ? 'error' : 'default'"
      @page-change="handlePageChange"
      @size-change="handleSizeChange"
    >
      <template #toolbar>
        <div class="table-toolbar">
          <div class="table-toolbar__left">
            <h3 class="table-toolbar__title">
              {{ statusFilter === 'ALL' ? '全部订单' : statusLabel(statusFilter) }}
            </h3>
            <span class="table-toolbar__hint">发货后患者将收到通知，取消订单会退回积分</span>
          </div>
          <div class="table-toolbar__right">
            <span class="result-count">共 <b>{{ formatNumber(total) }}</b> 笔</span>
          </div>
        </div>
      </template>

      <template #empty-action>
        <el-button v-if="failed" size="small" @click="refreshAll">重新加载</el-button>
        <el-button v-else size="small" plain @click="selectStatus('ALL')">查看全部订单</el-button>
      </template>

      <el-table :data="rows" row-key="id" size="large">
        <el-table-column label="订单号" min-width="196">
          <template #default="{ row }">
            <div class="order-no">
              <span class="gp-mono">{{ (row as ExchangeOrder).orderNo }}</span>
              <button
                type="button"
                class="order-no__copy"
                title="复制订单号"
                @click.stop="copyOrderNo((row as ExchangeOrder).orderNo)"
              >
                <el-icon :size="12"><CopyDocument /></el-icon>
              </button>
            </div>
          </template>
        </el-table-column>

        <el-table-column label="兑换商品" min-width="190">
          <template #default="{ row }">
            <div class="product-cell">
              <b>{{ itemName(row as ExchangeOrder) }}</b>
              <span>× {{ (row as ExchangeOrder).quantity }}</span>
            </div>
          </template>
        </el-table-column>

        <el-table-column label="患者" width="140">
          <template #default="{ row }">
            <div class="patient-cell">
              <span class="patient-cell__avatar">{{ initialOf(patientName(row as ExchangeOrder)) }}</span>
              <span class="patient-cell__name">{{ patientName(row as ExchangeOrder) }}</span>
            </div>
          </template>
        </el-table-column>

        <el-table-column label="消耗积分" width="112" align="right">
          <template #default="{ row }">
            <span class="points">
              <el-icon :size="12"><Coin /></el-icon>
              {{ formatNumber((row as ExchangeOrder).pointsCost) }}
            </span>
          </template>
        </el-table-column>

        <el-table-column label="收货信息" min-width="190">
          <template #default="{ row }">
            <el-tooltip placement="top">
              <template #content>
                <div class="delivery-tooltip">
                  <span>收货人：{{ (row as ExchangeOrder).receiver || '未填写' }}</span>
                  <span>联系电话：{{ (row as ExchangeOrder).phone || '未填写' }}</span>
                  <span>收货地址：{{ (row as ExchangeOrder).address || '未填写' }}</span>
                </div>
              </template>
              <div v-if="hasDelivery(row as ExchangeOrder)" class="delivery-cell">
                <b>{{ (row as ExchangeOrder).receiver }}</b>
                <span>{{ (row as ExchangeOrder).address }}</span>
              </div>
              <span v-else class="gp-muted">未填写</span>
            </el-tooltip>
          </template>
        </el-table-column>

        <el-table-column label="下单时间" width="152">
          <template #default="{ row }">
            <span class="time-text">{{ formatDateTime((row as ExchangeOrder).createdAt) }}</span>
          </template>
        </el-table-column>

        <el-table-column label="状态" width="104">
          <template #default="{ row }">
            <span
              class="order-status"
              :class="`order-status--${String((row as ExchangeOrder).status).toLowerCase()}`"
            >
              <i />
              {{ statusLabel((row as ExchangeOrder).status) }}
            </span>
          </template>
        </el-table-column>

        <el-table-column label="操作" width="148" fixed="right">
          <template #default="{ row }">
            <div class="row-actions">
              <template v-if="(row as ExchangeOrder).status === 'PENDING'">
                <button type="button" class="gp-link" @click="transition(row as ExchangeOrder, 'SHIPPED')">
                  发货
                </button>
                <span class="row-actions__sep" />
                <button
                  type="button"
                  class="gp-link gp-link--danger"
                  @click="transition(row as ExchangeOrder, 'CANCELLED')"
                >
                  取消
                </button>
              </template>
              <template v-else-if="(row as ExchangeOrder).status === 'SHIPPED'">
                <button
                  type="button"
                  class="gp-link"
                  @click="transition(row as ExchangeOrder, 'COMPLETED')"
                >
                  标记完成
                </button>
              </template>
              <span v-else class="gp-muted">—</span>
            </div>
          </template>
        </el-table-column>
      </el-table>
    </DataTableWrapper>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Coin, CopyDocument, Refresh } from '@element-plus/icons-vue'
import PageHeader from '@/components/PageHeader.vue'
import DataTableWrapper from '@/components/DataTableWrapper.vue'
import { fetchMallOrders, updateMallOrderStatus } from '@/api/mall'
import type { ExchangeOrder, ExchangeOrderStatus } from '@/types/mall'
import { formatDateTime, formatNumber, initialOf } from '@/utils/format'

type FilterStatus = 'ALL' | ExchangeOrderStatus
type TransitionTarget = 'SHIPPED' | 'COMPLETED' | 'CANCELLED'

const statusTabs: Array<{ label: string; value: FilterStatus }> = [
  { label: '全部', value: 'ALL' },
  { label: '待发货', value: 'PENDING' },
  { label: '已发货', value: 'SHIPPED' },
  { label: '已完成', value: 'COMPLETED' },
  { label: '已取消', value: 'CANCELLED' },
]

const statusFilter = ref<FilterStatus>('ALL')
const page = ref(1)
const size = ref(10)
const total = ref(0)
const rows = ref<ExchangeOrder[]>([])
const loading = ref(false)
const failed = ref(false)

const counts = reactive<Record<ExchangeOrderStatus, number>>({
  PENDING: 0,
  SHIPPED: 0,
  COMPLETED: 0,
  CANCELLED: 0,
})

const allCount = computed(
  () => counts.PENDING + counts.SHIPPED + counts.COMPLETED + counts.CANCELLED,
)

async function load(): Promise<void> {
  loading.value = true
  failed.value = false
  try {
    const result = await fetchMallOrders({
      status: statusFilter.value === 'ALL' ? undefined : statusFilter.value,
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
  const statuses: ExchangeOrderStatus[] = ['PENDING', 'SHIPPED', 'COMPLETED', 'CANCELLED']
  const results = await Promise.allSettled(
    statuses.map((status) =>
      fetchMallOrders({ status, page: 1, size: 1 }, { silent: true }),
    ),
  )
  results.forEach((result, index) => {
    if (result.status === 'fulfilled') {
      counts[statuses[index]] = result.value.total ?? 0
    }
  })
}

async function refreshAll(): Promise<void> {
  await Promise.all([load(), loadCounts()])
}

function tabCount(value: FilterStatus): number {
  return value === 'ALL' ? allCount.value : counts[value]
}

function selectStatus(value: FilterStatus): void {
  if (statusFilter.value === value) return
  statusFilter.value = value
  page.value = 1
  void load()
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

function statusLabel(status?: string): string {
  if (status === 'PENDING') return '待发货'
  if (status === 'SHIPPED') return '已发货'
  if (status === 'COMPLETED') return '已完成'
  if (status === 'CANCELLED') return '已取消'
  return status || '未知'
}

function itemName(order: ExchangeOrder): string {
  return order.itemName || order.item?.name || order.item?.itemName || '积分商品'
}

function patientName(order: ExchangeOrder): string {
  return order.patientNickname || order.patientName || (order.patientId ? `患者 #${order.patientId}` : '匿名患者')
}

function hasDelivery(order: ExchangeOrder): boolean {
  return Boolean(order.receiver || order.address)
}

async function copyOrderNo(orderNo: string): Promise<void> {
  try {
    await navigator.clipboard.writeText(orderNo)
    ElMessage.success('订单号已复制')
  } catch {
    ElMessage.warning('复制失败，请手动选择订单号')
  }
}

const transitionMeta: Record<
  TransitionTarget,
  { title: string; confirmText: string; content: (order: ExchangeOrder) => string; success: string }
> = {
  SHIPPED: {
    title: '确认发货',
    confirmText: '确认发货',
    content: (order) => `确认订单「${order.orderNo}」已完成打包并发出？发货后患者可见物流状态。`,
    success: '订单已标记为已发货',
  },
  COMPLETED: {
    title: '完成订单',
    confirmText: '标记完成',
    content: (order) => `确认订单「${order.orderNo}」已送达并完成履约？`,
    success: '订单已完成',
  },
  CANCELLED: {
    title: '取消订单',
    confirmText: '取消订单',
    content: (order) => `取消订单「${order.orderNo}」后，消耗的积分将退回患者账户。确认取消吗？`,
    success: '订单已取消，积分将退回患者账户',
  },
}

async function transition(order: ExchangeOrder, target: TransitionTarget): Promise<void> {
  const meta = transitionMeta[target]
  try {
    await ElMessageBox.confirm(meta.content(order), meta.title, {
      confirmButtonText: meta.confirmText,
      cancelButtonText: '返回',
      type: target === 'CANCELLED' ? 'warning' : 'info',
    })
  } catch {
    return
  }

  try {
    await updateMallOrderStatus(order.id, target)
    ElMessage.success(meta.success)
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
.order-tabs {
  display: inline-flex;
  align-self: flex-start;
  gap: 4px;
  padding: 4px;
  background: #fff;
  border: 1px solid var(--gp-border);
  border-radius: 11px;
  box-shadow: var(--gp-shadow-card);
}

.order-tab {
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
  }

  &.is-active &__count {
    color: var(--gp-primary-dark);
    background: rgba(255, 255, 255, 0.7);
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
    gap: 10px;
  }

  &__title {
    color: var(--gp-text);
    font-size: 13px;
    font-weight: 600;
  }

  &__hint {
    color: var(--gp-text-muted);
    font-size: 10px;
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

.order-no {
  display: flex;
  align-items: center;
  gap: 5px;

  span {
    color: var(--gp-text);
    font-size: 11px;
    font-weight: 500;
  }

  &__copy {
    display: grid;
    width: 20px;
    height: 20px;
    padding: 0;
    color: #b2bfcd;
    background: transparent;
    border: none;
    border-radius: 4px;
    opacity: 0;
    transition: all 0.16s var(--gp-ease);
    place-items: center;

    &:hover {
      color: var(--gp-primary-dark);
      background: var(--gp-primary-light);
    }
  }
}

:deep(.el-table__row:hover) .order-no__copy {
  opacity: 1;
}

.product-cell {
  display: flex;
  align-items: baseline;
  gap: 5px;

  b {
    overflow: hidden;
    color: var(--gp-text);
    font-size: 11.5px;
    font-weight: 500;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  span {
    flex-shrink: 0;
    color: var(--gp-text-muted);
    font-size: 10px;
  }
}

.patient-cell {
  display: flex;
  align-items: center;
  gap: 7px;

  &__avatar {
    display: grid;
    width: 24px;
    height: 24px;
    flex-shrink: 0;
    color: var(--gp-primary-dark);
    font-size: 9.5px;
    font-weight: 600;
    background: linear-gradient(135deg, #e6f7f5, #d0efec);
    border-radius: 50%;
    place-items: center;
  }

  &__name {
    overflow: hidden;
    color: var(--gp-text-secondary);
    font-size: 11px;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
}

.points {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  color: #b45309;
  font-size: 11px;
  font-weight: 600;
  font-variant-numeric: tabular-nums;

  .el-icon {
    color: #f59e0b;
  }
}

.delivery-cell {
  display: flex;
  flex-direction: column;
  min-width: 0;
  line-height: 1.4;

  b {
    overflow: hidden;
    color: var(--gp-text-secondary);
    font-size: 11px;
    font-weight: 500;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  span {
    overflow: hidden;
    color: var(--gp-text-muted);
    font-size: 9.5px;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
}

.delivery-tooltip {
  display: flex;
  flex-direction: column;
  gap: 3px;
  max-width: 320px;
  font-size: 11px;
  line-height: 1.6;
}

.time-text {
  color: var(--gp-text-muted);
  font-size: 10.5px;
  font-variant-numeric: tabular-nums;
}

.order-status {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 22px;
  padding: 0 8px;
  font-size: 10px;
  font-weight: 500;
  border-radius: 999px;

  i {
    width: 5px;
    height: 5px;
    border-radius: 50%;
  }

  &--pending {
    color: #b45309;
    background: #fffbeb;

    i {
      background: #f59e0b;
    }
  }

  &--shipped {
    color: #1d4ed8;
    background: #eff6ff;

    i {
      background: #3b82f6;
    }
  }

  &--completed {
    color: #15803d;
    background: #f0fdf4;

    i {
      background: #22c55e;
    }
  }

  &--cancelled {
    color: #64748b;
    background: #f1f5f9;

    i {
      background: #94a3b8;
    }
  }
}

.row-actions {
  display: flex;
  align-items: center;
  gap: 8px;

  &__sep {
    width: 1px;
    height: 10px;
    background: var(--gp-border);
  }
}

@media (max-width: 900px) {
  .order-tabs {
    max-width: 100%;
    overflow-x: auto;
  }

  .order-tab {
    flex-shrink: 0;
  }

  .table-toolbar__hint {
    display: none;
  }
}
</style>

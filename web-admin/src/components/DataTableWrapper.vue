<template>
  <section class="data-table">
    <div v-if="$slots.toolbar" class="data-table__toolbar">
      <slot name="toolbar" />
    </div>

    <div class="data-table__body">
      <div v-if="loading" class="table-skeleton" aria-hidden="true">
        <div class="table-skeleton__head">
          <span v-for="index in columns" :key="`h-${index}`" :style="columnWidth(index)" />
        </div>
        <div v-for="row in skeletonRows" :key="`r-${row}`" class="table-skeleton__row">
          <span
            v-for="index in columns"
            :key="`c-${row}-${index}`"
            :style="columnWidth(index)"
          />
        </div>
      </div>

      <EmptyState
        v-else-if="empty"
        :title="emptyTitle"
        :description="emptyDescription"
        :tone="emptyTone"
      >
        <slot name="empty-action" />
      </EmptyState>

      <slot v-else />
    </div>

    <footer v-if="showPagination && total > 0" class="data-table__footer">
      <div class="data-table__summary">
        共 <b>{{ formatNumber(total) }}</b> 条记录
        <span v-if="selectedText" class="data-table__selected">{{ selectedText }}</span>
      </div>
      <el-pagination
        background
        :current-page="page"
        :page-size="size"
        :page-sizes="pageSizes"
        :total="total"
        :pager-count="5"
        layout="sizes, prev, pager, next, jumper"
        @current-change="handlePageChange"
        @size-change="handleSizeChange"
      />
    </footer>
  </section>
</template>

<script setup lang="ts">
import EmptyState from './EmptyState.vue'
import { formatNumber } from '@/utils/format'

interface Props {
  loading?: boolean
  empty?: boolean
  total?: number
  page?: number
  size?: number
  pageSizes?: number[]
  emptyTitle?: string
  emptyDescription?: string
  emptyTone?: 'default' | 'error' | 'search'
  showPagination?: boolean
  skeletonRows?: number
  selectedText?: string
}

withDefaults(defineProps<Props>(), {
  loading: false,
  empty: false,
  total: 0,
  page: 1,
  size: 10,
  pageSizes: () => [10, 20, 50],
  emptyTitle: '暂无数据',
  emptyDescription: '调整筛选条件，或稍后再试',
  emptyTone: 'default',
  showPagination: true,
  skeletonRows: 6,
  selectedText: '',
})

const emit = defineEmits<{
  'page-change': [page: number]
  'size-change': [size: number]
}>()

const columns = 6

function columnWidth(index: number): Record<string, string> {
  const widths = ['16%', '12%', '20%', '10%', '18%', '12%']
  return { width: widths[(index - 1) % widths.length] ?? '12%' }
}

function handlePageChange(page: number): void {
  emit('page-change', page)
}

function handleSizeChange(size: number): void {
  emit('size-change', size)
}
</script>

<style scoped lang="scss">
.data-table {
  min-width: 0;
  overflow: hidden;
  background: var(--gp-card);
  border: 1px solid var(--gp-border);
  border-radius: var(--gp-radius-card);
  box-shadow: var(--gp-shadow-card);

  &__toolbar {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 12px;
    flex-wrap: wrap;
    padding: 14px 18px;
    border-bottom: 1px solid var(--gp-border);
    background: linear-gradient(180deg, #fff 0%, #fbfdfd 100%);
  }

  &__body {
    min-width: 0;

    :deep(.el-table) {
      border-radius: 0;
    }
  }

  &__footer {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 16px;
    padding: 14px 18px;
    border-top: 1px solid var(--gp-border);
    flex-wrap: wrap;
  }

  &__summary {
    color: var(--gp-text-muted);
    font-size: 12.5px;

    b {
      color: var(--gp-text);
      font-weight: 600;
      font-variant-numeric: tabular-nums;
    }
  }

  &__selected {
    margin-left: 8px;
    padding-left: 8px;
    border-left: 1px solid var(--gp-border);
    color: var(--gp-primary-dark);
  }
}

.table-skeleton {
  padding: 4px 18px 16px;

  &__head,
  &__row {
    display: flex;
    align-items: center;
    gap: 18px;
    height: 50px;
    border-bottom: 1px solid #f1f5f8;
  }

  &__head {
    height: 44px;
    background: #f8fafc;
    margin: 0 -18px;
    padding: 0 18px;
    border-top: 1px solid #f1f5f8;
  }

  span {
    display: block;
    height: 10px;
    background: linear-gradient(90deg, #f2f5f8 25%, #f8fafc 37%, #f2f5f8 63%);
    background-size: 400% 100%;
    border-radius: 4px;
    animation: gp-shimmer 1.4s ease infinite;
  }

  &__row {
    span:first-child {
      height: 28px;
      border-radius: 8px;
    }
  }
}

@media (max-width: 768px) {
  .data-table {
    &__footer {
      align-items: flex-start;
      flex-direction: column;
    }

    :deep(.el-pagination__sizes),
    :deep(.el-pagination__jump) {
      display: none;
    }
  }
}
</style>

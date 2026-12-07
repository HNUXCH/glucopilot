<template>
  <div class="gp-view mall-view">
    <PageHeader
      eyebrow="Mall Operations"
      title="商品管理"
      description="积分商城商品、库存与上下架状态管理"
    >
      <el-button :loading="loading" @click="load">
        <el-icon v-if="!loading"><Refresh /></el-icon>
        刷新
      </el-button>
    </PageHeader>

    <section class="mall-panel">
      <header class="mall-head">
        <div class="mall-head__title">
          <h3>商品列表</h3>
          <div class="mall-head__chips">
            <span class="stat-chip"><i class="dot is-on" />在售 {{ formatNumber(onSaleCount) }}</span>
            <span class="stat-chip"><i class="dot is-off" />下架 {{ formatNumber(items.length - onSaleCount) }}</span>
            <span class="stat-chip"><i class="dot is-warn" />低库存 {{ formatNumber(lowStockCount) }}</span>
            <span class="stat-chip stat-chip--muted">总库存 {{ formatNumber(totalStock) }}</span>
          </div>
        </div>

        <div class="mall-head__filters">
          <el-input v-model="keyword" class="search-input" placeholder="搜索商品名称 / 描述" clearable>
            <template #prefix>
              <el-icon><Search /></el-icon>
            </template>
          </el-input>
          <el-select v-model="statusFilter" class="status-select">
            <el-option label="全部状态" value="ALL" />
            <el-option label="在售" value="ON_SALE" />
            <el-option label="已下架" value="OFF_SHELF" />
          </el-select>
          <button
            v-if="keyword || statusFilter !== 'ALL'"
            type="button"
            class="text-action"
            @click="resetFilters"
          >
            重置
          </button>
          <el-button type="primary" @click="openCreate">
            <el-icon><Plus /></el-icon>
            新增商品
          </el-button>
        </div>
      </header>

      <div class="mall-body">
        <div v-if="loading" class="mall-grid">
          <div v-for="index in 6" :key="index" class="item-skeleton">
            <span class="item-skeleton__media" />
            <span class="item-skeleton__line item-skeleton__line--title" />
            <span class="item-skeleton__line" />
            <div class="item-skeleton__foot">
              <span />
              <span />
            </div>
          </div>
        </div>

        <EmptyState
          v-else-if="failed"
          tone="error"
          title="商品数据加载失败"
          description="请确认后端服务已启动，或稍后重试"
        >
          <el-button size="small" @click="load">重新加载</el-button>
        </EmptyState>

        <EmptyState
          v-else-if="filteredItems.length === 0"
          :tone="keyword || statusFilter !== 'ALL' ? 'search' : 'default'"
          :title="items.length === 0 ? '暂无商品' : '没有匹配的商品'"
          :description="
            items.length === 0
              ? '新增第一个积分商城商品，开启兑换运营'
              : '尝试调整关键词或状态筛选'
          "
        >
          <el-button v-if="items.length === 0" size="small" type="primary" @click="openCreate">
            新增商品
          </el-button>
          <el-button v-else size="small" plain @click="resetFilters">清除筛选</el-button>
        </EmptyState>

        <div v-else class="mall-grid">
          <article
            v-for="(item, index) in pagedItems"
            :key="item.id"
            class="item-card"
          >
            <div class="item-card__media" :class="`tone-${(index % 4) + 1}`">
              <el-image
                v-if="item.image"
                :src="item.image"
                fit="cover"
                class="item-card__image"
                :alt="item.name"
              >
                <template #error>
                  <div class="item-card__placeholder">
                    <span class="item-card__mark">{{ initialOf(item.name) }}</span>
                    <el-icon :size="18"><Goods /></el-icon>
                  </div>
                </template>
              </el-image>
              <div v-else class="item-card__placeholder">
                <span class="item-card__mark">{{ initialOf(item.name) }}</span>
                <el-icon :size="18"><Goods /></el-icon>
              </div>

              <span class="item-card__status" :class="isOnSale(item) ? 'is-on' : 'is-off'">
                {{ isOnSale(item) ? '在售' : '已下架' }}
              </span>
              <span v-if="item.stock === 0" class="item-card__warning is-out">已售罄</span>
              <span v-else-if="item.stock < LOW_STOCK" class="item-card__warning">低库存</span>
            </div>

            <div class="item-card__body">
              <h3 class="item-card__name" :title="item.name">{{ item.name }}</h3>
              <p class="item-card__desc">{{ item.description || '暂无商品描述' }}</p>

              <div class="item-card__meta">
                <span class="points">
                  <el-icon :size="13"><Coin /></el-icon>
                  {{ formatNumber(item.pointsCost) }} 积分
                </span>
                <span class="stock" :class="{ 'is-low': item.stock < LOW_STOCK }">
                  <el-icon :size="12"><Box /></el-icon>
                  库存 {{ formatNumber(item.stock) }}
                </span>
              </div>
            </div>

            <footer class="item-card__footer">
              <button
                type="button"
                class="shelf-switch"
                :class="{ 'is-on': isOnSale(item), 'is-busy': updatingId === item.id }"
                :disabled="updatingId === item.id"
                @click="toggleShelf(item)"
              >
                <span class="shelf-switch__track"><i /></span>
                <span>{{ isOnSale(item) ? '在售中' : '已下架' }}</span>
              </button>

              <div class="item-card__actions">
                <button type="button" class="card-action" @click="openEdit(item)">
                  <el-icon :size="12"><Edit /></el-icon>
                  编辑
                </button>
                <button
                  type="button"
                  class="card-action is-danger"
                  title="删除商品"
                  @click="removeItem(item)"
                >
                  <el-icon :size="12"><Delete /></el-icon>
                </button>
              </div>
            </footer>
          </article>
        </div>
      </div>

      <footer v-if="!loading && filteredItems.length > pageSize" class="mall-foot">
        <span>
          共 <b>{{ formatNumber(filteredItems.length) }}</b> 件商品 · 第 {{ page }} /
          {{ totalPages }} 页
        </span>
        <el-pagination
          background
          layout="prev, pager, next"
          :current-page="page"
          :page-size="pageSize"
          :total="filteredItems.length"
          :pager-count="5"
          @current-change="handlePageChange"
        />
      </footer>
    </section>

    <el-dialog
      v-model="dialogVisible"
      :title="editingItem ? '编辑商品' : '新增商品'"
      width="600px"
      :close-on-click-modal="false"
      @closed="handleDialogClosed"
    >
      <el-form
        ref="formRef"
        :model="form"
        :rules="formRules"
        label-position="top"
        class="mall-form"
        @submit.prevent="submitForm"
      >
        <div class="form-grid">
          <el-form-item label="商品名称" prop="name" class="form-grid__full">
            <el-input v-model="form.name" placeholder="例如：血糖试纸 50 片" maxlength="60" show-word-limit />
          </el-form-item>

          <el-form-item label="积分价格" prop="pointsCost">
            <el-input-number v-model="form.pointsCost" :min="1" :max="999999" :step="50" controls-position="right" />
          </el-form-item>

          <el-form-item label="库存数量" prop="stock">
            <el-input-number v-model="form.stock" :min="0" :max="999999" :step="10" controls-position="right" />
          </el-form-item>

          <el-form-item label="上架状态" prop="status">
            <el-select v-model="form.status">
              <el-option label="上架在售" value="ON_SALE" />
              <el-option label="下架停售" value="OFF_SHELF" />
            </el-select>
          </el-form-item>

          <el-form-item label="商品图片 URL" prop="image">
            <el-input v-model="form.image" placeholder="https://…（选填）" />
          </el-form-item>

          <el-form-item label="商品描述" prop="description" class="form-grid__full">
            <el-input
              v-model="form.description"
              type="textarea"
              :rows="3"
              maxlength="200"
              show-word-limit
              placeholder="简要说明商品规格、适用人群或兑换须知"
            />
          </el-form-item>
        </div>
      </el-form>

      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitForm">
          {{ editingItem ? '保存修改' : '创建商品' }}
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import {
  Box,
  Coin,
  Delete,
  Edit,
  Goods,
  Plus,
  Refresh,
  Search,
} from '@element-plus/icons-vue'
import PageHeader from '@/components/PageHeader.vue'
import EmptyState from '@/components/EmptyState.vue'
import {
  createMallItem,
  deleteMallItem,
  fetchMallItems,
  updateMallItem,
} from '@/api/mall'
import type { ListOrPage } from '@/types/common'
import type { MallItem, MallItemPayload, MallItemStatus } from '@/types/mall'
import { formatNumber, initialOf } from '@/utils/format'

const LOW_STOCK = 10
const pageSize = 9

const items = ref<MallItem[]>([])
const loading = ref(false)
const failed = ref(false)
const keyword = ref('')
const statusFilter = ref<'ALL' | MallItemStatus>('ALL')
const page = ref(1)
const updatingId = ref<number | null>(null)

function toList(value: ListOrPage<MallItem>): MallItem[] {
  return Array.isArray(value) ? value : value.records ?? []
}

async function load(): Promise<void> {
  loading.value = true
  failed.value = false
  try {
    items.value = toList(await fetchMallItems())
  } catch {
    items.value = []
    failed.value = true
  } finally {
    loading.value = false
  }
}

function itemStatus(item: MallItem): MallItemStatus {
  if (item.status === 'ON_SALE' || item.status === 'OFF_SHELF') return item.status
  return item.enabled === false ? 'OFF_SHELF' : 'ON_SALE'
}

function isOnSale(item: MallItem): boolean {
  return itemStatus(item) === 'ON_SALE'
}

const filteredItems = computed(() => {
  const value = keyword.value.trim().toLowerCase()
  return items.value.filter((item) => {
    const keywordMatch =
      !value ||
      `${item.name} ${item.description ?? ''}`.toLowerCase().includes(value)
    const statusMatch = statusFilter.value === 'ALL' || itemStatus(item) === statusFilter.value
    return keywordMatch && statusMatch
  })
})

const totalPages = computed(() => Math.max(1, Math.ceil(filteredItems.value.length / pageSize)))

const pagedItems = computed(() => {
  const start = (page.value - 1) * pageSize
  return filteredItems.value.slice(start, start + pageSize)
})

const onSaleCount = computed(() => items.value.filter((item) => isOnSale(item)).length)
const lowStockCount = computed(() =>
  items.value.filter((item) => item.stock < LOW_STOCK).length,
)
const totalStock = computed(() =>
  items.value.reduce((sum, item) => sum + (item.stock ?? 0), 0),
)

watch([keyword, statusFilter], () => {
  page.value = 1
})

watch(totalPages, (value) => {
  if (page.value > value) page.value = value
})

function resetFilters(): void {
  keyword.value = ''
  statusFilter.value = 'ALL'
  page.value = 1
}

function handlePageChange(nextPage: number): void {
  page.value = nextPage
}

async function toggleShelf(item: MallItem): Promise<void> {
  if (updatingId.value != null) return
  const nextStatus: MallItemStatus = isOnSale(item) ? 'OFF_SHELF' : 'ON_SALE'
  updatingId.value = item.id

  try {
    await updateMallItem(item.id, {
      name: item.name,
      pointsCost: item.pointsCost,
      stock: item.stock,
      image: item.image ?? null,
      description: item.description ?? null,
      status: nextStatus,
    })
    item.status = nextStatus
    item.enabled = nextStatus === 'ON_SALE'
    ElMessage.success(nextStatus === 'ON_SALE' ? '商品已上架' : '商品已下架')
  } catch {
    // 全局错误提示
  } finally {
    updatingId.value = null
  }
}

// ---------------- 新增 / 编辑 ----------------
interface MallForm {
  name: string
  pointsCost: number
  stock: number
  status: MallItemStatus
  image: string
  description: string
}

const dialogVisible = ref(false)
const saving = ref(false)
const editingItem = ref<MallItem | null>(null)
const formRef = ref<FormInstance>()

const form = reactive<MallForm>({
  name: '',
  pointsCost: 500,
  stock: 20,
  status: 'ON_SALE',
  image: '',
  description: '',
})

const formRules: FormRules = {
  name: [
    { required: true, message: '请输入商品名称', trigger: 'blur' },
    { min: 2, max: 60, message: '商品名称长度应为 2 - 60 个字符', trigger: 'blur' },
  ],
  pointsCost: [
    { required: true, message: '请输入积分价格', trigger: 'change' },
    { type: 'number', min: 1, message: '积分价格至少为 1', trigger: 'change' },
  ],
  stock: [
    { required: true, message: '请输入库存数量', trigger: 'change' },
    { type: 'number', min: 0, message: '库存不能为负数', trigger: 'change' },
  ],
}

function openCreate(): void {
  editingItem.value = null
  Object.assign(form, {
    name: '',
    pointsCost: 500,
    stock: 20,
    status: 'ON_SALE',
    image: '',
    description: '',
  })
  dialogVisible.value = true
  formRef.value?.clearValidate()
}

function openEdit(item: MallItem): void {
  editingItem.value = item
  Object.assign(form, {
    name: item.name,
    pointsCost: item.pointsCost,
    stock: item.stock,
    status: itemStatus(item),
    image: item.image ?? '',
    description: item.description ?? '',
  })
  dialogVisible.value = true
  formRef.value?.clearValidate()
}

function handleDialogClosed(): void {
  editingItem.value = null
  formRef.value?.clearValidate()
}

async function submitForm(): Promise<void> {
  const formEl = formRef.value
  if (!formEl || saving.value) return
  try {
    await formEl.validate()
  } catch {
    return
  }

  const payload: MallItemPayload = {
    name: form.name.trim(),
    pointsCost: form.pointsCost,
    stock: form.stock,
    status: form.status,
    image: form.image.trim() || null,
    description: form.description.trim() || null,
  }

  saving.value = true
  try {
    if (editingItem.value) {
      await updateMallItem(editingItem.value.id, payload)
      ElMessage.success('商品信息已更新')
    } else {
      await createMallItem(payload)
      ElMessage.success('商品已创建')
    }
    dialogVisible.value = false
    await load()
  } catch {
    // 全局错误提示
  } finally {
    saving.value = false
  }
}

async function removeItem(item: MallItem): Promise<void> {
  try {
    await ElMessageBox.confirm(
      `删除后「${item.name}」将从积分商城移除，且不可恢复。确认删除吗？`,
      '删除商品',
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
    await deleteMallItem(item.id)
    ElMessage.success('商品已删除')
    await load()
  } catch {
    // 全局错误提示
  }
}

onMounted(() => {
  void load()
})
</script>

<style scoped lang="scss">
.mall-panel {
  display: flex;
  flex-direction: column;
  min-width: 0;
  overflow: hidden;
  background: var(--gp-card);
  border: 1px solid var(--gp-border);
  border-radius: var(--gp-radius-card);
  box-shadow: var(--gp-shadow-card);
}

.mall-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
  padding: 15px 18px;
  border-bottom: 1px solid var(--gp-border);
  background: linear-gradient(180deg, #fff 0%, #fbfdfd 100%);

  &__title {
    display: flex;
    flex-direction: column;
    gap: 6px;

    h3 {
      color: var(--gp-text);
      font-size: 14px;
      font-weight: 600;
    }
  }

  &__chips {
    display: flex;
    align-items: center;
    flex-wrap: wrap;
    gap: 8px;
  }

  &__filters {
    display: flex;
    align-items: center;
    gap: 8px;
    flex-wrap: wrap;
  }
}

.stat-chip {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  color: var(--gp-text-secondary);
  font-size: 9.5px;
  font-variant-numeric: tabular-nums;

  .dot {
    width: 5px;
    height: 5px;
    border-radius: 50%;

    &.is-on {
      background: #22c55e;
    }

    &.is-off {
      background: #94a3b8;
    }

    &.is-warn {
      background: #f59e0b;
    }
  }

  &--muted {
    padding-left: 8px;
    color: var(--gp-text-muted);
    border-left: 1px solid var(--gp-border);
  }
}

.search-input {
  width: 230px;
}

.status-select {
  width: 116px;
}

.text-action {
  padding: 0 2px;
  color: var(--gp-text-muted);
  font-size: 12px;
  background: none;
  border: none;

  &:hover {
    color: var(--gp-primary-dark);
  }
}

.mall-body {
  padding: 16px;
  background: #fafcfd;
}

.mall-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 14px;
}

.item-card {
  display: flex;
  flex-direction: column;
  min-width: 0;
  overflow: hidden;
  background: #fff;
  border: 1px solid var(--gp-border);
  border-radius: 12px;
  transition:
    border-color 0.22s var(--gp-ease),
    box-shadow 0.22s var(--gp-ease),
    transform 0.22s var(--gp-ease);

  &:hover {
    border-color: #d3ebe7;
    box-shadow: 0 10px 26px rgba(16, 40, 60, 0.08);
    transform: translateY(-2px);
  }

  &__media {
    position: relative;
    height: 134px;
    overflow: hidden;
    background: linear-gradient(135deg, #eafaf7, #d4f2ed);

    &.tone-2 {
      background: linear-gradient(135deg, #eef5ff, #dbeafe);
    }

    &.tone-3 {
      background: linear-gradient(135deg, #fff8e9, #fef0d2);
    }

    &.tone-4 {
      background: linear-gradient(135deg, #f6f1ff, #ede4ff);
    }
  }

  &__image {
    width: 100%;
    height: 100%;

    :deep(img) {
      transition: transform 0.4s var(--gp-ease);
    }
  }

  &:hover &__image :deep(img) {
    transform: scale(1.04);
  }

  &__placeholder {
    position: relative;
    display: flex;
    align-items: center;
    justify-content: center;
    width: 100%;
    height: 100%;
    color: rgba(14, 148, 135, 0.5);
  }

  &__mark {
    position: absolute;
    top: 50%;
    left: 50%;
    color: rgba(255, 255, 255, 0.65);
    font-size: 82px;
    font-weight: 800;
    line-height: 1;
    letter-spacing: -0.06em;
    transform: translate(-50%, -52%);
    user-select: none;
  }

  &__placeholder .el-icon {
    position: relative;
    z-index: 1;
    opacity: 0.6;
  }

  &__status {
    position: absolute;
    top: 10px;
    left: 10px;
    padding: 2px 7px;
    font-size: 9px;
    font-weight: 500;
    border-radius: 4px;
    backdrop-filter: blur(4px);

    &.is-on {
      color: #15803d;
      background: rgba(240, 253, 244, 0.92);
    }

    &.is-off {
      color: #475569;
      background: rgba(241, 245, 249, 0.92);
    }
  }

  &__warning {
    position: absolute;
    top: 10px;
    right: 10px;
    padding: 2px 7px;
    color: #b45309;
    font-size: 9px;
    font-weight: 500;
    background: rgba(255, 251, 235, 0.94);
    border-radius: 4px;

    &.is-out {
      color: #b91c1c;
      background: rgba(254, 242, 242, 0.94);
    }
  }

  &__body {
    flex: 1;
    padding: 12px 13px 10px;
  }

  &__name {
    overflow: hidden;
    color: var(--gp-text);
    font-size: 13px;
    font-weight: 600;
    line-height: 1.45;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  &__desc {
    display: -webkit-box;
    height: 34px;
    margin-top: 3px;
    overflow: hidden;
    color: var(--gp-text-muted);
    font-size: 10.5px;
    line-height: 1.6;
    -webkit-box-orient: vertical;
    -webkit-line-clamp: 2;
  }

  &__meta {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 8px;
    margin-top: 9px;
  }

  &__footer {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 8px;
    padding: 9px 12px;
    border-top: 1px solid #f1f5f8;
    background: #fcfdfd;
  }

  &__actions {
    display: flex;
    align-items: center;
    gap: 3px;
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

.stock {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  color: var(--gp-text-muted);
  font-size: 9.5px;
  font-variant-numeric: tabular-nums;

  &.is-low {
    color: #b45309;
  }
}

.shelf-switch {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 0;
  color: var(--gp-text-muted);
  font-size: 9.5px;
  background: none;
  border: none;

  &__track {
    position: relative;
    width: 26px;
    height: 14px;
    background: #dbe3ea;
    border-radius: 999px;
    transition: background-color 0.2s var(--gp-ease);

    i {
      position: absolute;
      top: 2px;
      left: 2px;
      width: 10px;
      height: 10px;
      background: #fff;
      border-radius: 50%;
      box-shadow: 0 1px 3px rgba(16, 40, 60, 0.18);
      transition: left 0.2s var(--gp-ease);
    }
  }

  &.is-on {
    color: var(--gp-primary-dark);

    .shelf-switch__track {
      background: var(--gp-primary);

      i {
        left: 14px;
      }
    }
  }

  &.is-busy {
    cursor: wait;
    opacity: 0.6;
  }
}

.card-action {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  padding: 3px 5px;
  color: var(--gp-text-secondary);
  font-size: 9.5px;
  background: transparent;
  border: none;
  border-radius: 4px;
  transition: all 0.16s var(--gp-ease);

  &:hover {
    color: var(--gp-primary-dark);
    background: var(--gp-primary-light);
  }

  &.is-danger:hover {
    color: var(--gp-danger);
    background: #fef2f2;
  }
}

.mall-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  padding: 13px 18px;
  border-top: 1px solid var(--gp-border);
  color: var(--gp-text-muted);
  font-size: 11px;

  b {
    color: var(--gp-text);
    font-weight: 600;
    font-variant-numeric: tabular-nums;
  }
}

.item-skeleton {
  padding: 0 0 12px;
  overflow: hidden;
  background: #fff;
  border: 1px solid var(--gp-border);
  border-radius: 12px;

  span {
    display: block;
    background: linear-gradient(90deg, #f2f5f8 25%, #fafcfc 37%, #f2f5f8 63%);
    background-size: 400% 100%;
    animation: gp-shimmer 1.4s ease infinite;
  }

  &__media {
    width: 100%;
    height: 134px;
  }

  &__line {
    width: 76%;
    height: 9px;
    margin: 12px 13px 0;
    border-radius: 4px;

    &--title {
      width: 52%;
      height: 11px;
    }
  }

  &__foot {
    display: flex;
    justify-content: space-between;
    margin: 16px 13px 0;

    span {
      width: 54px;
      height: 14px;
      border-radius: 4px;
    }
  }
}

.form-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0 14px;

  &__full {
    grid-column: 1 / -1;
  }
}

.mall-form {
  :deep(.el-form-item) {
    margin-bottom: 16px;
  }

  :deep(.el-input-number) {
    width: 100%;
  }
}

@media (max-width: 1380px) {
  .mall-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 860px) {
  .mall-head {
    align-items: flex-start;
    flex-direction: column;
  }

  .mall-head__filters {
    width: 100%;
  }

  .search-input {
    width: 100%;
  }
}

@media (max-width: 620px) {
  .mall-grid {
    grid-template-columns: minmax(0, 1fr);
  }

  .form-grid {
    grid-template-columns: minmax(0, 1fr);
  }

  .mall-foot {
    align-items: flex-start;
    flex-direction: column;
  }
}
</style>

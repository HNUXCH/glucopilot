<template>
  <div class="gp-view device-view">
    <PageHeader
      eyebrow="Device Management"
      title="设备管理"
      description="设备接入、患者绑定与心跳健康度监控"
    >
      <el-button :loading="loading" @click="refreshAll">
        <el-icon v-if="!loading"><Refresh /></el-icon>
        刷新
      </el-button>
    </PageHeader>

    <div class="device-stats">
      <div
        v-for="card in deviceStatCards"
        :key="card.status"
        class="device-stat"
        :class="`device-stat--${card.tone}`"
      >
        <div class="device-stat__head">
          <span class="device-stat__icon">
            <el-icon :size="15"><component :is="card.icon" /></el-icon>
          </span>
          <span class="device-stat__label">{{ card.label }}</span>
          <span class="device-stat__percent">
            {{ statsFailed ? '—' : formatPercent(card.percent / 100, 0) }}
          </span>
        </div>
        <div class="device-stat__value">
          {{ statsFailed ? '—' : formatNumber(card.count) }}
          <small>台</small>
        </div>
        <div class="device-stat__bar">
          <span :style="{ width: `${statsFailed ? 0 : card.percent}%` }" />
        </div>
      </div>
    </div>

    <DataTableWrapper
      :loading="loading"
      :empty="rows.length === 0"
      :total="total"
      :page="page"
      :size="size"
      :empty-title="failed ? '设备数据加载失败' : '暂无设备'"
      :empty-description="
        failed ? '请确认后端服务已启动，或稍后重试' : '新增设备或调整筛选条件后查看'
      "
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
              placeholder="搜索设备 SN"
              clearable
            >
              <template #prefix>
                <el-icon><Search /></el-icon>
              </template>
            </el-input>
            <el-select v-model="statusFilter" class="status-select" placeholder="全部状态">
              <el-option
                v-for="option in statusOptions"
                :key="option.value"
                :label="option.label"
                :value="option.value"
              />
            </el-select>
            <button
              v-if="keyword || statusFilter !== 'ALL'"
              type="button"
              class="text-action"
              @click="resetFilters"
            >
              重置
            </button>
          </div>
          <div class="table-toolbar__right">
            <span class="result-count">共 <b>{{ formatNumber(total) }}</b> 台设备</span>
            <el-button type="primary" @click="openCreate">
              <el-icon><Plus /></el-icon>
              新增设备
            </el-button>
          </div>
        </div>
      </template>

      <template #empty-action>
        <el-button v-if="failed" size="small" @click="load">重新加载</el-button>
        <el-button v-else size="small" type="primary" @click="openCreate">新增设备</el-button>
      </template>

      <el-table :data="rows" row-key="id" size="large">
        <el-table-column label="设备 SN" min-width="176">
          <template #default="{ row }">
            <div class="sn-cell">
              <span class="gp-mono sn-cell__text">{{ (row as AdminDevice).sn }}</span>
              <button
                type="button"
                class="sn-cell__copy"
                title="复制 SN"
                @click.stop="copySn((row as AdminDevice).sn)"
              >
                <el-icon :size="12"><CopyDocument /></el-icon>
              </button>
            </div>
          </template>
        </el-table-column>

        <el-table-column label="型号" width="120">
          <template #default="{ row }">
            <span class="model-text">{{ (row as AdminDevice).model || '—' }}</span>
          </template>
        </el-table-column>

        <el-table-column label="固件" width="104">
          <template #default="{ row }">
            <span class="gp-mono firmware">
              {{ (row as AdminDevice).firmwareVersion ? `v${(row as AdminDevice).firmwareVersion}` : '—' }}
            </span>
          </template>
        </el-table-column>

        <el-table-column label="电量" width="130">
          <template #default="{ row }">
            <div class="battery-cell">
              <el-progress
                :percentage="clampBattery((row as AdminDevice).battery)"
                :stroke-width="6"
                :show-text="false"
                :color="batteryColor((row as AdminDevice).battery)"
                class="battery-cell__bar"
              />
              <span :class="{ 'is-low': ((row as AdminDevice).battery ?? 100) < 20 }">
                {{ (row as AdminDevice).battery ?? '—' }}%
              </span>
            </div>
          </template>
        </el-table-column>

        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <span
              class="device-status"
              :class="`device-status--${normalizeStatus((row as AdminDevice).status).toLowerCase()}`"
            >
              <i />
              {{ statusLabel((row as AdminDevice).status) }}
            </span>
          </template>
        </el-table-column>

        <el-table-column label="绑定患者" min-width="136">
          <template #default="{ row }">
            <span v-if="boundPatientName(row as AdminDevice)" class="bound-patient">
              {{ boundPatientName(row as AdminDevice) }}
            </span>
            <span v-else class="gp-muted">未绑定</span>
          </template>
        </el-table-column>

        <el-table-column label="最后心跳" width="128">
          <template #default="{ row }">
            <el-tooltip
              v-if="(row as AdminDevice).lastHeartbeatAt"
              :content="formatDateTime((row as AdminDevice).lastHeartbeatAt)"
              placement="top"
            >
              <span class="heartbeat">{{ formatRelativeTime((row as AdminDevice).lastHeartbeatAt) }}</span>
            </el-tooltip>
            <span v-else class="gp-muted">—</span>
          </template>
        </el-table-column>

        <el-table-column label="操作" width="126" fixed="right">
          <template #default="{ row }">
            <div class="row-actions">
              <button type="button" class="gp-link" @click.stop="openEdit(row as AdminDevice)">
                编辑
              </button>
              <span class="row-actions__sep" />
              <el-dropdown
                trigger="click"
                placement="bottom-end"
                @command="handleCommand"
              >
                <button type="button" class="more-btn">
                  更多
                  <el-icon :size="10"><ArrowDown /></el-icon>
                </button>
                <template #dropdown>
                  <el-dropdown-menu>
                    <el-dropdown-item
                      :command="`unbind:${(row as AdminDevice).id}`"
                      :disabled="!boundPatientName(row as AdminDevice)"
                    >
                      解绑患者
                    </el-dropdown-item>
                    <el-dropdown-item :command="`delete:${(row as AdminDevice).id}`" divided>
                      删除设备
                    </el-dropdown-item>
                  </el-dropdown-menu>
                </template>
              </el-dropdown>
            </div>
          </template>
        </el-table-column>
      </el-table>
    </DataTableWrapper>

    <el-dialog
      v-model="dialogVisible"
      :title="editingDevice ? '编辑设备' : '新增设备'"
      width="560px"
      :close-on-click-modal="false"
      @closed="handleDialogClosed"
    >
      <el-form
        ref="formRef"
        :model="form"
        :rules="formRules"
        label-position="top"
        class="device-form"
        @submit.prevent="submitForm"
      >
        <div class="form-grid">
          <el-form-item label="设备 SN" prop="sn" class="form-grid__full">
            <el-input
              v-model="form.sn"
              placeholder="例如 GP-2025-0001"
              :disabled="Boolean(editingDevice)"
              maxlength="32"
            />
            <span class="form-hint">SN 为设备唯一标识，创建后不可修改</span>
          </el-form-item>

          <el-form-item label="设备型号" prop="model">
            <el-select
              v-model="form.model"
              placeholder="选择或输入型号"
              filterable
              allow-create
              default-first-option
            >
              <el-option label="GP-A1" value="GP-A1" />
              <el-option label="GP-A2" value="GP-A2" />
              <el-option label="GP-B1" value="GP-B1" />
            </el-select>
          </el-form-item>

          <el-form-item label="固件版本" prop="firmwareVersion">
            <el-input v-model="form.firmwareVersion" placeholder="例如 1.2.0" maxlength="24" />
          </el-form-item>

          <el-form-item v-if="editingDevice" label="设备状态" prop="status" class="form-grid__full">
            <el-select v-model="form.status" placeholder="选择设备状态">
              <el-option
                v-for="option in deviceStatusOptions"
                :key="option.value"
                :label="option.label"
                :value="option.value"
              />
            </el-select>
          </el-form-item>
        </div>
      </el-form>

      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitForm">
          {{ editingDevice ? '保存修改' : '创建设备' }}
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch, type Component } from 'vue'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import {
  ArrowDown,
  CircleCheck,
  CircleClose,
  CopyDocument,
  Link,
  Plus,
  Refresh,
  Search,
  WarningFilled,
} from '@element-plus/icons-vue'
import PageHeader from '@/components/PageHeader.vue'
import DataTableWrapper from '@/components/DataTableWrapper.vue'
import {
  createDevice,
  deleteDevice,
  fetchDevices,
  unbindDevice,
  updateDevice,
} from '@/api/device'
import { fetchDeviceStatus } from '@/api/dashboard'
import type { AdminDevice, DeviceStatus } from '@/types/device'
import type { DeviceStatusCount } from '@/types/dashboard'
import {
  formatDateTime,
  formatNumber,
  formatPercent,
  formatRelativeTime,
} from '@/utils/format'

const keyword = ref('')
const statusFilter = ref<'ALL' | DeviceStatus>('ALL')
const page = ref(1)
const size = ref(10)
const total = ref(0)
const rows = ref<AdminDevice[]>([])
const loading = ref(false)
const failed = ref(false)

const statusStats = ref<DeviceStatusCount[]>([])
const statsFailed = ref(false)

const statusOptions = [
  { label: '全部状态', value: 'ALL' },
  { label: '在线', value: 'ONLINE' },
  { label: '离线', value: 'OFFLINE' },
  { label: '故障', value: 'FAULT' },
  { label: '未绑定', value: 'UNBOUND' },
]

const deviceStatusOptions = [
  { label: '在线', value: 'ONLINE' },
  { label: '离线', value: 'OFFLINE' },
  { label: '故障', value: 'FAULT' },
  { label: '未绑定', value: 'UNBOUND' },
]

let searchTimer: number | undefined

async function load(): Promise<void> {
  loading.value = true
  failed.value = false
  try {
    const result = await fetchDevices({
      keyword: keyword.value.trim() || undefined,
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

async function loadStats(): Promise<void> {
  statsFailed.value = false
  try {
    statusStats.value = (await fetchDeviceStatus()) ?? []
  } catch {
    statusStats.value = []
    statsFailed.value = true
  }
}

async function refreshAll(): Promise<void> {
  await Promise.all([load(), loadStats()])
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

watch(statusFilter, () => {
  page.value = 1
  void load()
})

function resetFilters(): void {
  keyword.value = ''
  statusFilter.value = 'ALL'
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

function countFor(status: DeviceStatus): number {
  return statusStats.value.find((item) => item.status === status)?.count ?? 0
}

const statsTotal = computed(() =>
  statusStats.value.reduce((sum, item) => sum + (item.count ?? 0), 0),
)

const deviceStatCards = computed<
  Array<{
    status: DeviceStatus
    label: string
    count: number
    percent: number
    tone: string
    icon: Component
  }>
>(() => [
  {
    status: 'ONLINE',
    label: '在线',
    count: countFor('ONLINE'),
    percent: statsTotal.value ? (countFor('ONLINE') / statsTotal.value) * 100 : 0,
    tone: 'online',
    icon: CircleCheck,
  },
  {
    status: 'OFFLINE',
    label: '离线',
    count: countFor('OFFLINE'),
    percent: statsTotal.value ? (countFor('OFFLINE') / statsTotal.value) * 100 : 0,
    tone: 'offline',
    icon: CircleClose,
  },
  {
    status: 'FAULT',
    label: '故障',
    count: countFor('FAULT'),
    percent: statsTotal.value ? (countFor('FAULT') / statsTotal.value) * 100 : 0,
    tone: 'fault',
    icon: WarningFilled,
  },
  {
    status: 'UNBOUND',
    label: '未绑定',
    count: countFor('UNBOUND'),
    percent: statsTotal.value ? (countFor('UNBOUND') / statsTotal.value) * 100 : 0,
    tone: 'unbound',
    icon: Link,
  },
])

function normalizeStatus(status?: string): DeviceStatus {
  if (status === 'ONLINE' || status === 'OFFLINE' || status === 'FAULT' || status === 'UNBOUND') {
    return status
  }
  return 'OFFLINE'
}

function statusLabel(status?: string): string {
  const option = deviceStatusOptions.find((item) => item.value === status)
  return option?.label ?? '未知'
}

function boundPatientName(row: AdminDevice): string {
  return row.boundPatient?.nickname || row.patientNickname || ''
}

function clampBattery(battery?: number): number {
  if (battery == null) return 0
  return Math.min(100, Math.max(0, battery))
}

function batteryColor(battery?: number): string {
  if (battery == null) return '#94A3B8'
  if (battery < 20) return '#EF4444'
  if (battery < 50) return '#F59E0B'
  return '#12B5A5'
}

async function copySn(sn: string): Promise<void> {
  try {
    await navigator.clipboard.writeText(sn)
    ElMessage.success('设备 SN 已复制')
  } catch {
    ElMessage.warning('复制失败，请手动选择 SN')
  }
}

// ---------------- 新增 / 编辑 ----------------
interface DeviceForm {
  sn: string
  model: string
  firmwareVersion: string
  status: DeviceStatus
}

const dialogVisible = ref(false)
const editingDevice = ref<AdminDevice | null>(null)
const saving = ref(false)
const formRef = ref<FormInstance>()

const form = reactive<DeviceForm>({
  sn: '',
  model: 'GP-A1',
  firmwareVersion: '1.0.0',
  status: 'OFFLINE',
})

const formRules: FormRules = {
  sn: [
    { required: true, message: '请输入设备 SN', trigger: 'blur' },
    {
      pattern: /^[A-Za-z0-9][A-Za-z0-9-]{3,31}$/,
      message: 'SN 仅支持字母、数字与短横线，长度 4 - 32 位',
      trigger: 'blur',
    },
  ],
  model: [{ required: true, message: '请选择或输入设备型号', trigger: 'change' }],
}

function openCreate(): void {
  editingDevice.value = null
  Object.assign(form, {
    sn: '',
    model: 'GP-A1',
    firmwareVersion: '1.0.0',
    status: 'OFFLINE',
  })
  dialogVisible.value = true
  formRef.value?.clearValidate()
}

function openEdit(row: AdminDevice): void {
  editingDevice.value = row
  Object.assign(form, {
    sn: row.sn,
    model: row.model || 'GP-A1',
    firmwareVersion: row.firmwareVersion || '',
    status: normalizeStatus(row.status),
  })
  dialogVisible.value = true
  formRef.value?.clearValidate()
}

function handleDialogClosed(): void {
  editingDevice.value = null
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

  saving.value = true
  try {
    if (editingDevice.value) {
      await updateDevice(editingDevice.value.id, {
        model: form.model.trim(),
        firmwareVersion: form.firmwareVersion.trim(),
        status: form.status,
      })
      ElMessage.success('设备信息已更新')
    } else {
      await createDevice({
        sn: form.sn.trim(),
        model: form.model.trim(),
        firmwareVersion: form.firmwareVersion.trim() || undefined,
      })
      ElMessage.success('设备已创建')
    }
    dialogVisible.value = false
    await refreshAll()
  } catch {
    // 全局错误提示
  } finally {
    saving.value = false
  }
}

async function handleUnbind(row: AdminDevice): Promise<void> {
  const patientName = boundPatientName(row)
  try {
    await ElMessageBox.confirm(
      `解绑后「${row.sn}」将与患者${patientName ? `「${patientName}」` : ''}解除关联，历史数据保留。确认解绑吗？`,
      '解绑设备',
      {
        confirmButtonText: '确认解绑',
        cancelButtonText: '取消',
        type: 'warning',
      },
    )
  } catch {
    return
  }

  try {
    await unbindDevice(row.id)
    ElMessage.success('设备已解绑')
    await refreshAll()
  } catch {
    // 全局错误提示
  }
}

async function handleDelete(row: AdminDevice): Promise<void> {
  try {
    await ElMessageBox.confirm(
      `删除后「${row.sn}」将从设备列表移除，且不可恢复。确认删除吗？`,
      '删除设备',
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
    await deleteDevice(row.id)
    ElMessage.success('设备已删除')
    await refreshAll()
  } catch {
    // 全局错误提示
  }
}

async function handleCommand(command: string | number | object): Promise<void> {
  const [action, idText] = String(command).split(':')
  const id = Number(idText)
  const row = rows.value.find((item) => item.id === id)
  if (!row) return
  if (action === 'unbind') await handleUnbind(row)
  if (action === 'delete') await handleDelete(row)
}

onMounted(() => {
  void refreshAll()
})
</script>

<style scoped lang="scss">
.device-stats {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 16px;
}

.device-stat {
  --stat-tone: var(--gp-primary);
  --stat-soft: var(--gp-primary-light);

  position: relative;
  padding: 14px 16px 13px;
  overflow: hidden;
  background: var(--gp-card);
  border: 1px solid var(--gp-border);
  border-radius: 12px;
  box-shadow: var(--gp-shadow-card);

  &::after {
    position: absolute;
    top: -28px;
    right: -22px;
    width: 84px;
    height: 84px;
    pointer-events: none;
    content: '';
    background: radial-gradient(circle, var(--stat-soft) 0%, transparent 68%);
    opacity: 0.8;
  }

  &--online {
    --stat-tone: #12b5a5;
    --stat-soft: #e6f7f5;
  }

  &--offline {
    --stat-tone: #64748b;
    --stat-soft: #f1f5f9;
  }

  &--fault {
    --stat-tone: #ef4444;
    --stat-soft: #fdecec;
  }

  &--unbound {
    --stat-tone: #f59e0b;
    --stat-soft: #fef5e6;
  }

  &__head {
    display: flex;
    align-items: center;
    gap: 7px;
  }

  &__icon {
    display: grid;
    width: 25px;
    height: 25px;
    color: var(--stat-tone);
    background: var(--stat-soft);
    border-radius: 7px;
    place-items: center;
  }

  &__label {
    color: var(--gp-text-secondary);
    font-size: 11.5px;
    font-weight: 500;
  }

  &__percent {
    margin-left: auto;
    color: var(--gp-text-muted);
    font-size: 10px;
    font-variant-numeric: tabular-nums;
  }

  &__value {
    margin-top: 6px;
    color: var(--gp-text);
    font-size: 24px;
    font-weight: 700;
    line-height: 1.2;
    letter-spacing: -0.02em;
    font-variant-numeric: tabular-nums;

    small {
      margin-left: 2px;
      color: var(--gp-text-muted);
      font-size: 9.5px;
      font-weight: 400;
    }
  }

  &__bar {
    height: 4px;
    margin-top: 8px;
    overflow: hidden;
    background: #f1f5f9;
    border-radius: 999px;

    span {
      display: block;
      height: 100%;
      background: var(--stat-tone);
      border-radius: 999px;
      transition: width 0.5s var(--gp-ease);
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
    gap: 9px;
  }
}

.search-input {
  width: 240px;
}

.status-select {
  width: 126px;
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

.result-count {
  color: var(--gp-text-muted);
  font-size: 12px;

  b {
    color: var(--gp-text);
    font-weight: 600;
    font-variant-numeric: tabular-nums;
  }
}

.sn-cell {
  display: flex;
  align-items: center;
  gap: 5px;

  &__text {
    color: var(--gp-text);
    font-size: 11.5px;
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

:deep(.el-table__row:hover) .sn-cell__copy {
  opacity: 1;
}

.model-text {
  color: var(--gp-text-secondary);
  font-size: 12px;
}

.firmware {
  color: var(--gp-text-muted);
  font-size: 10.5px;
}

.battery-cell {
  display: flex;
  align-items: center;
  gap: 8px;

  &__bar {
    width: 66px;
  }

  span {
    color: var(--gp-text-secondary);
    font-size: 10.5px;
    font-weight: 500;
    font-variant-numeric: tabular-nums;

    &.is-low {
      color: var(--gp-danger);
      font-weight: 600;
    }
  }
}

.device-status {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 22px;
  padding: 0 8px;
  font-size: 10.5px;
  font-weight: 500;
  border-radius: 999px;

  i {
    width: 5px;
    height: 5px;
    border-radius: 50%;
  }

  &--online {
    color: #15803d;
    background: #f0fdf4;

    i {
      background: #22c55e;
      box-shadow: 0 0 0 2px rgba(34, 197, 94, 0.14);
    }
  }

  &--offline {
    color: #64748b;
    background: #f1f5f9;

    i {
      background: #94a3b8;
    }
  }

  &--fault {
    color: #b91c1c;
    background: #fef2f2;

    i {
      background: #ef4444;
    }
  }

  &--unbound {
    color: #b45309;
    background: #fffbeb;

    i {
      background: #f59e0b;
    }
  }
}

.bound-patient {
  display: inline-flex;
  align-items: center;
  height: 22px;
  padding: 0 7px;
  color: var(--gp-primary-dark);
  font-size: 10.5px;
  font-weight: 500;
  background: var(--gp-primary-light);
  border-radius: 5px;
}

.heartbeat {
  color: var(--gp-text-muted);
  font-size: 11px;
  border-bottom: 1px dashed #d8e1ea;
  cursor: help;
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

.more-btn {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  padding: 0;
  color: var(--gp-text-secondary);
  font-size: 12px;
  background: none;
  border: none;

  &:hover {
    color: var(--gp-primary-dark);
  }
}

.device-form {
  :deep(.el-form-item) {
    margin-bottom: 16px;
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

.form-hint {
  display: block;
  margin-top: 4px;
  color: var(--gp-text-muted);
  font-size: 10px;
  line-height: 1.4;
}

@media (max-width: 1100px) {
  .device-stats {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 680px) {
  .device-stats {
    grid-template-columns: minmax(0, 1fr);
  }

  .search-input {
    width: 100%;
  }

  .form-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>

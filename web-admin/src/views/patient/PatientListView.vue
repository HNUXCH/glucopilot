<template>
  <div class="gp-view patient-view">
    <PageHeader
      eyebrow="Patient Management"
      title="患者管理"
      description="查看患者健康档案、设备绑定与账号状态"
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
      :empty-title="failed ? '患者数据加载失败' : '暂无符合条件的患者'"
      :empty-description="
        failed
          ? '请确认后端服务已启动，或调整筛选条件后重试'
          : '尝试更换关键词或状态筛选'
      "
      :empty-tone="failed ? 'error' : 'search'"
      @page-change="handlePageChange"
      @size-change="handleSizeChange"
    >
      <template #toolbar>
        <div class="table-toolbar">
          <div class="table-toolbar__left">
            <el-input
              v-model="keyword"
              class="search-input"
              placeholder="搜索昵称 / 手机号"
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
            <span class="result-count">共 <b>{{ formatNumber(total) }}</b> 位患者</span>
          </div>
        </div>
      </template>

      <template #empty-action>
        <el-button v-if="failed" size="small" @click="load">重新加载</el-button>
        <el-button v-else size="small" plain @click="resetFilters">清除筛选</el-button>
      </template>

      <el-table :data="rows" row-key="id" size="large" @row-click="openDetail">
        <el-table-column label="患者" min-width="220">
          <template #default="{ row }">
            <div class="patient-cell">
              <el-avatar
                :size="36"
                :src="(row as AdminPatient).avatar || undefined"
                class="patient-cell__avatar"
              >
                {{ initialOf((row as AdminPatient).nickname) }}
              </el-avatar>
              <div class="patient-cell__info">
                <b>{{ (row as AdminPatient).nickname }}</b>
                <span>
                  ID {{ (row as AdminPatient).id }}
                  <template v-if="(row as AdminPatient).city">
                    · {{ (row as AdminPatient).city }}
                  </template>
                </span>
              </div>
            </div>
          </template>
        </el-table-column>

        <el-table-column label="手机号" width="142">
          <template #default="{ row }">
            <span class="gp-mono phone">{{ maskPhone((row as AdminPatient).phone) }}</span>
          </template>
        </el-table-column>

        <el-table-column label="糖尿病类型" width="128">
          <template #default="{ row }">
            <span class="type-chip" :class="typeClass((row as AdminPatient).diabetesType)">
              {{ typeLabel((row as AdminPatient).diabetesType) }}
            </span>
          </template>
        </el-table-column>

        <el-table-column label="绑定设备 SN" width="158">
          <template #default="{ row }">
            <span v-if="deviceSn(row as AdminPatient)" class="gp-mono sn">
              {{ deviceSn(row as AdminPatient) }}
            </span>
            <span v-else class="gp-muted">未绑定</span>
          </template>
        </el-table-column>

        <el-table-column label="积分" width="104" align="right">
          <template #default="{ row }">
            <span class="points">{{ formatNumber((row as AdminPatient).pointsBalance ?? 0) }}</span>
          </template>
        </el-table-column>

        <el-table-column label="状态" width="102">
          <template #default="{ row }">
            <span
              class="status-pill"
              :class="(row as AdminPatient).status === 'ACTIVE' ? 'is-active' : 'is-disabled'"
            >
              <i />
              {{ (row as AdminPatient).status === 'ACTIVE' ? '正常' : '已禁用' }}
            </span>
          </template>
        </el-table-column>

        <el-table-column label="注册时间" width="150">
          <template #default="{ row }">
            <span class="time-text">{{ formatDate((row as AdminPatient).createdAt) }}</span>
          </template>
        </el-table-column>

        <el-table-column label="操作" width="136" fixed="right">
          <template #default="{ row }">
            <div class="row-actions">
              <button type="button" class="gp-link" @click.stop="openDetail(row)">
                详情
              </button>
              <span class="row-actions__sep" />
              <button
                type="button"
                class="gp-link"
                :class="(row as AdminPatient).status === 'ACTIVE' ? 'gp-link--danger' : ''"
                @click.stop="toggleStatus(row as AdminPatient)"
              >
                {{ (row as AdminPatient).status === 'ACTIVE' ? '禁用' : '启用' }}
              </button>
            </div>
          </template>
        </el-table-column>
      </el-table>
    </DataTableWrapper>

    <el-drawer
      v-model="drawerVisible"
      :size="620"
      :with-header="false"
      class="patient-drawer"
    >
      <div class="drawer">
        <header class="drawer__head">
          <div>
            <h2>患者详情</h2>
            <p>完整档案与近 7 天血糖概览</p>
          </div>
          <button type="button" class="drawer__close" @click="drawerVisible = false">
            <el-icon :size="16"><Close /></el-icon>
          </button>
        </header>

        <div class="drawer__body">
          <div class="profile-card">
            <el-avatar
              :size="58"
              :src="profile?.avatar || undefined"
              class="profile-card__avatar"
            >
              {{ initialOf(profile?.nickname) }}
            </el-avatar>
            <div class="profile-card__main">
              <div class="profile-card__name-row">
                <h3>{{ profile?.nickname || '—' }}</h3>
                <span
                  v-if="profile"
                  class="status-pill"
                  :class="profile.status === 'ACTIVE' ? 'is-active' : 'is-disabled'"
                >
                  <i />
                  {{ profile.status === 'ACTIVE' ? '正常' : '已禁用' }}
                </span>
              </div>
              <p class="profile-card__meta">
                ID {{ profile?.id ?? '—' }}
                <span class="dot-sep" />
                {{ genderLabel(profile?.gender) }}
                <span class="dot-sep" />
                {{ diabetesTypeLabel(profile?.diabetesType) }}
                <span class="dot-sep" />
                {{ profile?.city || '城市未填写' }}
              </p>
              <div class="profile-card__tags">
                <span class="soft-tag">
                  目标 {{ formatGlucose(profile?.targetLow ?? 3.9) }} –
                  {{ formatGlucose(profile?.targetHigh ?? 10) }} mmol/L
                </span>
                <span class="soft-tag">
                  积分 {{ formatNumber(profile?.pointsBalance ?? 0) }}
                </span>
              </div>
            </div>
            <button
              v-if="profile"
              type="button"
              class="profile-card__action"
              @click="toggleProfileStatus"
            >
              {{ profile.status === 'ACTIVE' ? '禁用账号' : '恢复账号' }}
            </button>
          </div>

          <div v-if="detailLoading" class="detail-skeleton">
            <div class="detail-skeleton__grid">
              <span v-for="index in 4" :key="index" />
            </div>
            <span class="detail-skeleton__line" />
            <span class="detail-skeleton__line detail-skeleton__line--short" />
          </div>

          <template v-else>
            <div v-if="detailError" class="detail-alert">
              <el-icon :size="14"><WarningFilled /></el-icon>
              档案详情加载失败，仅展示列表基础信息
              <button type="button" @click="retryDetail">重试</button>
            </div>

            <section class="detail-section">
              <div class="section-head">
                <h3>基础档案</h3>
              </div>
              <dl class="info-grid">
                <div>
                  <dt>手机号</dt>
                  <dd class="gp-mono">{{ maskPhone(profile?.phone) }}</dd>
                </div>
                <div>
                  <dt>年龄</dt>
                  <dd>{{ ageText }}</dd>
                </div>
                <div>
                  <dt>身高 / 体重</dt>
                  <dd>{{ bodyText }}</dd>
                </div>
                <div>
                  <dt>确诊时间</dt>
                  <dd>{{ formatDate(profile?.diagnosedAt) }}</dd>
                </div>
                <div>
                  <dt>注册时间</dt>
                  <dd>{{ formatDateTime(profile?.createdAt) }}</dd>
                </div>
                <div>
                  <dt>糖尿病类型</dt>
                  <dd>{{ diabetesTypeLabel(profile?.diabetesType) }}</dd>
                </div>
              </dl>
            </section>

            <section class="detail-section">
              <div class="section-head">
                <h3>绑定设备</h3>
                <span v-if="device" class="section-head__extra">
                  {{ formatRelativeTime(device.lastHeartbeatAt) }}上报
                </span>
              </div>
              <div v-if="device" class="device-card">
                <span class="device-card__icon">
                  <el-icon :size="20"><Monitor /></el-icon>
                </span>
                <div class="device-card__main">
                  <b class="gp-mono">{{ device.sn }}</b>
                  <span>{{ device.model || 'GlucoPilot 血糖仪' }}</span>
                </div>
                <div class="device-card__battery">
                  <span>电量 {{ device.battery ?? '—' }}%</span>
                  <el-progress
                    :percentage="device.battery ?? 0"
                    :stroke-width="5"
                    :show-text="false"
                    :color="batteryColor(device.battery)"
                  />
                </div>
                <span class="device-card__status">{{ deviceStatusText(device.status) }}</span>
              </div>
              <div v-else class="inline-empty">
                暂未绑定设备，患者可通过小程序自助绑定
              </div>
            </section>

            <section class="detail-section">
              <div class="section-head">
                <h3>近 7 天血糖概览</h3>
                <span v-if="summary" class="section-head__extra">
                  共 {{ summary.count }} 条记录
                </span>
              </div>

              <template v-if="summary">
                <div class="metric-grid">
                  <div class="metric-tile">
                    <span>平均血糖</span>
                    <b>{{ formatGlucose(summary.avg) }}<small>mmol/L</small></b>
                    <em>GMI {{ formatGlucose(summary.gmi) }}%</em>
                  </div>
                  <div class="metric-tile metric-tile--primary">
                    <span>TIR</span>
                    <b>{{ formatPercent(summary.tir) }}</b>
                    <em>目标范围内</em>
                  </div>
                  <div class="metric-tile">
                    <span>空腹均值</span>
                    <b>{{ formatGlucose(summary.fastingAvg) }}<small>mmol/L</small></b>
                    <em>FASTING</em>
                  </div>
                  <div class="metric-tile">
                    <span>餐后 2h 均值</span>
                    <b>{{ formatGlucose(summary.postprandialAvg) }}<small>mmol/L</small></b>
                    <em>PPG · 2h</em>
                  </div>
                </div>

                <div class="tir-block">
                  <div class="tir-track">
                    <span
                      class="tir-track__low"
                      :style="{ width: `${summary.tbr * 100}%` }"
                    />
                    <span
                      class="tir-track__in"
                      :style="{ width: `${summary.tir * 100}%` }"
                    />
                    <span
                      class="tir-track__high"
                      :style="{ width: `${summary.tar * 100}%` }"
                    />
                  </div>
                  <div class="tir-legend">
                    <span><i class="is-low" />低 {{ formatPercent(summary.tbr) }}</span>
                    <span><i class="is-in" />达标 {{ formatPercent(summary.tir) }}</span>
                    <span><i class="is-high" />高 {{ formatPercent(summary.tar) }}</span>
                  </div>
                </div>
              </template>

              <EmptyState
                v-else
                compact
                title="暂无 7 天统计数据"
                description="患者上传血糖记录后自动生成"
              />
            </section>

            <section class="detail-section">
              <div class="section-head">
                <h3>最近血糖记录</h3>
                <span class="section-head__extra">{{ readings.length }} 条</span>
              </div>

              <div v-if="readings.length > 0" class="reading-list">
                <div v-for="reading in readings" :key="reading.id" class="reading-row">
                  <div class="reading-row__time">
                    <b>{{ formatDateTime(reading.measuredAt, 'MM-DD HH:mm') }}</b>
                    <span>{{ glucosePeriodLabel(reading.period) }}</span>
                  </div>
                  <span
                    class="reading-row__value"
                    :style="{
                      color: glucoseLevelMeta(reading.level).color,
                      background: glucoseLevelMeta(reading.level).bg,
                    }"
                  >
                    {{ formatGlucose(reading.value) }}
                    <small>mmol/L</small>
                  </span>
                  <span class="reading-row__level">
                    {{ glucoseLevelMeta(reading.level).label }}
                  </span>
                  <span class="reading-row__source">{{ sourceText(reading.source) }}</span>
                </div>
              </div>

              <EmptyState
                v-else
                compact
                title="暂无血糖记录"
                description="该患者近 7 天没有上传血糖数据"
              />
            </section>
          </template>
        </div>
      </div>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  Close,
  Monitor,
  Refresh,
  Search,
  WarningFilled,
} from '@element-plus/icons-vue'
import PageHeader from '@/components/PageHeader.vue'
import DataTableWrapper from '@/components/DataTableWrapper.vue'
import EmptyState from '@/components/EmptyState.vue'
import { fetchPatientDetail, fetchPatients, updatePatientStatus } from '@/api/patient'
import type {
  AdminPatient,
  AdminPatientDetail,
  PatientStatus,
} from '@/types/patient'
import type { GlucoseReading, GlucoseSummary } from '@/types/glucose'
import {
  DIABETES_TYPE_SHORT_LABEL,
  diabetesTypeLabel,
  formatDate,
  formatDateTime,
  formatGlucose,
  formatNumber,
  formatPercent,
  formatRelativeTime,
  genderLabel,
  glucoseLevelMeta,
  glucosePeriodLabel,
  initialOf,
  maskPhone,
} from '@/utils/format'

const route = useRoute()

const keyword = ref(typeof route.query.keyword === 'string' ? route.query.keyword : '')
const statusFilter = ref<'ALL' | PatientStatus>('ALL')
const page = ref(1)
const size = ref(10)
const total = ref(0)
const rows = ref<AdminPatient[]>([])
const loading = ref(false)
const failed = ref(false)

const statusOptions = [
  { label: '全部状态', value: 'ALL' },
  { label: '正常', value: 'ACTIVE' },
  { label: '已禁用', value: 'DISABLED' },
]

let searchTimer: number | undefined

async function load(): Promise<void> {
  loading.value = true
  failed.value = false
  try {
    const result = await fetchPatients({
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

watch(
  () => route.query.keyword,
  (value) => {
    if (typeof value === 'string' && value !== keyword.value) {
      keyword.value = value
    }
  },
)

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

function typeClass(type?: string): string {
  return `type-chip--${(type || 'OTHER').toLowerCase()}`
}

function typeLabel(type?: string): string {
  if (!type) return '未分型'
  return DIABETES_TYPE_SHORT_LABEL[type] ?? type
}

function deviceSn(row: AdminPatient): string {
  return row.deviceSn || row.device?.sn || ''
}

function batteryColor(battery?: number): string {
  if (battery == null) return '#94A3B8'
  if (battery < 20) return '#EF4444'
  if (battery < 50) return '#F59E0B'
  return '#12B5A5'
}

function deviceStatusText(status?: string): string {
  if (status === 'ONLINE') return '在线'
  if (status === 'OFFLINE') return '离线'
  if (status === 'FAULT') return '故障'
  return '未知'
}

function sourceText(source?: string): string {
  if (source === 'DEVICE') return '设备'
  if (source === 'MANUAL') return '手动'
  return source || '—'
}

async function toggleStatus(row: AdminPatient): Promise<void> {
  const nextStatus: PatientStatus = row.status === 'ACTIVE' ? 'DISABLED' : 'ACTIVE'
  const action = nextStatus === 'DISABLED' ? '禁用' : '恢复'
  try {
    await ElMessageBox.confirm(
      nextStatus === 'DISABLED'
        ? `禁用后「${row.nickname}」将无法登录患者端，且设备数据不再同步。确认继续吗？`
        : `确认恢复「${row.nickname}」的账号访问权限？`,
      `${action}患者账号`,
      {
        confirmButtonText: action,
        cancelButtonText: '取消',
        type: nextStatus === 'DISABLED' ? 'warning' : 'info',
      },
    )
  } catch {
    return
  }

  try {
    await updatePatientStatus(row.id, nextStatus)
    row.status = nextStatus
    const listRow = rows.value.find((item) => item.id === row.id)
    if (listRow) listRow.status = nextStatus
    if (detail.value?.id === row.id) detail.value.status = nextStatus
    ElMessage.success(`已${action}该患者账号`)
  } catch {
    // 全局错误提示
  }
}

// ---------------- 详情抽屉 ----------------
const drawerVisible = ref(false)
const detailLoading = ref(false)
const detailError = ref(false)
const activePatient = ref<AdminPatient | null>(null)
const detail = ref<AdminPatientDetail | null>(null)

const profile = computed<AdminPatient | AdminPatientDetail | null>(
  () => detail.value ?? activePatient.value,
)

const summary = computed<GlucoseSummary | null>(
  () => detail.value?.summary7d ?? detail.value?.summary ?? null,
)

const readings = computed<GlucoseReading[]>(() => {
  const list = detail.value?.recentReadings ?? detail.value?.readings ?? []
  return list.slice(0, 6)
})

const device = computed(() => detail.value?.device ?? activePatient.value?.device ?? null)

const ageText = computed(() => {
  const birthYear = profile.value?.birthYear
  if (!birthYear) return '—'
  return `${new Date().getFullYear() - birthYear} 岁`
})

const bodyText = computed(() => {
  const height = profile.value?.heightCm
  const weight = profile.value?.weightKg
  if (!height && !weight) return '—'
  return `${height ? `${height.toFixed(0)} cm` : '—'} / ${weight ? `${weight.toFixed(1)} kg` : '—'}`
})

async function openDetail(row: AdminPatient): Promise<void> {
  activePatient.value = row
  detail.value = null
  detailError.value = false
  drawerVisible.value = true
  await loadDetail(row.id)
}

async function loadDetail(id: number): Promise<void> {
  detailLoading.value = true
  detailError.value = false
  try {
    detail.value = await fetchPatientDetail(id)
  } catch {
    detailError.value = true
  } finally {
    detailLoading.value = false
  }
}

function retryDetail(): void {
  if (activePatient.value) {
    void loadDetail(activePatient.value.id)
  }
}

function toggleProfileStatus(): void {
  if (profile.value) {
    void toggleStatus(profile.value)
  }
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
  width: 250px;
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

.patient-cell {
  display: flex;
  align-items: center;
  gap: 10px;

  &__avatar {
    flex-shrink: 0;
    color: var(--gp-primary-dark);
    font-size: 12px;
    font-weight: 600;
    background: linear-gradient(135deg, #e6f7f5, #d0efec);
  }

  &__info {
    display: flex;
    flex-direction: column;
    min-width: 0;
    line-height: 1.35;

    b {
      overflow: hidden;
      color: var(--gp-text);
      font-size: 12.5px;
      font-weight: 600;
      text-overflow: ellipsis;
      white-space: nowrap;
    }

    span {
      color: var(--gp-text-muted);
      font-size: 10px;
      font-variant-numeric: tabular-nums;
    }
  }
}

.phone {
  color: var(--gp-text-secondary);
  font-size: 11.5px;
}

.sn {
  color: var(--gp-text-secondary);
  font-size: 11px;
}

.points {
  color: var(--gp-text);
  font-size: 12px;
  font-weight: 600;
  font-variant-numeric: tabular-nums;
}

.time-text {
  color: var(--gp-text-muted);
  font-size: 11.5px;
  font-variant-numeric: tabular-nums;
}

.type-chip {
  display: inline-flex;
  align-items: center;
  height: 22px;
  padding: 0 8px;
  color: var(--gp-primary-dark);
  font-size: 10.5px;
  font-weight: 500;
  background: var(--gp-primary-light);
  border-radius: 5px;

  &--t1 {
    color: #1d4ed8;
    background: #eff6ff;
  }

  &--gestational {
    color: #6d28d9;
    background: #f5f3ff;
  }

  &--other {
    color: var(--gp-text-secondary);
    background: #f1f5f9;
  }
}

.status-pill {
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

  &.is-active {
    color: #15803d;
    background: #f0fdf4;

    i {
      background: #22c55e;
    }
  }

  &.is-disabled {
    color: #b91c1c;
    background: #fef2f2;

    i {
      background: #ef4444;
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

// ---------------- Drawer ----------------
:global(.patient-drawer .el-drawer__body) {
  padding: 0;
  overflow: hidden;
}

:global(.patient-drawer) {
  border-radius: 16px 0 0 16px;
}

.drawer {
  display: flex;
  flex-direction: column;
  height: 100%;

  &__head {
    display: flex;
    align-items: flex-start;
    justify-content: space-between;
    gap: 12px;
    flex-shrink: 0;
    padding: 20px 24px 16px;
    border-bottom: 1px solid var(--gp-border);

    h2 {
      color: var(--gp-text);
      font-size: 17px;
      font-weight: 600;
      line-height: 1.4;
    }

    p {
      margin-top: 2px;
      color: var(--gp-text-muted);
      font-size: 11.5px;
    }
  }

  &__close {
    display: grid;
    width: 28px;
    height: 28px;
    color: var(--gp-text-muted);
    background: #f4f7fa;
    border: none;
    border-radius: 7px;
    transition: all 0.18s var(--gp-ease);
    place-items: center;

    &:hover {
      color: var(--gp-text);
      background: #e9eef3;
    }
  }

  &__body {
    flex: 1;
    padding: 18px 24px 26px;
    overflow-y: auto;
  }
}

.profile-card {
  position: relative;
  display: flex;
  align-items: flex-start;
  gap: 14px;
  padding: 18px;
  overflow: hidden;
  background:
    radial-gradient(320px 160px at 90% 0%, rgba(18, 181, 165, 0.1) 0%, transparent 70%),
    #fbfdfd;
  border: 1px solid #e3f1ef;
  border-radius: 14px;

  &__avatar {
    flex-shrink: 0;
    color: var(--gp-primary-dark);
    font-size: 20px;
    font-weight: 600;
    background: linear-gradient(135deg, #d7f3ef, #b8e7e2);
    border: 2px solid #fff;
    box-shadow: 0 4px 12px rgba(18, 181, 165, 0.16);
  }

  &__main {
    flex: 1;
    min-width: 0;
  }

  &__name-row {
    display: flex;
    align-items: center;
    gap: 8px;
  }

  &__name-row h3 {
    color: var(--gp-text);
    font-size: 18px;
    font-weight: 650;
    letter-spacing: -0.01em;
  }

  &__meta {
    display: flex;
    align-items: center;
    flex-wrap: wrap;
    gap: 4px;
    margin-top: 4px;
    color: var(--gp-text-secondary);
    font-size: 11px;
  }

  &__tags {
    display: flex;
    align-items: center;
    flex-wrap: wrap;
    gap: 6px;
    margin-top: 10px;
  }

  &__action {
    flex-shrink: 0;
    padding: 5px 9px;
    color: var(--gp-text-secondary);
    font-size: 10.5px;
    background: #fff;
    border: 1px solid var(--gp-border);
    border-radius: 6px;
    transition: all 0.18s var(--gp-ease);

    &:hover {
      color: var(--gp-danger);
      border-color: #fbc7c7;
      background: #fef2f2;
    }
  }
}

.dot-sep {
  width: 2px;
  height: 2px;
  margin: 0 3px;
  background: #cbd5e1;
  border-radius: 50%;
}

.soft-tag {
  display: inline-flex;
  align-items: center;
  height: 21px;
  padding: 0 7px;
  color: var(--gp-text-secondary);
  font-size: 10px;
  background: #fff;
  border: 1px solid #e8f2f0;
  border-radius: 5px;
}

.detail-section {
  padding-top: 20px;
  margin-top: 20px;
  border-top: 1px dashed var(--gp-border);

  &:first-of-type {
    margin-top: 16px;
  }
}

.section-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 10px;

  h3 {
    color: var(--gp-text);
    font-size: 13px;
    font-weight: 600;
  }

  &__extra {
    color: var(--gp-text-muted);
    font-size: 10.5px;
  }
}

.info-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 1px;
  overflow: hidden;
  background: var(--gp-border);
  border: 1px solid var(--gp-border);
  border-radius: 10px;

  div {
    padding: 10px 12px;
    background: #fff;
  }

  dt {
    color: var(--gp-text-muted);
    font-size: 10px;
  }

  dd {
    margin: 3px 0 0;
    overflow: hidden;
    color: var(--gp-text);
    font-size: 12px;
    font-weight: 500;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
}

.device-card {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 12px 14px;
  background: #f8fbfb;
  border: 1px solid #e8f1f0;
  border-radius: 10px;

  &__icon {
    display: grid;
    width: 36px;
    height: 36px;
    flex-shrink: 0;
    color: var(--gp-primary-dark);
    background: #fff;
    border: 1px solid #e0efed;
    border-radius: 9px;
    place-items: center;
  }

  &__main {
    display: flex;
    flex-direction: column;
    line-height: 1.4;

    b {
      color: var(--gp-text);
      font-size: 11.5px;
      font-weight: 600;
    }

    span {
      color: var(--gp-text-muted);
      font-size: 10px;
    }
  }

  &__battery {
    width: 92px;
    margin-left: auto;

    span {
      color: var(--gp-text-muted);
      font-size: 9.5px;
    }

    :deep(.el-progress) {
      margin-top: 3px;
    }
  }

  &__status {
    padding: 2px 6px;
    color: #15803d;
    font-size: 9.5px;
    background: #f0fdf4;
    border-radius: 4px;
  }
}

.inline-empty {
  padding: 14px;
  color: var(--gp-text-muted);
  font-size: 11.5px;
  text-align: center;
  background: #fafcfc;
  border: 1px dashed var(--gp-border);
  border-radius: 9px;
}

.metric-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 8px;
}

.metric-tile {
  padding: 10px 11px;
  background: #f8fafc;
  border: 1px solid #eef3f7;
  border-radius: 9px;

  span {
    display: block;
    color: var(--gp-text-muted);
    font-size: 9.5px;
  }

  b {
    display: block;
    margin-top: 2px;
    color: var(--gp-text);
    font-size: 18px;
    font-weight: 650;
    line-height: 1.3;
    letter-spacing: -0.02em;
    font-variant-numeric: tabular-nums;

    small {
      margin-left: 2px;
      color: var(--gp-text-muted);
      font-size: 8.5px;
      font-weight: 400;
    }
  }

  em {
    display: block;
    color: #b0bdcb;
    font-size: 8.5px;
    font-style: normal;
  }

  &--primary {
    background: linear-gradient(160deg, #eefaf8, #f7fdfc);
    border-color: #d8efeb;

    b {
      color: var(--gp-primary-dark);
    }
  }
}

.tir-block {
  margin-top: 12px;
}

.tir-track {
  display: flex;
  height: 8px;
  overflow: hidden;
  background: #f1f5f9;
  border-radius: 999px;

  span {
    height: 100%;
  }

  &__low {
    background: #3b82f6;
  }

  &__in {
    background: #12b5a5;
  }

  &__high {
    background: #f59e0b;
  }
}

.tir-legend {
  display: flex;
  gap: 14px;
  margin-top: 6px;
  color: var(--gp-text-muted);
  font-size: 9.5px;

  span {
    display: inline-flex;
    align-items: center;
    gap: 4px;
  }

  i {
    width: 6px;
    height: 6px;
    border-radius: 2px;

    &.is-low {
      background: #3b82f6;
    }

    &.is-in {
      background: #12b5a5;
    }

    &.is-high {
      background: #f59e0b;
    }
  }
}

.reading-list {
  overflow: hidden;
  border: 1px solid var(--gp-border);
  border-radius: 10px;
}

.reading-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 9px 12px;
  border-bottom: 1px solid #f2f6f8;

  &:last-child {
    border-bottom: none;
  }

  &__time {
    display: flex;
    flex-direction: column;
    min-width: 92px;
    line-height: 1.35;

    b {
      color: var(--gp-text-secondary);
      font-size: 10.5px;
      font-weight: 500;
      font-variant-numeric: tabular-nums;
    }

    span {
      color: var(--gp-text-muted);
      font-size: 9px;
    }
  }

  &__value {
    display: inline-flex;
    align-items: baseline;
    gap: 2px;
    padding: 2px 7px;
    font-size: 12px;
    font-weight: 650;
    border-radius: 5px;
    font-variant-numeric: tabular-nums;

    small {
      font-size: 8px;
      font-weight: 400;
      opacity: 0.75;
    }
  }

  &__level {
    color: var(--gp-text-secondary);
    font-size: 9.5px;
  }

  &__source {
    margin-left: auto;
    color: var(--gp-text-muted);
    font-size: 9px;
  }
}

.detail-alert {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-top: 16px;
  padding: 9px 12px;
  color: #b45309;
  font-size: 11px;
  background: #fffbeb;
  border: 1px solid #fef3c7;
  border-radius: 8px;

  button {
    margin-left: auto;
    padding: 0;
    color: #92400e;
    font-size: 11px;
    font-weight: 500;
    background: none;
    border: none;
  }
}

.detail-skeleton {
  padding-top: 18px;

  &__grid {
    display: grid;
    grid-template-columns: repeat(4, minmax(0, 1fr));
    gap: 8px;

    span {
      height: 66px;
      background: linear-gradient(90deg, #f2f5f8 25%, #fafcfc 37%, #f2f5f8 63%);
      background-size: 400% 100%;
      border-radius: 9px;
      animation: gp-shimmer 1.4s ease infinite;
    }
  }

  &__line {
    display: block;
    width: 100%;
    height: 12px;
    margin-top: 18px;
    background: linear-gradient(90deg, #f2f5f8 25%, #fafcfc 37%, #f2f5f8 63%);
    background-size: 400% 100%;
    border-radius: 4px;
    animation: gp-shimmer 1.4s ease infinite;

    &--short {
      width: 62%;
      margin-top: 10px;
    }
  }
}

@media (max-width: 720px) {
  .search-input {
    width: 100%;
  }

  .table-toolbar__left {
    flex-wrap: wrap;
    width: 100%;
  }

  .info-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .metric-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .profile-card {
    flex-wrap: wrap;
  }
}
</style>

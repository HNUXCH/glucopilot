<template>
  <div class="gp-view dashboard">
    <PageHeader
      eyebrow="Operation Overview"
      title="运营看板"
      :description="`${todayLabel} · 平台关键指标与运行态势`"
    >
      <span class="updated-at">
        <span class="updated-at__dot" />
        {{ lastUpdated ? `数据更新于 ${dayjs(lastUpdated).format('HH:mm:ss')}` : '等待数据接入' }}
      </span>
      <el-button :loading="refreshing" @click="refresh">
        <el-icon v-if="!refreshing"><Refresh /></el-icon>
        刷新数据
      </el-button>
    </PageHeader>

    <div v-if="failed" class="data-alert">
      <span class="data-alert__icon"><el-icon :size="16"><WarningFilled /></el-icon></span>
      <div class="data-alert__text">
        <b>部分数据未能加载</b>
        <span>请确认后端服务已在 127.0.0.1:8080 启动；接口恢复后点击「刷新数据」重试。</span>
      </div>
      <button type="button" class="data-alert__action" @click="refresh">重新加载</button>
    </div>

    <div class="stat-grid">
      <StatCard
        label="总患者数"
        :value="overview?.patientTotal ?? null"
        suffix="人"
        :icon="User"
        tone="primary"
        :trend-text="patientDeltaText"
        :trend-tone="deltaTone(patientDelta)"
        :hint="`今日新增 ${overview?.patientNewToday ?? 0} 人`"
        :spark="patientSpark"
        :loading="loading"
      />

      <StatCard
        label="在线设备"
        :value="overview?.deviceOnline ?? null"
        suffix="台"
        :icon="Monitor"
        tone="info"
        :ring="deviceRing"
        :hint="`共 ${overview?.deviceTotal ?? 0} 台设备`"
        :trend-text="`${formatPercent(deviceOnlineRate, 0)} 在线率`"
        trend-tone="flat"
        :loading="loading"
      />

      <StatCard
        label="今日血糖记录"
        :value="overview?.readingToday ?? null"
        suffix="条"
        :icon="DataLine"
        tone="success"
        :trend-text="readingDeltaText"
        :trend-tone="deltaTone(readingDelta)"
        :hint="`异常占比 ${formatPercent(overview?.abnormalRate ?? 0)}`"
        :spark="readingSpark"
        :loading="loading"
      />

      <StatCard
        label="待审核帖子"
        :value="overview?.postPending ?? null"
        suffix="篇"
        :icon="ChatLineSquare"
        tone="warning"
        trend-text="等待人工复核"
        trend-tone="flat"
        hint="AI 初审已完成"
        :loading="loading"
      >
        <template #visual>
          <div class="queue-visual">
            <div class="queue-visual__bars">
              <span
                v-for="index in 5"
                :key="index"
                :class="{ 'is-filled': index <= Math.min(5, overview?.postPending ?? 0) }"
              />
            </div>
            <small>{{ (overview?.postPending ?? 0) > 0 ? '审核积压' : '队列已清空' }}</small>
          </div>
        </template>
      </StatCard>
    </div>

    <div class="dashboard__row dashboard__row--main">
      <ChartCard
        :title="`近 ${trendDays} 天平台活跃趋势`"
        subtitle="患者新增 · 血糖记录 · AI 对话"
        :height="360"
        :loading="loading || trendLoading"
        :empty="!loading && !trendLoading && trend.length === 0"
        empty-title="暂无趋势数据"
        empty-description="趋势接口返回后将在此展示平台活跃度"
      >
        <template #extra>
          <div class="range-tabs">
            <button
              v-for="option in rangeOptions"
              :key="option"
              type="button"
              class="range-tabs__item"
              :class="{ 'is-active': trendDays === option }"
              @click="trendDays = option"
            >
              {{ option }} 天
            </button>
          </div>
        </template>
        <div ref="trendChartEl" class="chart-fill" />
      </ChartCard>

      <ChartCard
        title="血糖区间分布"
        subtitle="近 7 天全部血糖记录"
        :height="330"
        :loading="loading"
        :empty="!loading && distributionTotal === 0"
        empty-title="暂无血糖分布"
        empty-description="患者上传血糖记录后自动汇总"
      >
        <div class="donut-wrap">
          <div ref="donutChartEl" class="donut-chart" />
          <div class="donut-legend">
            <div
              v-for="item in distributionData"
              :key="item.name"
              class="donut-legend__item"
            >
              <span class="donut-legend__dot" :style="{ background: item.color }" />
              <span class="donut-legend__name">{{ item.name }}</span>
              <b>{{ formatNumber(item.value) }}</b>
              <small>{{ formatPercent(distributionTotal ? item.value / distributionTotal : 0, 0) }}</small>
            </div>
          </div>
        </div>
      </ChartCard>
    </div>

    <div class="dashboard__row dashboard__row--bottom">
      <ChartCard
        title="设备状态分布"
        subtitle="实时设备连接与故障情况"
        :height="260"
        :loading="loading"
        :empty="!loading && deviceTotal === 0"
        empty-title="暂无设备数据"
        empty-description="设备接入后将展示在线状态分布"
      >
        <div ref="deviceChartEl" class="chart-fill" />
        <template #footer>
          <div class="device-foot">
            <span>设备总数 <b>{{ formatNumber(deviceTotal) }}</b> 台</span>
            <span v-if="deviceFault > 0" class="device-foot__warn">
              故障 <b>{{ deviceFault }}</b> 台，请及时处理
            </span>
            <span v-else class="device-foot__ok">全部设备状态正常</span>
          </div>
        </template>
      </ChartCard>

      <section class="top-card">
        <header class="top-card__head">
          <div>
            <h3 class="top-card__title">异常血糖 TOP5 患者</h3>
            <p class="top-card__subtitle">近 7 天异常记录数排序，TIR 越低需优先关注</p>
          </div>
          <router-link class="top-card__link" to="/patients">患者管理 →</router-link>
        </header>

        <div class="top-card__body">
          <div v-if="loading" class="top-skeleton">
            <div v-for="row in 5" :key="row" class="top-skeleton__row">
              <span class="top-skeleton__rank" />
              <span class="top-skeleton__avatar" />
              <span class="top-skeleton__name" />
              <span class="top-skeleton__bar" />
            </div>
          </div>

          <el-table
            v-else-if="topPatients.length > 0"
            :data="topPatients"
            class="top-table"
            size="large"
            @row-click="goToPatient"
          >
            <el-table-column label="患者" min-width="190">
              <template #default="{ row, $index }">
                <div class="patient-cell">
                  <span class="rank-badge" :class="`rank-badge--${$index + 1}`">
                    {{ $index + 1 }}
                  </span>
                  <el-avatar
                    :size="30"
                    :src="(row as AbnormalPatient).avatar || undefined"
                    class="patient-cell__avatar"
                  >
                    {{ initialOf((row as AbnormalPatient).nickname) }}
                  </el-avatar>
                  <div class="patient-cell__meta">
                    <b>{{ (row as AbnormalPatient).nickname }}</b>
                    <small>ID {{ (row as AbnormalPatient).patientId }}</small>
                  </div>
                </div>
              </template>
            </el-table-column>

            <el-table-column label="异常记录" width="106" align="center">
              <template #default="{ row }">
                <span class="abnormal-pill">{{ (row as AbnormalPatient).abnormalCount }} 次</span>
              </template>
            </el-table-column>

            <el-table-column label="TIR" min-width="170">
              <template #default="{ row }">
                <div class="tir-cell">
                  <div class="tir-cell__track">
                    <span
                      :style="{
                        width: `${Math.min(100, Math.max(0, (row as AbnormalPatient).tir * 100))}%`,
                        background: tirColor((row as AbnormalPatient).tir),
                      }"
                    />
                  </div>
                  <b>{{ formatPercent((row as AbnormalPatient).tir, 0) }}</b>
                </div>
              </template>
            </el-table-column>

            <el-table-column width="56" align="right">
              <template #default>
                <span class="row-arrow">→</span>
              </template>
            </el-table-column>
          </el-table>

          <EmptyState
            v-else
            compact
            title="暂无异常患者"
            description="近 7 天没有需要优先关注的血糖异常记录"
          />
        </div>
      </section>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import dayjs from 'dayjs'
import {
  ChatLineSquare,
  DataLine,
  Monitor,
  Refresh,
  User,
  WarningFilled,
} from '@element-plus/icons-vue'
import PageHeader from '@/components/PageHeader.vue'
import StatCard from '@/components/StatCard.vue'
import ChartCard from '@/components/ChartCard.vue'
import EmptyState from '@/components/EmptyState.vue'
import {
  fetchDashboardOverview,
  fetchDashboardTrend,
  fetchDeviceStatus,
  fetchGlucoseDistribution,
  fetchTopAbnormalPatients,
} from '@/api/dashboard'
import type {
  AbnormalPatient,
  DashboardOverview,
  DashboardTrendPoint,
  DeviceStatusCount,
  GlucoseBucketCount,
} from '@/types/dashboard'
import {
  areaGradient,
  baseTooltip,
  chartColors,
  useChart,
  type ChartOption,
} from '@/utils/chart'
import {
  formatNumber,
  formatPercent,
  initialOf,
  percentOf,
} from '@/utils/format'

const router = useRouter()

const overview = ref<DashboardOverview | null>(null)
const trend = ref<DashboardTrendPoint[]>([])
const buckets = ref<GlucoseBucketCount[]>([])
const deviceStatuses = ref<DeviceStatusCount[]>([])
const topPatients = ref<AbnormalPatient[]>([])

const loading = ref(true)
const trendLoading = ref(false)
const refreshing = ref(false)
const failed = ref(false)
const lastUpdated = ref<Date | null>(null)
const trendDays = ref(30)

const rangeOptions = [7, 14, 30]

const todayLabel = computed(() => dayjs().format('M 月 D 日 dddd'))

const trendChartEl = ref<HTMLElement | null>(null)
const donutChartEl = ref<HTMLElement | null>(null)
const deviceChartEl = ref<HTMLElement | null>(null)

async function loadAll(showSkeleton = false): Promise<void> {
  if (showSkeleton) loading.value = true
  const results = await Promise.allSettled([
    fetchDashboardOverview(),
    fetchDashboardTrend(trendDays.value),
    fetchGlucoseDistribution(7),
    fetchDeviceStatus(),
    fetchTopAbnormalPatients(5),
  ])

  const [overviewResult, trendResult, bucketResult, deviceResult, patientResult] = results

  overview.value = overviewResult.status === 'fulfilled' ? overviewResult.value : null
  trend.value = trendResult.status === 'fulfilled' ? (trendResult.value ?? []) : []
  buckets.value = bucketResult.status === 'fulfilled' ? (bucketResult.value ?? []) : []
  deviceStatuses.value = deviceResult.status === 'fulfilled' ? (deviceResult.value ?? []) : []
  topPatients.value = patientResult.status === 'fulfilled' ? (patientResult.value ?? []) : []

  failed.value = results.some((result) => result.status === 'rejected')
  lastUpdated.value = new Date()
  loading.value = false
}

async function refresh(): Promise<void> {
  if (refreshing.value) return
  refreshing.value = true
  try {
    await loadAll(false)
  } finally {
    refreshing.value = false
  }
}

async function loadTrend(): Promise<void> {
  trendLoading.value = true
  try {
    trend.value = (await fetchDashboardTrend(trendDays.value)) ?? []
  } catch {
    trend.value = []
  } finally {
    trendLoading.value = false
  }
}

watch(trendDays, () => {
  void loadTrend()
})

onMounted(() => {
  void loadAll(true)
})

// ---------------- 指标计算 ----------------
const patientSpark = computed(() => trend.value.slice(-14).map((point) => point.patients ?? 0))
const readingSpark = computed(() => trend.value.slice(-14).map((point) => point.readings ?? 0))

const patientDelta = computed(() => calculateDelta('patients'))
const readingDelta = computed(() => calculateDelta('readings'))

function calculateDelta(field: 'patients' | 'readings'): number | null {
  const points = trend.value
  if (points.length < 2) return null
  const last = points[points.length - 1]?.[field] ?? 0
  const previous = points[points.length - 2]?.[field] ?? 0
  if (!previous) return null
  return ((last - previous) / previous) * 100
}

function deltaTone(delta: number | null): 'up' | 'down' | 'flat' {
  if (delta == null || Math.abs(delta) < 0.05) return 'flat'
  return delta > 0 ? 'up' : 'down'
}

const patientDeltaText = computed(() => {
  if (patientDelta.value == null) return '累计管理患者'
  const sign = patientDelta.value > 0 ? '+' : ''
  return `${sign}${patientDelta.value.toFixed(1)}% 较昨日`
})

const readingDeltaText = computed(() => {
  if (readingDelta.value == null) return ''
  const sign = readingDelta.value > 0 ? '+' : ''
  return `${sign}${readingDelta.value.toFixed(1)}% 较昨日`
})

const deviceOnlineRate = computed(() => {
  const total = overview.value?.deviceTotal ?? 0
  if (!total) return 0
  return percentOf(overview.value?.deviceOnline ?? 0, total) / 100
})

const deviceRing = computed(() => ({
  percent: deviceOnlineRate.value * 100,
  label: '设备在线率',
}))

// ---------------- 血糖分布 ----------------
function findBucket(kind: 'low' | 'range' | 'high'): number {
  const item = buckets.value.find((bucket) => {
    const label = (bucket.bucket ?? '').replace(/\s/g, '')
    if (kind === 'low') return label.startsWith('<')
    if (kind === 'high') return label.startsWith('>')
    return !label.startsWith('<') && !label.startsWith('>')
  })
  return item?.count ?? 0
}

const distributionData = computed(() => [
  { name: '低血糖 < 3.9', value: findBucket('low'), color: chartColors.info },
  { name: '达标 3.9 – 10.0', value: findBucket('range'), color: chartColors.primary },
  { name: '高血糖 > 10.0', value: findBucket('high'), color: chartColors.warning },
])

const distributionTotal = computed(() =>
  distributionData.value.reduce((sum, item) => sum + item.value, 0),
)

const tirAverage = computed(() => {
  if (overview.value?.tirAvg != null) return overview.value.tirAvg
  if (!distributionTotal.value) return 0
  return findBucket('range') / distributionTotal.value
})

// ---------------- 设备状态 ----------------
const deviceRows = computed(() => {
  const map = new Map(deviceStatuses.value.map((item) => [item.status, item.count]))
  const online = map.get('ONLINE') ?? overview.value?.deviceOnline ?? 0
  const fault = map.get('FAULT') ?? overview.value?.deviceFault ?? 0
  const unbound = map.get('UNBOUND') ?? 0
  const total = overview.value?.deviceTotal ?? 0
  const offline =
    map.get('OFFLINE') ?? Math.max(0, total - online - fault - unbound)

  return [
    { label: '在线', value: online, color: chartColors.primary },
    { label: '离线', value: offline, color: '#94A3B8' },
    { label: '故障', value: fault, color: chartColors.danger },
    { label: '未绑定', value: unbound, color: chartColors.warning },
  ]
})

const deviceTotal = computed(() => deviceRows.value.reduce((sum, item) => sum + item.value, 0))
const deviceFault = computed(() => deviceRows.value.find((item) => item.label === '故障')?.value ?? 0)

// ---------------- 图表配置 ----------------
function buildLineSeries(name: string, data: number[], color: string) {
  return {
    name,
    type: 'line',
    data,
    smooth: 0.35,
    showSymbol: false,
    symbol: 'circle',
    symbolSize: 7,
    lineStyle: { width: 2.2, color },
    itemStyle: { color },
    areaStyle: { color: areaGradient(color) },
    emphasis: { focus: 'series' },
  }
}

const trendOption = computed<ChartOption>(() => ({
  color: [chartColors.primary, chartColors.info, chartColors.warning],
  grid: { left: 8, right: 18, top: 46, bottom: 4, containLabel: true },
  legend: {
    top: 4,
    right: 4,
    itemWidth: 8,
    itemHeight: 8,
    icon: 'roundRect',
    itemGap: 18,
    textStyle: { color: '#5E6D82', fontSize: 11 },
  },
  tooltip: baseTooltip({
    formatter: (params: unknown) => {
      const list = Array.isArray(params)
        ? (params as Array<{ axisValue: string; seriesName: string; value: number; color: string }>)
        : []
      if (list.length === 0) return ''
      const date = dayjs(list[0].axisValue).format('M 月 D 日')
      const rows = list
        .map(
          (item) =>
            `<div style="display:flex;align-items:center;gap:8px;margin-top:6px;min-width:150px">
              <span style="width:7px;height:7px;border-radius:2px;background:${item.color}"></span>
              <span style="color:#5E6D82">${item.seriesName}</span>
              <b style="margin-left:auto;color:#1F2D3D;font-variant-numeric:tabular-nums">${formatNumber(Number(item.value))}</b>
            </div>`,
        )
        .join('')
      return `<div style="color:#94A3B8;font-size:11px;margin-bottom:2px">${date}</div>${rows}`
    },
  }),
  xAxis: {
    type: 'category',
    boundaryGap: false,
    data: trend.value.map((point) => point.date),
    axisLine: { show: false },
    axisTick: { show: false },
    axisLabel: {
      color: '#94A3B8',
      fontSize: 10.5,
      hideOverlap: true,
      formatter: (value: string) => dayjs(value).format('MM/DD'),
    },
  },
  yAxis: {
    type: 'value',
    splitLine: { lineStyle: { color: '#EEF2F6' } },
    axisLabel: { color: '#94A3B8', fontSize: 10.5 },
  },
  series: [
    buildLineSeries('患者新增', trend.value.map((point) => point.patients ?? 0), chartColors.primary),
    buildLineSeries('血糖记录', trend.value.map((point) => point.readings ?? 0), chartColors.info),
    buildLineSeries('AI 对话', trend.value.map((point) => point.aiChats ?? 0), chartColors.warning),
  ],
}))

const donutOption = computed<ChartOption>(() => ({
  tooltip: baseTooltip({
    trigger: 'item',
    formatter: '{b}<br/><b>{c}</b> 条（{d}%）',
  }),
  title: {
    text: distributionTotal.value ? formatPercent(tirAverage.value, 0) : '—',
    subtext: '平均 TIR',
    left: 'center',
    top: '34%',
    textAlign: 'center',
    textStyle: {
      color: '#1F2D3D',
      fontSize: 26,
      fontWeight: 700,
      fontFamily: 'inherit',
    },
    subtextStyle: {
      color: '#94A3B8',
      fontSize: 11,
      fontWeight: 400,
    },
  },
  series: [
    {
      name: '血糖区间',
      type: 'pie',
      radius: ['60%', '80%'],
      center: ['50%', '46%'],
      avoidLabelOverlap: true,
      itemStyle: {
        borderColor: '#fff',
        borderWidth: 3,
        borderRadius: 7,
      },
      label: { show: false },
      labelLine: { show: false },
      emphasis: { scale: true, scaleSize: 5 },
      data: distributionData.value.map((item) => ({
        value: item.value,
        name: item.name,
        itemStyle: { color: item.color },
      })),
    },
  ],
}))

const deviceOption = computed<ChartOption>(() => {
  const max = Math.max(...deviceRows.value.map((item) => item.value), 1)
  return {
    grid: { left: 6, right: 44, top: 8, bottom: 2, containLabel: true },
    tooltip: baseTooltip({ trigger: 'item', formatter: '{b}：{c} 台' }),
    xAxis: { type: 'value', show: false, max: Math.ceil(max * 1.22) },
    yAxis: {
      type: 'category',
      inverse: true,
      data: deviceRows.value.map((item) => item.label),
      axisLine: { show: false },
      axisTick: { show: false },
      axisLabel: { color: '#5E6D82', fontSize: 12 },
    },
    series: [
      {
        type: 'bar',
        barWidth: 10,
        showBackground: true,
        backgroundStyle: { color: '#F1F5F9', borderRadius: 6 },
        label: {
          show: true,
          position: 'right',
          color: '#5E6D82',
          fontSize: 11,
          fontWeight: 600,
          formatter: '{c}',
        },
        data: deviceRows.value.map((item) => ({
          value: item.value,
          itemStyle: { color: item.color, borderRadius: 6 },
        })),
      },
    ],
  }
})

useChart(trendChartEl, trendOption)
useChart(donutChartEl, donutOption)
useChart(deviceChartEl, deviceOption)

function tirColor(tir: number): string {
  if (tir >= 0.7) return chartColors.primary
  if (tir >= 0.5) return chartColors.warning
  return chartColors.danger
}

function goToPatient(row: AbnormalPatient): void {
  void router.push({ path: '/patients', query: { keyword: row.nickname } })
}
</script>

<style scoped lang="scss">
.dashboard {
  gap: 16px;
}

.updated-at {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  margin-right: 4px;
  color: var(--gp-text-muted);
  font-size: 11px;
  font-variant-numeric: tabular-nums;

  &__dot {
    width: 5px;
    height: 5px;
    background: var(--gp-success);
    border-radius: 50%;
    box-shadow: 0 0 0 3px rgba(34, 197, 94, 0.12);
  }
}

.data-alert {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 11px 16px;
  background: #fffbf1;
  border: 1px solid #fbe7b4;
  border-radius: 11px;
  animation: gp-fade-up 0.3s var(--gp-ease) both;

  &__icon {
    display: grid;
    flex-shrink: 0;
    width: 28px;
    height: 28px;
    color: #b45309;
    background: #fef3c7;
    border-radius: 8px;
    place-items: center;
  }

  &__text {
    display: flex;
    flex-direction: column;
    min-width: 0;
    line-height: 1.5;

    b {
      color: #92400e;
      font-size: 12.5px;
      font-weight: 600;
    }

    span {
      color: #b45309;
      font-size: 11.5px;
    }
  }

  &__action {
    margin-left: auto;
    padding: 5px 10px;
    color: #92400e;
    font-size: 11.5px;
    font-weight: 500;
    background: #fff;
    border: 1px solid #fbe7b4;
    border-radius: 6px;
    transition: background-color 0.18s var(--gp-ease);

    &:hover {
      background: #fef3c7;
    }
  }
}

.stat-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 16px;
}

.dashboard__row {
  display: grid;
  gap: 16px;

  &--main {
    grid-template-columns: minmax(0, 1.72fr) minmax(0, 1fr);
  }

  &--bottom {
    grid-template-columns: minmax(0, 1fr) minmax(0, 1.55fr);
    align-items: stretch;
  }
}

.chart-fill {
  width: 100%;
  height: 100%;
  min-height: 0;
}

.range-tabs {
  display: inline-flex;
  padding: 2px;
  background: #f4f7fa;
  border-radius: 7px;

  &__item {
    padding: 3px 9px;
    color: var(--gp-text-muted);
    font-size: 10.5px;
    font-weight: 500;
    background: transparent;
    border: none;
    border-radius: 5px;
    transition: all 0.18s var(--gp-ease);

    &:hover {
      color: var(--gp-text-secondary);
    }

    &.is-active {
      color: var(--gp-text);
      background: #fff;
      box-shadow: 0 1px 4px rgba(16, 40, 60, 0.1);
    }
  }
}

.queue-visual {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 5px;

  &__bars {
    display: flex;
    align-items: flex-end;
    gap: 3px;
    height: 22px;
  }

  span {
    display: block;
    width: 7px;
    height: 9px;
    background: #f1f5f9;
    border-radius: 2px;

    &:nth-child(2) {
      height: 13px;
    }

    &:nth-child(3) {
      height: 17px;
    }

    &:nth-child(4) {
      height: 21px;
    }

    &:nth-child(5) {
      height: 25px;
    }

    &.is-filled {
      background: linear-gradient(180deg, #fbbf24, #f59e0b);
    }
  }

  small {
    color: var(--gp-text-muted);
    font-size: 9.5px;
    letter-spacing: 0.02em;
  }
}

.donut-wrap {
  display: flex;
  flex-direction: column;
  width: 100%;
  height: 100%;
  padding: 0 6px 2px;
}

.donut-chart {
  flex: 1;
  min-height: 0;
  width: 100%;
}

.donut-legend {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 4px 12px 2px;

  &__item {
    display: flex;
    align-items: center;
    gap: 7px;
    font-size: 11.5px;
    line-height: 1.4;

    b {
      margin-left: auto;
      color: var(--gp-text);
      font-weight: 600;
      font-variant-numeric: tabular-nums;
    }

    small {
      width: 34px;
      color: var(--gp-text-muted);
      font-size: 10px;
      text-align: right;
      font-variant-numeric: tabular-nums;
    }
  }

  &__dot {
    width: 7px;
    height: 7px;
    flex-shrink: 0;
    border-radius: 2px;
  }

  &__name {
    color: var(--gp-text-secondary);
  }
}

.device-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 9px 4px 0;
  color: var(--gp-text-muted);
  font-size: 11px;
  border-top: 1px dashed var(--gp-border);

  b {
    color: var(--gp-text);
    font-weight: 600;
    font-variant-numeric: tabular-nums;
  }

  &__warn {
    color: #b45309;

    b {
      color: var(--gp-danger);
    }
  }

  &__ok {
    color: var(--gp-success);
  }
}

.top-card {
  display: flex;
  flex-direction: column;
  min-width: 0;
  overflow: hidden;
  background: var(--gp-card);
  border: 1px solid var(--gp-border);
  border-radius: var(--gp-radius-card);
  box-shadow: var(--gp-shadow-card);

  &__head {
    display: flex;
    align-items: flex-start;
    justify-content: space-between;
    gap: 12px;
    padding: 18px 20px 8px;
  }

  &__title {
    color: var(--gp-text);
    font-size: 14.5px;
    font-weight: 600;
    line-height: 1.4;
  }

  &__subtitle {
    margin-top: 3px;
    color: var(--gp-text-muted);
    font-size: 12px;
  }

  &__link {
    flex-shrink: 0;
    padding-top: 2px;
    color: var(--gp-primary-dark);
    font-size: 11.5px;
    font-weight: 500;
    transition: color 0.18s var(--gp-ease);

    &:hover {
      color: var(--gp-primary);
    }
  }

  &__body {
    flex: 1;
    min-height: 0;
    padding: 0 8px 10px;
  }
}

.top-table {
  --el-table-border-color: transparent;

  :deep(.el-table__row) {
    cursor: pointer;
  }

  :deep(th.el-table__cell) {
    background: transparent;
    border-bottom: 1px solid #f1f5f8;
    font-size: 10.5px;
    letter-spacing: 0.04em;
    color: var(--gp-text-muted);
  }

  :deep(td.el-table__cell) {
    padding: 9px 0;
    border-bottom-color: #f4f8f9;
  }

  :deep(.el-table__row:last-child td.el-table__cell) {
    border-bottom-color: transparent;
  }
}

.patient-cell {
  display: flex;
  align-items: center;
  gap: 8px;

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
    line-height: 1.3;

    b {
      overflow: hidden;
      color: var(--gp-text);
      font-size: 12px;
      font-weight: 500;
      text-overflow: ellipsis;
      white-space: nowrap;
    }

    small {
      color: var(--gp-text-muted);
      font-size: 9.5px;
    }
  }
}

.rank-badge {
  display: grid;
  width: 17px;
  height: 17px;
  flex-shrink: 0;
  color: var(--gp-text-muted);
  font-size: 9.5px;
  font-weight: 700;
  background: #f4f7fa;
  border-radius: 5px;
  place-items: center;

  &--1 {
    color: #92400e;
    background: linear-gradient(135deg, #fde68a, #fbbf24);
  }

  &--2 {
    color: #475569;
    background: linear-gradient(135deg, #e2e8f0, #cbd5e1);
  }

  &--3 {
    color: #9a3412;
    background: linear-gradient(135deg, #fed7aa, #fdba74);
  }
}

.abnormal-pill {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 44px;
  height: 22px;
  padding: 0 8px;
  color: #b91c1c;
  font-size: 10.5px;
  font-weight: 600;
  background: #fef2f2;
  border-radius: 999px;
  font-variant-numeric: tabular-nums;
}

.tir-cell {
  display: flex;
  align-items: center;
  gap: 8px;

  &__track {
    width: 78px;
    height: 5px;
    overflow: hidden;
    background: #eef2f6;
    border-radius: 999px;

    span {
      display: block;
      height: 100%;
      border-radius: 999px;
      transition: width 0.5s var(--gp-ease);
    }
  }

  b {
    color: var(--gp-text-secondary);
    font-size: 10.5px;
    font-weight: 600;
    font-variant-numeric: tabular-nums;
  }
}

.row-arrow {
  color: #cbd5e1;
  font-size: 12px;
}

.top-skeleton {
  padding: 8px 12px 4px;

  &__row {
    display: flex;
    align-items: center;
    gap: 10px;
    height: 44px;
    border-bottom: 1px solid #f4f8f9;

    &:last-child {
      border-bottom: none;
    }

    span {
      display: block;
      height: 9px;
      background: linear-gradient(90deg, #f2f5f8 25%, #f8fafc 37%, #f2f5f8 63%);
      background-size: 400% 100%;
      border-radius: 4px;
      animation: gp-shimmer 1.4s ease infinite;
    }
  }

  &__rank {
    width: 17px;
    height: 17px !important;
    border-radius: 5px !important;
  }

  &__avatar {
    width: 30px;
    height: 30px !important;
    border-radius: 50% !important;
  }

  &__name {
    width: 82px;
  }

  &__bar {
    width: 120px;
    margin-left: auto;
    margin-right: 12px;
  }
}

@media (max-width: 1280px) {
  .stat-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .dashboard__row {
    &--main,
    &--bottom {
      grid-template-columns: minmax(0, 1fr);
    }
  }
}

@media (max-width: 680px) {
  .stat-grid {
    grid-template-columns: minmax(0, 1fr);
  }

  .data-alert {
    align-items: flex-start;
    flex-wrap: wrap;

    &__action {
      margin-left: 40px;
    }
  }

  .updated-at {
    display: none;
  }
}
</style>

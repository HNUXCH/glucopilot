<template>
  <div class="gp-view glucose-view">
    <PageHeader
      eyebrow="Glucose Analytics"
      title="血糖分析"
      :description="pageDescription"
    >
      <div class="range-switch">
        <button
          v-for="option in rangeOptions"
          :key="option"
          type="button"
          class="range-switch__item"
          :class="{ 'is-active': rangeDays === option }"
          @click="rangeDays = option"
        >
          {{ option }} 天
        </button>
      </div>
      <el-button :loading="loading" @click="load">
        <el-icon v-if="!loading"><Refresh /></el-icon>
        刷新
      </el-button>
    </PageHeader>

    <div v-if="failed" class="data-alert">
      <span class="data-alert__icon"><el-icon :size="16"><WarningFilled /></el-icon></span>
      <div class="data-alert__text">
        <b>部分血糖数据未能加载</b>
        <span>请确认后端服务已启动，或稍后重试；已成功加载的图表仍可查看。</span>
      </div>
      <button type="button" class="data-alert__action" @click="load">重新加载</button>
    </div>

    <div class="stat-grid">
      <StatCard
        label="平均血糖"
        :value="summary?.avg ?? null"
        suffix="mmol/L"
        :precision="1"
        :icon="DataLine"
        tone="primary"
        :hint="`标准差 ${formatGlucose(summary?.sd)} mmol/L`"
        :trend-text="summary ? `范围 ${formatGlucose(summary.min)} – ${formatGlucose(summary.max)}` : ''"
        trend-tone="flat"
        :loading="loading"
      />
      <StatCard
        label="TIR 达标率"
        :value="summary ? summary.tir * 100 : null"
        suffix="%"
        :precision="1"
        :icon="Aim"
        tone="success"
        :hint="`目标区间 3.9 – 10.0 mmol/L`"
        :trend-text="summary ? `综合评分 ${summary.score}` : ''"
        trend-tone="flat"
        :loading="loading"
      />
      <StatCard
        label="GMI 估算"
        :value="summary?.gmi ?? null"
        suffix="%"
        :precision="1"
        :icon="TrendCharts"
        tone="info"
        :hint="summary ? SCORE_LEVEL_LABEL[summary.scoreLevel] ?? '血糖管理评估' : '估算糖化血红蛋白'"
        trend-text="葡萄糖管理指标"
        trend-tone="flat"
        :loading="loading"
      />
      <StatCard
        label="血糖变异系数 CV"
        :value="summary ? summary.cv * 100 : null"
        suffix="%"
        :precision="1"
        :icon="Odometer"
        tone="warning"
        :hint="summary ? `SD ${formatGlucose(summary.sd)} mmol/L` : 'CV < 36% 视为稳定'"
        trend-text="越低越平稳"
        trend-tone="flat"
        :loading="loading"
      />
    </div>

    <section class="tir-card gp-card">
      <div v-if="loading" class="tir-skeleton">
        <span class="tir-skeleton__title" />
        <span class="tir-skeleton__bar" />
      </div>

      <template v-else-if="summary">
        <header class="tir-card__head">
          <div>
            <h3>目标范围内时间 TIR</h3>
            <p>低于 3.9 / 3.9 – 10.0 / 高于 10.0 mmol/L 的时间占比</p>
          </div>
          <div class="tir-card__metric">
            <b>{{ formatPercent(summary.tir) }}</b>
            <span>平均 TIR · {{ summary.count }} 条记录</span>
          </div>
        </header>

        <div class="tir-bar">
          <span
            class="tir-bar__seg tir-bar__seg--low"
            :style="{ width: `${summary.tbr * 100}%` }"
          >
            <em v-if="summary.tbr >= 0.08">低 {{ formatPercent(summary.tbr, 0) }}</em>
          </span>
          <span
            class="tir-bar__seg tir-bar__seg--in"
            :style="{ width: `${summary.tir * 100}%` }"
          >
            <em v-if="summary.tir >= 0.12">达标 {{ formatPercent(summary.tir, 0) }}</em>
          </span>
          <span
            class="tir-bar__seg tir-bar__seg--high"
            :style="{ width: `${summary.tar * 100}%` }"
          >
            <em v-if="summary.tar >= 0.08">高 {{ formatPercent(summary.tar, 0) }}</em>
          </span>
        </div>

        <div class="tir-legend">
          <span><i class="is-low" />低血糖 TBR <b>{{ formatPercent(summary.tbr) }}</b></span>
          <span><i class="is-in" />达标 TIR <b>{{ formatPercent(summary.tir) }}</b></span>
          <span><i class="is-high" />高血糖 TAR <b>{{ formatPercent(summary.tar) }}</b></span>
          <span class="tir-legend__note">目标 TIR ≥ 70%</span>
        </div>
      </template>

      <EmptyState
        v-else
        compact
        title="暂无 TIR 数据"
        description="患者记录血糖后自动计算目标范围内时间"
      />
    </section>

    <div class="chart-row">
      <ChartCard
        title="24 小时血糖分布"
        subtitle="按小时聚合的平均血糖，浅绿色区域为目标区间"
        :height="330"
        :loading="loading"
        :empty="!loading && hourly.length === 0"
        empty-title="暂无小时分布"
      >
        <div ref="hourlyChartEl" class="chart-fill" />
      </ChartCard>

      <ChartCard
        title="各时段平均血糖"
        subtitle="空腹、餐后 2h、睡前等场景对比"
        :height="330"
        :loading="loading"
        :empty="!loading && periods.length === 0"
        empty-title="暂无时段数据"
      >
        <div ref="periodChartEl" class="chart-fill" />
      </ChartCard>
    </div>

    <ChartCard
      title="血糖热力图"
      subtitle="星期 × 小时记录密度，颜色越深代表记录越集中"
      :height="340"
      :loading="loading"
      :empty="!loading && heatmapData.length === 0"
      empty-title="暂无热力图数据"
      empty-description="需要同时具备日趋势与小时分布数据"
    >
      <div ref="heatmapChartEl" class="chart-fill" />
    </ChartCard>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import dayjs from 'dayjs'
import {
  Aim,
  DataLine,
  Odometer,
  Refresh,
  TrendCharts,
  WarningFilled,
} from '@element-plus/icons-vue'
import PageHeader from '@/components/PageHeader.vue'
import StatCard from '@/components/StatCard.vue'
import ChartCard from '@/components/ChartCard.vue'
import EmptyState from '@/components/EmptyState.vue'
import {
  fetchGlucoseSummary,
  fetchGlucoseTrend,
  fetchHourlyDistribution,
  fetchPeriodDistribution,
} from '@/api/glucose'
import type {
  GlucoseSummary,
  GlucoseTrendPoint,
  HourlyDistribution,
  PeriodDistribution,
} from '@/types/glucose'
import {
  areaGradient,
  baseTooltip,
  chartColors,
  useChart,
  type ChartOption,
} from '@/utils/chart'
import {
  formatGlucose,
  formatNumber,
  formatPercent,
  GLUCOSE_PERIOD_LABEL,
  glucosePeriodLabel,
  SCORE_LEVEL_LABEL,
} from '@/utils/format'

const rangeDays = ref(30)
const rangeOptions = [7, 14, 30, 90]

const summary = ref<GlucoseSummary | null>(null)
const trend = ref<GlucoseTrendPoint[]>([])
const hourly = ref<HourlyDistribution[]>([])
const periods = ref<PeriodDistribution[]>([])

const loading = ref(true)
const failed = ref(false)
const lastUpdated = ref<Date | null>(null)

const hourlyChartEl = ref<HTMLElement | null>(null)
const periodChartEl = ref<HTMLElement | null>(null)
const heatmapChartEl = ref<HTMLElement | null>(null)

const pageDescription = computed(() => {
  if (loading.value) return '正在加载血糖数据…'
  const count = summary.value?.count ?? 0
  const updated = lastUpdated.value ? ` · 更新于 ${dayjs(lastUpdated.value).format('HH:mm')}` : ''
  return `统计周期：近 ${rangeDays.value} 天 · 覆盖 ${formatNumber(count)} 条血糖记录${updated}`
})

async function load(): Promise<void> {
  loading.value = true
  failed.value = false
  const results = await Promise.allSettled([
    fetchGlucoseSummary(rangeDays.value),
    fetchHourlyDistribution(rangeDays.value),
    fetchPeriodDistribution(rangeDays.value),
    fetchGlucoseTrend(rangeDays.value),
  ])

  const [summaryResult, hourlyResult, periodResult, trendResult] = results
  summary.value = summaryResult.status === 'fulfilled' ? summaryResult.value : null
  hourly.value = hourlyResult.status === 'fulfilled' ? (hourlyResult.value ?? []) : []
  periods.value = periodResult.status === 'fulfilled' ? (periodResult.value ?? []) : []
  trend.value = trendResult.status === 'fulfilled' ? (trendResult.value ?? []) : []
  failed.value = results.some((result) => result.status === 'rejected')
  lastUpdated.value = new Date()
  loading.value = false
}

watch(rangeDays, () => {
  void load()
})

onMounted(() => {
  void load()
})

// ---------------- 小时分布 ----------------
const hourlyMap = computed(() => {
  const map = new Map<number, HourlyDistribution>()
  hourly.value.forEach((item) => map.set(item.hour, item))
  return map
})

const hourlyValues = computed(() =>
  Array.from({ length: 24 }, (_, hour) => hourlyMap.value.get(hour)?.avg ?? null),
)

const hourlyYMax = computed(() => {
  const values = hourly.value.map((item) => item.avg).filter((value) => Number.isFinite(value))
  return Math.max(14, Math.ceil(Math.max(...values, 10) + 1))
})

const hourlyOption = computed<ChartOption>(() => ({
  grid: { left: 8, right: 18, top: 18, bottom: 4, containLabel: true },
  tooltip: baseTooltip({
    formatter: (params: unknown) => {
      const list = Array.isArray(params)
        ? (params as Array<{ dataIndex: number; value: number | null; marker: string }>)
        : []
      const first = list[0]
      if (!first || first.value == null) return '该时段暂无记录'
      const hour = Number(first.dataIndex)
      const record = hourlyMap.value.get(hour)
      return `<div style="color:#94A3B8;font-size:11px;margin-bottom:4px">${String(hour).padStart(2, '0')}:00 – ${String(hour + 1).padStart(2, '0')}:00</div>
        <div style="display:flex;align-items:center;gap:8px">
          ${first.marker}<span style="color:#5E6D82">平均血糖</span>
          <b style="margin-left:auto;color:#1F2D3D">${formatGlucose(Number(first.value))} mmol/L</b>
        </div>
        <div style="color:#94A3B8;font-size:10.5px;margin-top:4px">记录 ${formatNumber(record?.count ?? 0)} 条 · 偏高率 ${formatPercent(record?.highRate ?? 0)}</div>`
    },
  }),
  xAxis: {
    type: 'category',
    boundaryGap: false,
    data: Array.from({ length: 24 }, (_, hour) => String(hour)),
    axisLine: { show: false },
    axisTick: { show: false },
    axisLabel: {
      color: '#94A3B8',
      fontSize: 10,
      interval: 2,
      formatter: (value: string) => `${value}:00`,
    },
  },
  yAxis: {
    type: 'value',
    min: 0,
    max: hourlyYMax.value,
    splitLine: { lineStyle: { color: '#EEF2F6' } },
    axisLabel: { color: '#94A3B8', fontSize: 10 },
  },
  series: [
    {
      name: '平均血糖',
      type: 'line',
      data: hourlyValues.value,
      smooth: 0.38,
      connectNulls: false,
      showSymbol: true,
      symbol: 'circle',
      symbolSize: 4.5,
      lineStyle: { width: 2.4, color: chartColors.primary },
      itemStyle: { color: chartColors.primary, borderColor: '#fff', borderWidth: 1.5 },
      areaStyle: { color: areaGradient(chartColors.primary, 0.24, 0.01) },
      markArea: {
        silent: true,
        itemStyle: { color: 'rgba(18, 181, 165, 0.06)' },
        data: [[{ yAxis: 3.9 }, { yAxis: 10 }]],
      },
      markLine: {
        silent: true,
        symbol: 'none',
        lineStyle: { color: 'rgba(18, 181, 165, 0.42)', type: 'dashed', width: 1 },
        label: { show: false },
        data: [{ yAxis: 3.9 }, { yAxis: 10 }],
      },
    },
  ],
}))

// ---------------- 时段均值 ----------------
const periodOrder = Object.keys(GLUCOSE_PERIOD_LABEL)

const sortedPeriods = computed(() =>
  [...periods.value].sort(
    (a, b) => periodOrder.indexOf(a.period) - periodOrder.indexOf(b.period),
  ),
)

function barColor(avg: number): string {
  if (avg < 3.9) return chartColors.info
  if (avg > 10) return chartColors.warning
  return chartColors.primary
}

const periodOption = computed<ChartOption>(() => ({
  grid: { left: 8, right: 12, top: 28, bottom: 4, containLabel: true },
  tooltip: baseTooltip({
    trigger: 'item',
    formatter: (params: unknown) => {
      const item = params as { dataIndex: number; name: string; value: number; marker: string }
      const record = sortedPeriods.value[item.dataIndex]
      return `${item.marker}${item.name}<br/>
        <span style="color:#5E6D82">平均血糖</span>
        <b style="margin-left:6px">${formatGlucose(Number(item.value))} mmol/L</b><br/>
        <span style="color:#94A3B8;font-size:10.5px">记录 ${formatNumber(record?.count ?? 0)} 条 · 达标率 ${formatPercent(record?.inRangeRate ?? 0)}</span>`
    },
  }),
  xAxis: {
    type: 'category',
    data: sortedPeriods.value.map((item) =>
      glucosePeriodLabel(item.period).replace(' 2h', ''),
    ),
    axisLine: { show: false },
    axisTick: { show: false },
    axisLabel: { color: '#94A3B8', fontSize: 10, interval: 0 },
  },
  yAxis: {
    type: 'value',
    splitLine: { lineStyle: { color: '#EEF2F6' } },
    axisLabel: { color: '#94A3B8', fontSize: 10 },
  },
  series: [
    {
      name: '平均血糖',
      type: 'bar',
      barWidth: 20,
      data: sortedPeriods.value.map((item) => ({
        value: item.avg,
        itemStyle: {
          color: barColor(item.avg),
          borderRadius: [5, 5, 2, 2],
        },
      })),
      label: {
        show: true,
        position: 'top',
        color: '#5E6D82',
        fontSize: 9.5,
        formatter: '{c}',
      },
    },
  ],
}))

// ---------------- 热力图 ----------------
const dayLabels = ['周一', '周二', '周三', '周四', '周五', '周六', '周日']

const heatmapData = computed<Array<[number, number, number, number]>>(() => {
  if (hourly.value.length === 0 || trend.value.length === 0) return []

  const hourTotal = hourly.value.reduce((sum, item) => sum + (item.count ?? 0), 0)
  if (!hourTotal) return []

  const shares = new Map<number, number>()
  hourly.value.forEach((item) => shares.set(item.hour, (item.count ?? 0) / hourTotal))

  const dayTotals = new Array<number>(7).fill(0)
  trend.value.forEach((item) => {
    const weekday = (dayjs(item.date).day() + 6) % 7
    dayTotals[weekday] += item.count ?? 0
  })
  if (!dayTotals.some((value) => value > 0)) return []

  const cells: Array<[number, number, number, number]> = []
  for (let day = 0; day < 7; day += 1) {
    for (let hour = 0; hour < 24; hour += 1) {
      const count = Math.round(dayTotals[day] * (shares.get(hour) ?? 0))
      const average = hourlyMap.value.get(hour)?.avg ?? 0
      cells.push([hour, day, count, average])
    }
  }
  return cells
})

const heatmapMax = computed(() =>
  Math.max(...heatmapData.value.map((item) => item[2]), 1),
)

const heatmapOption = computed<ChartOption>(() => ({
  grid: { left: 46, right: 18, top: 8, bottom: 54 },
  tooltip: baseTooltip({
    trigger: 'item',
    formatter: (params: unknown) => {
      const item = params as { value: [number, number, number, number] }
      const [hour, day, count, average] = item.value
      return `<div style="font-size:11px;color:#94A3B8;margin-bottom:4px">${dayLabels[day]} · ${String(hour).padStart(2, '0')}:00</div>
        <div style="display:flex;align-items:center;gap:8px">
          <span style="color:#5E6D82">记录数</span>
          <b style="margin-left:auto">${formatNumber(count)} 条</b>
        </div>
        <div style="display:flex;align-items:center;gap:8px;margin-top:3px">
          <span style="color:#5E6D82">平均血糖</span>
          <b style="margin-left:auto">${formatGlucose(average)} mmol/L</b>
        </div>`
    },
  }),
  xAxis: {
    type: 'category',
    data: Array.from({ length: 24 }, (_, hour) => String(hour)),
    splitArea: { show: false },
    axisLine: { show: false },
    axisTick: { show: false },
    axisLabel: {
      color: '#94A3B8',
      fontSize: 9.5,
      interval: 2,
      formatter: (value: string) => `${value}:00`,
    },
  },
  yAxis: {
    type: 'category',
    data: dayLabels,
    splitArea: { show: false },
    axisLine: { show: false },
    axisTick: { show: false },
    axisLabel: { color: '#5E6D82', fontSize: 10 },
  },
  visualMap: {
    min: 0,
    max: heatmapMax.value,
    calculable: false,
    orient: 'horizontal',
    left: 'center',
    bottom: 8,
    itemWidth: 120,
    itemHeight: 9,
    text: ['记录多', '记录少'],
    textGap: 8,
    textStyle: { color: '#94A3B8', fontSize: 9 },
    inRange: {
      color: ['#F1FAF8', '#D7F2ED', '#A9E3DB', '#5FD0C4', '#12B5A5', '#0B7F74'],
    },
  },
  series: [
    {
      name: '血糖记录',
      type: 'heatmap',
      data: heatmapData.value,
      itemStyle: { borderColor: '#fff', borderWidth: 2, borderRadius: 3 },
      emphasis: {
        itemStyle: {
          shadowBlur: 8,
          shadowColor: 'rgba(16, 40, 60, 0.18)',
        },
      },
    },
  ],
}))

useChart(hourlyChartEl, hourlyOption)
useChart(periodChartEl, periodOption)
useChart(heatmapChartEl, heatmapOption)
</script>

<style scoped lang="scss">
.range-switch {
  display: inline-flex;
  padding: 3px;
  background: #eef3f6;
  border-radius: 8px;

  &__item {
    min-width: 46px;
    padding: 4px 9px;
    color: var(--gp-text-muted);
    font-size: 11px;
    font-weight: 500;
    background: transparent;
    border: none;
    border-radius: 6px;
    transition: all 0.18s var(--gp-ease);

    &:hover {
      color: var(--gp-text-secondary);
    }

    &.is-active {
      color: var(--gp-primary-dark);
      background: #fff;
      box-shadow: 0 2px 7px rgba(16, 40, 60, 0.09);
    }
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

.tir-card {
  padding: 18px 20px 16px;

  &__head {
    display: flex;
    align-items: flex-start;
    justify-content: space-between;
    gap: 16px;

    h3 {
      color: var(--gp-text);
      font-size: 14.5px;
      font-weight: 600;
      line-height: 1.4;
    }

    p {
      margin-top: 3px;
      color: var(--gp-text-muted);
      font-size: 11.5px;
    }
  }

  &__metric {
    display: flex;
    flex-direction: column;
    align-items: flex-end;
    flex-shrink: 0;
    line-height: 1.25;

    b {
      color: var(--gp-primary-dark);
      font-size: 26px;
      font-weight: 700;
      letter-spacing: -0.02em;
      font-variant-numeric: tabular-nums;
    }

    span {
      color: var(--gp-text-muted);
      font-size: 9.5px;
    }
  }
}

.tir-bar {
  display: flex;
  gap: 2px;
  height: 24px;
  margin-top: 14px;
  overflow: hidden;
  background: #f1f5f9;
  border-radius: 6px;

  &__seg {
    display: flex;
    align-items: center;
    justify-content: center;
    min-width: 0;
    overflow: hidden;
    transition: width 0.5s var(--gp-ease);

    em {
      padding: 0 6px;
      color: #fff;
      font-size: 9.5px;
      font-style: normal;
      font-weight: 600;
      letter-spacing: 0.02em;
      white-space: nowrap;
      font-variant-numeric: tabular-nums;
    }

    &--low {
      background: #3b82f6;
    }

    &--in {
      background: linear-gradient(90deg, #12b5a5, #16c7b5);
    }

    &--high {
      background: #f59e0b;
    }
  }
}

.tir-legend {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 18px;
  margin-top: 9px;
  color: var(--gp-text-muted);
  font-size: 10.5px;

  span {
    display: inline-flex;
    align-items: center;
    gap: 5px;
  }

  b {
    color: var(--gp-text-secondary);
    font-weight: 600;
    font-variant-numeric: tabular-nums;
  }

  i {
    width: 7px;
    height: 7px;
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

  &__note {
    margin-left: auto;
    padding: 2px 7px;
    color: var(--gp-primary-dark);
    font-size: 9.5px;
    background: var(--gp-primary-light);
    border-radius: 4px;
  }
}

.tir-skeleton {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding: 4px 0;

  span {
    display: block;
    background: linear-gradient(90deg, #f2f5f8 25%, #fafcfc 37%, #f2f5f8 63%);
    background-size: 400% 100%;
    border-radius: 5px;
    animation: gp-shimmer 1.4s ease infinite;
  }

  &__title {
    width: 180px;
    height: 14px;
  }

  &__bar {
    width: 100%;
    height: 22px;
  }
}

.chart-row {
  display: grid;
  grid-template-columns: minmax(0, 1.5fr) minmax(0, 1fr);
  gap: 16px;
}

.chart-fill {
  width: 100%;
  height: 100%;
  min-height: 0;
}

@media (max-width: 1280px) {
  .stat-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .chart-row {
    grid-template-columns: minmax(0, 1fr);
  }
}

@media (max-width: 680px) {
  .stat-grid {
    grid-template-columns: minmax(0, 1fr);
  }

  .range-switch {
    order: 2;
  }

  .tir-card__head {
    flex-direction: column;
    gap: 8px;
  }

  .tir-card__metric {
    align-items: flex-start;
  }

  .tir-legend__note {
    margin-left: 0;
  }
}
</style>

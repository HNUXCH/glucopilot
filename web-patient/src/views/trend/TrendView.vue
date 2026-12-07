<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import AppHeader from '@/components/AppHeader.vue'
import EmptyState from '@/components/EmptyState.vue'
import { getHourlyDistribution, getPeriodDistribution, getSummary, getTrend } from '@/api/glucose'
import { useChart } from '@/composables/useChart'
import type { GlucoseSummary, HourlyPoint, PeriodPoint, TrendDays, TrendPoint } from '@/types'
import {
  AXIS_LABEL,
  CHART_COLORS,
  TARGET_RANGE,
  TOOLTIP_BASE,
  areaGradient,
  barGradient,
  hexToRgba,
  type EChartsOption
} from '@/utils/chart'
import {
  formatGlucose,
  formatPercent,
  dayjs
} from '@/utils/format'
import { levelMeta, periodLabel, resolveLevel } from '@/utils/glucose'

const router = useRouter()

const rangeOptions: Array<{ value: TrendDays; label: string }> = [
  { value: 7, label: '7 天' },
  { value: 14, label: '14 天' },
  { value: 30, label: '30 天' }
]

const days = ref<TrendDays>(7)
const trend = ref<TrendPoint[]>([])
const hourly = ref<HourlyPoint[]>([])
const periods = ref<PeriodPoint[]>([])
const summary = ref<GlucoseSummary | null>(null)
const loading = ref(true)
const loadFailed = ref(false)

const trendEl = ref<HTMLElement | null>(null)
const hourlyEl = ref<HTMLElement | null>(null)
const periodEl = ref<HTMLElement | null>(null)

const hasTrend = computed(() => trend.value.length > 0)
const hasHourly = computed(() => hourly.value.length > 0)
const hasPeriods = computed(() => periods.value.length > 0)
const hasChartData = computed(() => hasTrend.value || hasHourly.value || hasPeriods.value)

const targetBand: Array<[{ yAxis: number }, { yAxis: number }]> = [
  [{ yAxis: TARGET_RANGE.low }, { yAxis: TARGET_RANGE.high }]
]

const trendOption = computed<EChartsOption>(() => {
  const labels = trend.value.map((point) => dayjs(point.date).format('M/D'))
  const averages = trend.value.map((point) => point.avg)
  const mins = trend.value.map((point) => point.min)
  const ranges = trend.value.map((point) =>
    point.min !== null && point.max !== null
      ? Number((point.max - point.min).toFixed(1))
      : null
  )
  const interval = Math.max(Math.ceil(labels.length / 6) - 1, 0)

  return {
    animationDuration: 650,
    grid: { left: 0, right: 10, top: 22, bottom: 2, containLabel: true },
    tooltip: {
      ...TOOLTIP_BASE,
      trigger: 'axis',
      axisPointer: {
        type: 'line',
        lineStyle: { color: 'rgba(18, 181, 165, 0.35)', width: 1 }
      },
      formatter: (params: unknown) => {
        const list = Array.isArray(params) ? params : [params]
        const first = list[0] as { dataIndex?: number } | undefined
        const point = trend.value[first?.dataIndex ?? 0]
        if (!point) return ''
        return [
          `<div style="font-weight:600;margin-bottom:4px">${dayjs(point.date).format('M月D日 ddd')}</div>`,
          `<div>平均血糖 <b>${formatGlucose(point.avg)}</b> mmol/L</div>`,
          `<div style="opacity:.72">波动范围 ${formatGlucose(point.min)} - ${formatGlucose(point.max)}</div>`,
          `<div style="opacity:.72">记录 ${point.count} 次</div>`
        ].join('')
      }
    },
    xAxis: {
      type: 'category',
      data: labels,
      boundaryGap: false,
      axisLine: { lineStyle: { color: '#E7EEF0' } },
      axisTick: { show: false },
      axisLabel: { ...AXIS_LABEL, interval }
    },
    yAxis: {
      type: 'value',
      min: 2,
      max: 18,
      interval: 4,
      axisLine: { show: false },
      axisTick: { show: false },
      axisLabel: { ...AXIS_LABEL },
      splitLine: { lineStyle: { color: '#F1F5F6', type: 'dashed' } }
    },
    series: [
      {
        name: '范围下限',
        type: 'line',
        stack: 'range',
        silent: true,
        symbol: 'none',
        lineStyle: { opacity: 0 },
        areaStyle: { opacity: 0 },
        data: mins,
        z: 1
      },
      {
        name: '血糖范围',
        type: 'line',
        stack: 'range',
        silent: true,
        symbol: 'none',
        lineStyle: { opacity: 0 },
        areaStyle: { color: hexToRgba(CHART_COLORS.inRange, 0.1) },
        data: ranges,
        z: 1
      },
      {
        name: '平均血糖',
        type: 'line',
        smooth: 0.35,
        symbol: 'circle',
        symbolSize: 6,
        showSymbol: true,
        data: averages,
        lineStyle: {
          width: 2.5,
          color: CHART_COLORS.primary,
          shadowColor: hexToRgba(CHART_COLORS.primary, 0.24),
          shadowBlur: 8,
          shadowOffsetY: 3
        },
        itemStyle: {
          color: '#FFFFFF',
          borderColor: CHART_COLORS.primary,
          borderWidth: 2
        },
        areaStyle: { color: areaGradient(CHART_COLORS.primary, 0.16, 0.01) },
        markArea: {
          silent: true,
          itemStyle: { color: 'rgba(34, 197, 94, 0.06)' },
          label: { show: false },
          data: targetBand
        },
        z: 3
      }
    ]
  }
})

const hourlyOption = computed<EChartsOption>(() => ({
  animationDuration: 650,
  grid: { left: 0, right: 8, top: 18, bottom: 2, containLabel: true },
  tooltip: {
    ...TOOLTIP_BASE,
    trigger: 'axis',
    axisPointer: { type: 'shadow', shadowStyle: { color: 'rgba(18, 181, 165, 0.06)' } },
    formatter: (params: unknown) => {
      const list = Array.isArray(params) ? params : [params]
      const first = list[0] as { dataIndex?: number } | undefined
      const point = hourly.value[first?.dataIndex ?? 0]
      if (!point) return ''
      return [
        `<div style="font-weight:600;margin-bottom:4px">${String(point.hour).padStart(2, '0')}:00 时段</div>`,
        `<div>平均血糖 <b>${formatGlucose(point.avg)}</b> mmol/L</div>`,
        `<div style="opacity:.72">超标率 ${formatPercent(point.highRate)} · ${point.count} 次记录</div>`
      ].join('')
    }
  },
  xAxis: {
    type: 'category',
    data: hourly.value.map((point) => String(point.hour).padStart(2, '0')),
    axisLine: { lineStyle: { color: '#E7EEF0' } },
    axisTick: { show: false },
    axisLabel: { ...AXIS_LABEL, interval: 2 }
  },
  yAxis: {
    type: 'value',
    min: 0,
    max: 18,
    interval: 6,
    axisLine: { show: false },
    axisTick: { show: false },
    axisLabel: { ...AXIS_LABEL },
    splitLine: { lineStyle: { color: '#F1F5F6', type: 'dashed' } }
  },
  series: [
    {
      name: '时段均值',
      type: 'bar',
      barWidth: '52%',
      data: hourly.value.map((point) => {
        const level = resolveLevel(point.avg)
        return {
          value: point.avg,
          itemStyle: {
            color: barGradient(levelMeta(level).color, 0.92, 0.4),
            borderRadius: [5, 5, 2, 2]
          }
        }
      }),
      markArea: {
        silent: true,
        itemStyle: { color: 'rgba(34, 197, 94, 0.05)' },
        label: { show: false },
        data: targetBand
      }
    }
  ]
}))

const periodOption = computed<EChartsOption>(() => {
  const ordered = [...periods.value].sort(
    (a, b) =>
      ['FASTING', 'BREAKFAST_2H', 'LUNCH_2H', 'DINNER_2H', 'BEDTIME', 'NIGHT', 'RANDOM'].indexOf(
        a.period
      ) -
      ['FASTING', 'BREAKFAST_2H', 'LUNCH_2H', 'DINNER_2H', 'BEDTIME', 'NIGHT', 'RANDOM'].indexOf(
        b.period
      )
  )

  return {
    animationDuration: 650,
    grid: { left: 0, right: 42, top: 8, bottom: 2, containLabel: true },
    tooltip: {
      ...TOOLTIP_BASE,
      trigger: 'axis',
      axisPointer: { type: 'shadow', shadowStyle: { color: 'rgba(18, 181, 165, 0.06)' } },
      formatter: (params: unknown) => {
        const list = Array.isArray(params) ? params : [params]
        const first = list[0] as { dataIndex?: number } | undefined
        const point = ordered[first?.dataIndex ?? 0]
        if (!point) return ''
        return [
          `<div style="font-weight:600;margin-bottom:4px">${periodLabel(point.period)}</div>`,
          `<div>平均血糖 <b>${formatGlucose(point.avg)}</b> mmol/L</div>`,
          `<div style="opacity:.72">达标率 ${formatPercent(point.inRangeRate)} · ${point.count} 次</div>`
        ].join('')
      }
    },
    xAxis: {
      type: 'value',
      min: 0,
      max: 18,
      interval: 6,
      axisLine: { show: false },
      axisTick: { show: false },
      axisLabel: { ...AXIS_LABEL },
      splitLine: { lineStyle: { color: '#F1F5F6', type: 'dashed' } }
    },
    yAxis: {
      type: 'category',
      data: ordered.map((point) => periodLabel(point.period)),
      axisLine: { show: false },
      axisTick: { show: false },
      axisLabel: { color: CHART_COLORS.text2, fontSize: 11 }
    },
    series: [
      {
        name: '时段均值',
        type: 'bar',
        barWidth: 13,
        showBackground: true,
        backgroundStyle: { color: '#F4F8F8', borderRadius: 8 },
        itemStyle: { borderRadius: 8 },
        label: {
          show: true,
          position: 'right',
          color: CHART_COLORS.text2,
          fontSize: 10,
          formatter: (params: unknown) => {
            const value = (params as { value?: number }).value
            return value ? `${value.toFixed(1)}` : '--'
          }
        },
        data: ordered.map((point) => {
          const level = resolveLevel(point.avg)
          return {
            value: point.avg,
            itemStyle: {
              color: barGradient(levelMeta(level).color, 0.95, 0.5)
            }
          }
        })
      }
    ]
  }
})

const trendChart = useChart(trendEl, trendOption)
const hourlyChart = useChart(hourlyEl, hourlyOption)
const periodChart = useChart(periodEl, periodOption)

async function loadData(): Promise<void> {
  loading.value = true
  loadFailed.value = false
  const results = await Promise.allSettled([
    getTrend(days.value),
    getHourlyDistribution(days.value),
    getPeriodDistribution(days.value),
    getSummary(days.value)
  ])

  const [trendResult, hourlyResult, periodResult, summaryResult] = results
  trend.value = trendResult.status === 'fulfilled' ? trendResult.value : []
  hourly.value = hourlyResult.status === 'fulfilled' ? hourlyResult.value : []
  periods.value = periodResult.status === 'fulfilled' ? periodResult.value : []
  summary.value = summaryResult.status === 'fulfilled' ? summaryResult.value : null
  loadFailed.value = results.every((item) => item.status === 'rejected')
  loading.value = false

  await nextTick()
  trendChart.init()
  hourlyChart.init()
  periodChart.init()
  trendChart.resize()
  hourlyChart.resize()
  periodChart.resize()
}

function go(path: string): void {
  void router.push(path)
}

watch(
  days,
  () => {
    void loadData()
  },
  { immediate: true }
)
</script>

<template>
  <div class="page page--no-tab trend-page">
    <AppHeader title="趋势分析" back>
      <template #right>
        <button type="button" @click="go('/report')">健康报告</button>
      </template>
    </AppHeader>

    <div class="trend-body">
      <div class="range-tabs">
        <button
          v-for="option in rangeOptions"
          :key="option.value"
          class="range-tab"
          :class="{ 'is-active': days === option.value }"
          type="button"
          @click="days = option.value"
        >
          {{ option.label }}
        </button>
      </div>

      <div v-if="loading" class="skeleton-card gp-card">
        <van-skeleton title :row="5" />
      </div>

      <template v-else>
        <div v-if="loadFailed" class="load-error">
          <van-icon name="warning-o" />
          <span>趋势数据加载失败</span>
          <button type="button" @click="loadData">重试</button>
        </div>

        <div v-if="!hasChartData" class="gp-card empty-card">
          <EmptyState
            icon="chart-trending-o"
            title="暂无趋势数据"
            description="记录几次血糖后，这里会生成你的血糖趋势"
            action-text="去记录"
            @action="go('/records/create')"
          />
        </div>

        <div v-show="hasChartData" class="chart-content">
          <section class="summary-card gp-card">
            <div class="summary-item">
              <span>平均血糖</span>
              <strong class="num">{{ formatGlucose(summary?.avg) }}</strong>
              <em>mmol/L</em>
            </div>
            <span class="summary-divider" />
            <div class="summary-item">
              <span>目标范围内</span>
              <strong class="num">{{ formatPercent(summary?.tir) }}</strong>
              <em>TIR</em>
            </div>
            <span class="summary-divider" />
            <div class="summary-item">
              <span>记录次数</span>
              <strong class="num">{{ summary?.count ?? 0 }}</strong>
              <em>次</em>
            </div>
          </section>

          <section class="chart-card gp-card">
            <div class="chart-head">
              <div>
                <h2 class="chart-title">血糖趋势</h2>
                <p class="chart-sub">目标区间 {{ TARGET_RANGE.low }} - {{ TARGET_RANGE.high }} mmol/L</p>
              </div>
              <div class="chart-legend">
                <span class="legend-item"><i class="legend-dot legend-dot--avg" />平均</span>
                <span class="legend-item"><i class="legend-band" />目标区间</span>
              </div>
            </div>
            <div ref="trendEl" class="chart chart--trend" />
          </section>

          <section class="chart-card gp-card">
            <div class="chart-head">
              <div>
                <h2 class="chart-title">24 小时分布</h2>
                <p class="chart-sub">不同时间段的平均血糖，颜色代表等级</p>
              </div>
            </div>
            <div ref="hourlyEl" class="chart chart--bar" />
          </section>

          <section class="chart-card gp-card">
            <div class="chart-head">
              <div>
                <h2 class="chart-title">时段均值</h2>
                <p class="chart-sub">空腹与餐后时段的控制情况</p>
              </div>
            </div>
            <div ref="periodEl" class="chart chart--period" />
          </section>

          <p class="trend-footer">趋势基于已记录的血糖数据，建议每天至少测量 2 次</p>
        </div>
      </template>
    </div>
  </div>
</template>

<style scoped lang="scss">
.trend-body {
  padding: 12px 16px calc(24px + env(safe-area-inset-bottom, 0px));
}

.range-tabs {
  display: flex;
  gap: 3px;
  padding: 3px;
  border-radius: 999px;
  background: #e9f1f1;
}

.range-tab {
  flex: 1;
  height: 34px;
  border: none;
  border-radius: 999px;
  color: #6b8089;
  background: transparent;
  font-size: 12px;
  transition:
    color 0.2s ease,
    background 0.2s ease,
    box-shadow 0.2s ease;

  &.is-active {
    color: #0e9e91;
    background: #fff;
    box-shadow: 0 3px 10px rgba(12, 74, 74, 0.08);
    font-weight: 600;
  }
}

.skeleton-card {
  margin-top: 14px;
  padding: 20px;
}

.load-error {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-top: 12px;
  padding: 9px 12px;
  border-radius: 12px;
  color: #b45309;
  background: #fff7e6;
  font-size: 11px;

  button {
    margin-left: auto;
    padding: 0;
    border: none;
    color: #12b5a5;
    background: transparent;
    font-size: 11px;
    font-weight: 600;
  }
}

.empty-card {
  margin-top: 14px;
}

.chart-content {
  margin-top: 14px;
}

.summary-card {
  display: flex;
  align-items: center;
  padding: 15px 10px;
}

.summary-item {
  display: flex;
  flex: 1;
  flex-direction: column;
  align-items: center;
  gap: 2px;
  min-width: 0;

  span {
    color: #9aafb7;
    font-size: 10px;
  }

  strong {
    margin-top: 2px;
    color: #16323a;
    font-size: 21px;
    font-weight: 600;
    line-height: 1.15;
  }

  em {
    color: #b2c3c9;
    font-size: 9px;
    font-style: normal;
  }
}

.summary-divider {
  width: 1px;
  height: 26px;
  background: #f1f5f6;
}

.chart-card {
  margin-top: 12px;
  padding: 16px 14px 12px;
}

.chart-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px;
  padding: 0 2px 6px;
}

.chart-title {
  color: #16323a;
  font-size: 15px;
  font-weight: 600;
}

.chart-sub {
  margin-top: 3px;
  color: #b2c3c9;
  font-size: 10px;
}

.chart-legend {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 4px;
  flex-shrink: 0;
}

.legend-item {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  color: #9aafb7;
  font-size: 9px;
}

.legend-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #12b5a5;
}

.legend-band {
  width: 10px;
  height: 6px;
  border-radius: 2px;
  background: rgba(34, 197, 94, 0.16);
}

.chart {
  width: 100%;
}

.chart--trend {
  height: 230px;
}

.chart--bar {
  height: 190px;
}

.chart--period {
  height: 230px;
}

.trend-footer {
  margin: 16px 0 2px;
  color: #b2c3c9;
  font-size: 10px;
  text-align: center;
}
</style>

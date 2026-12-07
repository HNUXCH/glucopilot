import * as echarts from 'echarts/core'
import { onBeforeUnmount, onMounted, toValue, watch, type MaybeRefOrGetter, type Ref } from 'vue'
import { BarChart, HeatmapChart, LineChart, PieChart } from 'echarts/charts'
import {
  GridComponent,
  LegendComponent,
  MarkAreaComponent,
  MarkLineComponent,
  TitleComponent,
  TooltipComponent,
  VisualMapComponent,
} from 'echarts/components'
import { CanvasRenderer } from 'echarts/renderers'
import type { EChartsCoreOption } from 'echarts/core'

echarts.use([
  LineChart,
  BarChart,
  PieChart,
  HeatmapChart,
  GridComponent,
  TooltipComponent,
  LegendComponent,
  TitleComponent,
  MarkAreaComponent,
  MarkLineComponent,
  VisualMapComponent,
  CanvasRenderer,
])

export type ChartOption = EChartsCoreOption
export type EChartsInstance = ReturnType<typeof echarts.init>

export const chartColors = {
  primary: '#12B5A5',
  primaryDark: '#0E9487',
  info: '#3B82F6',
  warning: '#F59E0B',
  danger: '#EF4444',
  success: '#22C55E',
  violet: '#8B5CF6',
  cyan: '#06B6D4',
  slate: '#64748B',
} as const

export const chartPalette = [
  chartColors.primary,
  chartColors.info,
  chartColors.warning,
  chartColors.violet,
  chartColors.success,
  chartColors.danger,
  chartColors.cyan,
  chartColors.slate,
]

export const chartTextStyle = {
  fontFamily:
    "-apple-system, BlinkMacSystemFont, 'Segoe UI', 'PingFang SC', 'Hiragino Sans GB', 'Microsoft YaHei', sans-serif",
}

export function rgba(hex: string, alpha: number): string {
  const normalized = hex.replace('#', '')
  const full =
    normalized.length === 3
      ? normalized
          .split('')
          .map((char) => char + char)
          .join('')
      : normalized
  const red = Number.parseInt(full.slice(0, 2), 16)
  const green = Number.parseInt(full.slice(2, 4), 16)
  const blue = Number.parseInt(full.slice(4, 6), 16)
  return `rgba(${red}, ${green}, ${blue}, ${alpha})`
}

/** 折线面积渐变 */
export function areaGradient(color: string, from = 0.26, to = 0.01) {
  return {
    type: 'linear' as const,
    x: 0,
    y: 0,
    x2: 0,
    y2: 1,
    colorStops: [
      { offset: 0, color: rgba(color, from) },
      { offset: 1, color: rgba(color, to) },
    ],
  }
}

/** 统一的白色浮层 tooltip */
export function baseTooltip(overrides: Record<string, unknown> = {}): Record<string, unknown> {
  return {
    trigger: 'axis',
    backgroundColor: '#FFFFFF',
    borderColor: '#E8EDF2',
    borderWidth: 1,
    padding: [10, 14],
    textStyle: {
      color: '#1F2D3D',
      fontSize: 12,
      ...chartTextStyle,
    },
    extraCssText: 'box-shadow: 0 10px 28px rgba(16,40,60,.12); border-radius: 10px;',
    axisPointer: {
      type: 'line',
      lineStyle: { color: '#CBD5E1', type: 'dashed', width: 1 },
    },
    ...overrides,
  }
}

export const axisLabelStyle = {
  color: '#94A3B8',
  fontSize: 11,
}

export const splitLineStyle = {
  lineStyle: {
    color: '#EEF2F6',
    width: 1,
  },
}

export interface UseChartOptions {
  deep?: boolean
}

export interface UseChartReturn {
  getInstance: () => EChartsInstance | null
  resize: () => void
  render: () => void
}

/**
 * 通用 ECharts 生命周期：init / 响应式更新 / resize / dispose
 * 支持 computed 选项与通过 v-if 延迟挂载的容器。
 */
export function useChart(
  el: Ref<HTMLElement | null>,
  option: MaybeRefOrGetter<ChartOption>,
  options: UseChartOptions = {},
): UseChartReturn {
  let instance: EChartsInstance | null = null
  let observer: ResizeObserver | null = null
  let frame = 0

  function ensureInstance(): EChartsInstance | null {
    if (!el.value) return instance
    if (!instance || instance.isDisposed()) {
      instance = echarts.init(el.value, undefined, { renderer: 'canvas' })
    }
    return instance
  }

  function render(): void {
    const chart = ensureInstance()
    if (!chart) return
    chart.setOption(toValue(option), { notMerge: true })
  }

  function resize(): void {
    if (!instance || instance.isDisposed()) return
    cancelAnimationFrame(frame)
    frame = requestAnimationFrame(() => {
      if (instance && !instance.isDisposed()) instance.resize()
    })
  }

  function observe(): void {
    observer?.disconnect()
    observer = null
    if (el.value) {
      observer = new ResizeObserver(() => resize())
      observer.observe(el.value)
    }
  }

  onMounted(() => {
    render()
    observe()
    window.addEventListener('resize', resize)
  })

  watch(
    () => toValue(option),
    () => render(),
    { deep: options.deep ?? true },
  )

  watch(el, (node) => {
    if (!node) return
    render()
    observe()
  })

  onBeforeUnmount(() => {
    window.removeEventListener('resize', resize)
    cancelAnimationFrame(frame)
    observer?.disconnect()
    observer = null
    if (instance && !instance.isDisposed()) instance.dispose()
    instance = null
  })

  return {
    getInstance: () => instance,
    resize,
    render,
  }
}

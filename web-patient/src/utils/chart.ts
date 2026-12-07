import * as echarts from 'echarts/core'
import { BarChart, LineChart } from 'echarts/charts'
import {
  GridComponent,
  LegendComponent,
  MarkAreaComponent,
  MarkLineComponent,
  TooltipComponent
} from 'echarts/components'
import { CanvasRenderer } from 'echarts/renderers'
import type { EChartsOption } from 'echarts'

echarts.use([
  LineChart,
  BarChart,
  GridComponent,
  TooltipComponent,
  LegendComponent,
  MarkAreaComponent,
  MarkLineComponent,
  CanvasRenderer
])

export { echarts }
export type { EChartsOption }

/** 与设计 token 对齐的图表色板 */
export const CHART_COLORS = {
  primary: '#12B5A5',
  primaryLight: '#38D9C0',
  low: '#3B82F6',
  inRange: '#22C55E',
  high: '#F59E0B',
  veryHigh: '#EF4444',
  text: '#16323A',
  text2: '#6B8089',
  text3: '#9AAFB7',
  grid: '#EEF4F4',
  targetBand: 'rgba(34, 197, 94, 0.07)',
  targetLine: 'rgba(34, 197, 94, 0.28)'
} as const

/** 目标区间 3.9 ~ 10.0 mmol/L */
export const TARGET_RANGE = {
  low: 3.9,
  high: 10
} as const

export const AXIS_LABEL = {
  color: CHART_COLORS.text3,
  fontSize: 10
} as const

export const TOOLTIP_BASE = {
  backgroundColor: 'rgba(22, 50, 58, 0.94)',
  borderWidth: 0,
  padding: [8, 12] as [number, number],
  textStyle: {
    color: '#FFFFFF',
    fontSize: 12
  },
  extraCssText: 'border-radius:10px;box-shadow:0 8px 20px rgba(12,74,74,.18);'
}

export function hexToRgba(hex: string, alpha: number): string {
  const normalized = hex.replace('#', '')
  const full =
    normalized.length === 3
      ? normalized
          .split('')
          .map((char) => char + char)
          .join('')
      : normalized
  const value = Number.parseInt(full, 16)
  const red = (value >> 16) & 255
  const green = (value >> 8) & 255
  const blue = value & 255
  return `rgba(${red}, ${green}, ${blue}, ${alpha})`
}

/** 面积渐变：从上到下淡出 */
export function areaGradient(color: string, fromAlpha = 0.28, toAlpha = 0.02) {
  return {
    type: 'linear' as const,
    x: 0,
    y: 0,
    x2: 0,
    y2: 1,
    colorStops: [
      { offset: 0, color: hexToRgba(color, fromAlpha) },
      { offset: 1, color: hexToRgba(color, toAlpha) }
    ]
  }
}

/** 柱状渐变：顶部深、底部浅 */
export function barGradient(color: string, fromAlpha = 0.95, toAlpha = 0.45) {
  return {
    type: 'linear' as const,
    x: 0,
    y: 0,
    x2: 0,
    y2: 1,
    colorStops: [
      { offset: 0, color: hexToRgba(color, fromAlpha) },
      { offset: 1, color: hexToRgba(color, toAlpha) }
    ]
  }
}

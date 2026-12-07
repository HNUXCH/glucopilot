import type {
  GlucoseLevel,
  GlucosePeriod,
  GlucoseReading,
  ScoreLevel
} from '@/types'

export interface LevelMeta {
  label: string
  color: string
  softColor: string
  textColor: string
  advice: string
}

export interface PeriodMeta {
  label: string
  hint: string
}

export interface ScoreLevelMeta {
  label: string
  color: string
  softColor: string
}

/** 血糖语义色：低 / 达标 / 偏高 / 很高 */
export const LEVEL_META: Record<GlucoseLevel, LevelMeta> = {
  LOW: {
    label: '偏低',
    color: '#3B82F6',
    softColor: '#EAF2FE',
    textColor: '#2563EB',
    advice: '建议尽快补充 15g 速效碳水'
  },
  IN_RANGE: {
    label: '达标',
    color: '#22C55E',
    softColor: '#E9F9EF',
    textColor: '#16A34A',
    advice: '保持在目标范围内，继续保持'
  },
  HIGH: {
    label: '偏高',
    color: '#F59E0B',
    softColor: '#FEF4E6',
    textColor: '#D97706',
    advice: '建议适量活动，注意补充水分'
  },
  VERY_HIGH: {
    label: '很高',
    color: '#EF4444',
    softColor: '#FDECEC',
    textColor: '#DC2626',
    advice: '建议复测，必要时及时就医'
  }
}

export const PERIOD_META: Record<GlucosePeriod, PeriodMeta> = {
  FASTING: { label: '空腹', hint: '空腹血糖' },
  BREAKFAST_2H: { label: '早餐后', hint: '早餐后 2 小时' },
  LUNCH_2H: { label: '午餐后', hint: '午餐后 2 小时' },
  DINNER_2H: { label: '晚餐后', hint: '晚餐后 2 小时' },
  BEDTIME: { label: '睡前', hint: '睡前血糖' },
  NIGHT: { label: '夜间', hint: '夜间血糖' },
  RANDOM: { label: '随机', hint: '随机时段' }
}

export const PERIOD_OPTIONS: Array<{ value: GlucosePeriod; label: string; hint: string }> = (
  Object.keys(PERIOD_META) as GlucosePeriod[]
).map((period) => ({
  value: period,
  label: PERIOD_META[period].label,
  hint: PERIOD_META[period].hint
}))

export const SCORE_LEVEL_META: Record<ScoreLevel, ScoreLevelMeta> = {
  EXCELLENT: { label: '优秀', color: '#22C55E', softColor: '#E9F9EF' },
  GOOD: { label: '良好', color: '#12B5A5', softColor: '#E7F8F5' },
  FAIR: { label: '一般', color: '#F59E0B', softColor: '#FEF4E6' },
  POOR: { label: '需改善', color: '#EF4444', softColor: '#FDECEC' }
}

export const GLUCOSE_UNIT = 'mmol/L'

const VERY_HIGH_THRESHOLD = 13.9

/** 根据数值与目标区间判定等级 */
export function resolveLevel(value: number, targetLow = 3.9, targetHigh = 10): GlucoseLevel {
  if (!Number.isFinite(value)) return 'IN_RANGE'
  if (value < targetLow) return 'LOW'
  if (value > VERY_HIGH_THRESHOLD) return 'VERY_HIGH'
  if (value > targetHigh) return 'HIGH'
  return 'IN_RANGE'
}

export function isGlucoseLevel(value: string): value is GlucoseLevel {
  return value === 'LOW' || value === 'IN_RANGE' || value === 'HIGH' || value === 'VERY_HIGH'
}

export function readingLevel(
  reading: Pick<GlucoseReading, 'value' | 'level'>,
  targetLow = 3.9,
  targetHigh = 10
): GlucoseLevel {
  return isGlucoseLevel(reading.level) ? reading.level : resolveLevel(reading.value, targetLow, targetHigh)
}

export function levelMeta(level: GlucoseLevel): LevelMeta {
  return LEVEL_META[level]
}

export function periodLabel(period: GlucosePeriod): string {
  return PERIOD_META[period]?.label ?? period
}

export function isPostprandial(period: GlucosePeriod): boolean {
  return period === 'BREAKFAST_2H' || period === 'LUNCH_2H' || period === 'DINNER_2H'
}

/** 0~1 的达标率 → 环形进度，留出视觉余量 */
export function tirProgress(tir: number | null | undefined): number {
  if (tir === null || tir === undefined || !Number.isFinite(tir)) return 0
  return Math.min(Math.max(tir, 0), 1)
}

/** 把当前值映射到 2.0~18.0 的仪表盘进度（无 TIR 时兜底） */
export function gaugeProgress(value: number | null | undefined): number {
  if (value === null || value === undefined || !Number.isFinite(value)) return 0
  return Math.min(Math.max((value - 2) / 16, 0.02), 0.98)
}

export function scoreLevelMeta(level: ScoreLevel): ScoreLevelMeta {
  return SCORE_LEVEL_META[level] ?? SCORE_LEVEL_META.FAIR
}

export function scoreLevelFromValue(score: number): ScoreLevel {
  if (score >= 85) return 'EXCELLENT'
  if (score >= 70) return 'GOOD'
  if (score >= 55) return 'FAIR'
  return 'POOR'
}

export function toMgdl(mmol: number): number {
  return Math.round(mmol * 18)
}

export function toMmol(mgdl: number): number {
  return Math.round((mgdl / 18) * 10) / 10
}

export function levelColor(level: GlucoseLevel): string {
  return LEVEL_META[level].color
}

export function clampValue(value: number, min: number, max: number): number {
  return Math.min(Math.max(value, min), max)
}

export interface LocalGlucoseStats {
  count: number
  avg: number
  min: number
  max: number
  sd: number
  cv: number
  tir: number
  tbr: number
  tar: number
}

/** 前端本地统计（今日概览等场景），计算口径与后端 summary 保持一致 */
export function summarizeReadings(
  readings: GlucoseReading[],
  targetLow = 3.9,
  targetHigh = 10
): LocalGlucoseStats | null {
  const values = readings.map((item) => item.value).filter((value) => Number.isFinite(value))
  if (values.length === 0) return null

  const sum = values.reduce((total, value) => total + value, 0)
  const avg = sum / values.length
  const variance = values.reduce((total, value) => total + (value - avg) ** 2, 0) / values.length
  const sd = Math.sqrt(variance)
  const inRange = values.filter((value) => value >= targetLow && value <= targetHigh).length
  const below = values.filter((value) => value < targetLow).length
  const above = values.filter((value) => value > targetHigh).length

  return {
    count: values.length,
    avg,
    min: Math.min(...values),
    max: Math.max(...values),
    sd,
    cv: avg > 0 ? sd / avg : 0,
    tir: inRange / values.length,
    tbr: below / values.length,
    tar: above / values.length
  }
}

import dayjs from 'dayjs'
import relativeTime from 'dayjs/plugin/relativeTime'
import 'dayjs/locale/zh-cn'

dayjs.extend(relativeTime)
dayjs.locale('zh-cn')

const formatterCache = new Map<string, Intl.NumberFormat>()

function numberFormatter(digits: number): Intl.NumberFormat {
  const key = String(digits)
  const cached = formatterCache.get(key)
  if (cached) return cached
  const formatter = new Intl.NumberFormat('zh-CN', {
    minimumFractionDigits: digits,
    maximumFractionDigits: digits,
  })
  formatterCache.set(key, formatter)
  return formatter
}

export function toNumber(value: unknown, fallback = 0): number {
  const parsed = typeof value === 'number' ? value : Number(value)
  return Number.isFinite(parsed) ? parsed : fallback
}

/** 千分位数字，空值显示 — */
export function formatNumber(value: number | null | undefined, digits = 0): string {
  if (value == null || !Number.isFinite(value)) return '—'
  return numberFormatter(digits).format(value)
}

export function formatCompact(value: number | null | undefined): string {
  if (value == null || !Number.isFinite(value)) return '—'
  return new Intl.NumberFormat('zh-CN', { notation: 'compact', maximumFractionDigits: 1 }).format(value)
}

/** 0~1 的比例转百分比 */
export function formatPercent(value: number | null | undefined, digits = 1): string {
  if (value == null || !Number.isFinite(value)) return '—'
  return `${(value * 100).toFixed(digits)}%`
}

/** 血糖值保留 1 位小数 */
export function formatGlucose(value: number | null | undefined): string {
  if (value == null || !Number.isFinite(value)) return '—'
  return value.toFixed(1)
}

export function formatDateTime(value?: string | null, template = 'YYYY-MM-DD HH:mm'): string {
  if (!value) return '—'
  const date = dayjs(value)
  return date.isValid() ? date.format(template) : '—'
}

export function formatDate(value?: string | null): string {
  return formatDateTime(value, 'YYYY-MM-DD')
}

export function formatTime(value?: string | null): string {
  return formatDateTime(value, 'HH:mm')
}

export function formatMonthDay(value?: string | null): string {
  return formatDateTime(value, 'MM/DD')
}

export function formatDuration(milliseconds?: number | null): string {
  if (milliseconds == null || !Number.isFinite(milliseconds)) return '—'
  if (milliseconds < 1000) return `${Math.round(milliseconds)} ms`
  return `${(milliseconds / 1000).toFixed(1)} s`
}

/** 相对时间：刚刚 / x 分钟前 / 超过 30 天显示具体日期 */
export function formatRelativeTime(value?: string | null): string {
  if (!value) return '—'
  const target = dayjs(value)
  if (!target.isValid()) return '—'
  const diff = Date.now() - target.valueOf()
  if (diff < 0) return target.format('MM-DD HH:mm')
  if (diff < 60_000) return '刚刚'
  if (diff < 30 * 24 * 3600_000) return target.fromNow()
  return target.format('YYYY-MM-DD')
}

export function maskPhone(phone?: string | null): string {
  if (!phone) return '—'
  if (phone.length < 7) return phone
  return `${phone.slice(0, 3)}****${phone.slice(-4)}`
}

export function initialOf(name?: string | null): string {
  if (!name) return '·'
  const trimmed = name.trim()
  if (!trimmed) return '·'
  return trimmed.slice(0, 1).toUpperCase()
}

export function percentOf(value: number, total: number): number {
  if (!total) return 0
  return Math.min(100, Math.max(0, (value / total) * 100))
}

export function clamp(value: number, min: number, max: number): number {
  return Math.min(max, Math.max(min, value))
}

// ---------------- 字典 ----------------

export const DIABETES_TYPE_LABEL: Record<string, string> = {
  T1: '1 型糖尿病',
  T2: '2 型糖尿病',
  GESTATIONAL: '妊娠期糖尿病',
  OTHER: '其他类型',
}

export const DIABETES_TYPE_SHORT_LABEL: Record<string, string> = {
  T1: '1 型',
  T2: '2 型',
  GESTATIONAL: '妊娠',
  OTHER: '其他',
}

export const DIABETES_TYPE_OPTIONS = [
  { label: '1 型糖尿病', value: 'T1' },
  { label: '2 型糖尿病', value: 'T2' },
  { label: '妊娠期糖尿病', value: 'GESTATIONAL' },
  { label: '其他类型', value: 'OTHER' },
]

export const GENDER_LABEL: Record<number, string> = {
  0: '未知',
  1: '男',
  2: '女',
}

export const GLUCOSE_PERIOD_LABEL: Record<string, string> = {
  FASTING: '空腹',
  BREAKFAST_2H: '早餐后 2h',
  LUNCH_2H: '午餐后 2h',
  DINNER_2H: '晚餐后 2h',
  BEDTIME: '睡前',
  NIGHT: '夜间',
  RANDOM: '随机',
}

export const GLUCOSE_PERIOD_OPTIONS = Object.entries(GLUCOSE_PERIOD_LABEL).map(([value, label]) => ({
  value,
  label,
}))

export interface GlucoseLevelMeta {
  label: string
  short: string
  color: string
  bg: string
}

export const GLUCOSE_LEVEL_META: Record<string, GlucoseLevelMeta> = {
  LOW: { label: '低血糖', short: '低', color: '#3B82F6', bg: 'rgba(59, 130, 246, 0.1)' },
  IN_RANGE: { label: '达标', short: '达标', color: '#0E9487', bg: 'rgba(18, 181, 165, 0.12)' },
  HIGH: { label: '偏高', short: '高', color: '#D97706', bg: 'rgba(245, 158, 11, 0.12)' },
  VERY_HIGH: { label: '极高', short: '极高', color: '#DC2626', bg: 'rgba(239, 68, 68, 0.1)' },
  UNKNOWN: { label: '未知', short: '—', color: '#94A3B8', bg: 'rgba(148, 163, 184, 0.12)' },
}

export const SCORE_LEVEL_LABEL: Record<string, string> = {
  EXCELLENT: '优秀',
  GOOD: '良好',
  FAIR: '一般',
  POOR: '需关注',
}

export const AI_INTENT_LABEL: Record<string, string> = {
  NUTRITION: '营养饮食',
  GLUCOSE_QUERY: '血糖查询',
  MEDICATION: '用药咨询',
  EXERCISE: '运动建议',
  EMOTION: '情绪支持',
  EMERGENCY: '紧急情况',
  OUT_OF_SCOPE: '超出范围',
  GENERAL: '通用问答',
}

export function aiIntentLabel(intent?: string | null): string {
  if (!intent) return '通用问答'
  return AI_INTENT_LABEL[intent] ?? intent
}

export function diabetesTypeLabel(type?: string | null): string {
  if (!type) return '—'
  return DIABETES_TYPE_LABEL[type] ?? type
}

export function glucosePeriodLabel(period?: string | null): string {
  if (!period) return '—'
  return GLUCOSE_PERIOD_LABEL[period] ?? period
}

export function glucoseLevelMeta(level?: string | null): GlucoseLevelMeta {
  if (!level) return GLUCOSE_LEVEL_META.UNKNOWN as GlucoseLevelMeta
  return GLUCOSE_LEVEL_META[level] ?? GLUCOSE_LEVEL_META.UNKNOWN
}

export function genderLabel(gender?: number | null): string {
  if (gender == null) return '—'
  return GENDER_LABEL[gender] ?? '未知'
}

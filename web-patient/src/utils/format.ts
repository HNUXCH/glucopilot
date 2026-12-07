import dayjs, { type Dayjs } from 'dayjs'
import relativeTime from 'dayjs/plugin/relativeTime'
import 'dayjs/locale/zh-cn'
import type { WeekdayOption } from '@/types'

dayjs.extend(relativeTime)
dayjs.locale('zh-cn')

export type DateInput = string | number | Date | Dayjs | null | undefined

const WEEKDAY_LABELS = ['周一', '周二', '周三', '周四', '周五', '周六', '周日'] as const

export const WEEKDAY_OPTIONS: WeekdayOption[] = WEEKDAY_LABELS.map((label, index) => ({
  value: index + 1,
  label
}))

export function toDayjs(input: DateInput): Dayjs | null {
  if (input === null || input === undefined || input === '') return null
  const parsed = dayjs(input)
  return parsed.isValid() ? parsed : null
}

export function clamp(value: number, min: number, max: number): number {
  return Math.min(Math.max(value, min), max)
}

/** 千分位数字，默认整数 */
export function formatNumber(value: number | null | undefined, digits = 0): string {
  if (value === null || value === undefined || !Number.isFinite(value)) return '--'
  return value.toLocaleString('zh-CN', {
    minimumFractionDigits: digits,
    maximumFractionDigits: digits
  })
}

/** 积分 / 金额千分位 */
export function formatPoints(value: number | null | undefined): string {
  return formatNumber(value, 0)
}

/** 血糖统一 1 位小数 */
export function formatGlucose(value: number | null | undefined, fallback = '--'): string {
  if (value === null || value === undefined || !Number.isFinite(value)) return fallback
  return value.toFixed(1)
}

/** 0~1 小数 → 百分比 */
export function formatPercent(ratio: number | null | undefined, digits = 0): string {
  if (ratio === null || ratio === undefined || !Number.isFinite(ratio)) return '--'
  return `${(ratio * 100).toFixed(digits)}%`
}

/** CV 变异系数，契约里为 0~1 小数 */
export function formatCv(cv: number | null | undefined): string {
  return formatPercent(cv, 0)
}

export function formatSignedPoints(value: number): string {
  return `${value > 0 ? '+' : ''}${formatPoints(value)}`
}

export function formatDate(input: DateInput, pattern = 'YYYY-MM-DD'): string {
  const parsed = toDayjs(input)
  return parsed ? parsed.format(pattern) : '--'
}

export function formatDateTime(input: DateInput): string {
  return formatDate(input, 'M月D日 HH:mm')
}

export function formatTime(input: DateInput): string {
  return formatDate(input, 'HH:mm')
}

export function formatFullDateTime(input: DateInput): string {
  return formatDate(input, 'YYYY-MM-DD HH:mm')
}

/** ISO-8601（无时区），后端按 Asia/Shanghai 处理 */
export function toIsoLocal(input: DateInput): string {
  const parsed = toDayjs(input)
  return parsed ? parsed.format('YYYY-MM-DDTHH:mm:ss') : ''
}

export function formatRelative(input: DateInput): string {
  const parsed = toDayjs(input)
  if (!parsed) return '暂无记录'
  const seconds = dayjs().diff(parsed, 'second')
  if (seconds >= 0 && seconds < 60) return '刚刚'
  return parsed.fromNow()
}

export function formatDayLabel(input: DateInput): string {
  const parsed = toDayjs(input)
  if (!parsed) return '--'
  const today = dayjs().startOf('day')
  const diff = today.diff(parsed.startOf('day'), 'day')
  if (diff === 0) return '今天'
  if (diff === 1) return '昨天'
  if (parsed.isSame(today, 'year')) return parsed.format('M月D日')
  return parsed.format('YYYY年M月D日')
}

export function formatDateWithWeekday(input: DateInput): string {
  const parsed = toDayjs(input)
  if (!parsed) return '--'
  return `${formatDayLabel(parsed)} · ${parsed.format('ddd')}`
}

export function formatDateRange(start: DateInput, end: DateInput): string {
  const from = toDayjs(start)
  const to = toDayjs(end)
  if (!from || !to) return '--'
  if (from.isSame(to, 'day')) return from.format('M月D日')
  if (from.isSame(to, 'month')) return `${from.format('M月D日')} - ${to.format('D日')}`
  return `${from.format('M月D日')} - ${to.format('M月D日')}`
}

export function getGreeting(date: Date = new Date()): string {
  const hour = date.getHours()
  if (hour < 5) return '夜深了'
  if (hour < 9) return '早上好'
  if (hour < 12) return '上午好'
  if (hour < 14) return '中午好'
  if (hour < 18) return '下午好'
  return '晚上好'
}

/** "1,2,3,4,5" → "工作日"；"6,7" → "周末" */
export function formatWeekdays(value: string | null | undefined): string {
  if (!value) return '未设置'
  const days = Array.from(
    new Set(
      value
        .split(',')
        .map((item) => Number(item.trim()))
        .filter((item) => Number.isInteger(item) && item >= 1 && item <= 7)
    )
  ).sort((a, b) => a - b)
  if (days.length === 0) return '未设置'
  if (days.length === 7) return '每天'
  if (days.length === 5 && days.every((day, index) => day === index + 1)) return '工作日'
  if (days.length === 2 && days[0] === 6 && days[1] === 7) return '周末'
  return days.map((day) => WEEKDAY_LABELS[day - 1]).join('、')
}

export function weekdaysToArray(value: string | null | undefined): number[] {
  if (!value) return []
  return Array.from(
    new Set(
      value
        .split(',')
        .map((item) => Number(item.trim()))
        .filter((item) => Number.isInteger(item) && item >= 1 && item <= 7)
    )
  ).sort((a, b) => a - b)
}

export function maskPhone(phone: string | null | undefined): string {
  if (!phone) return '未绑定手机号'
  if (phone.length < 7) return phone
  return `${phone.slice(0, 3)}****${phone.slice(-4)}`
}

export function formatDuration(ms: number): string {
  if (!Number.isFinite(ms) || ms < 0) return '--'
  if (ms < 1000) return `${Math.round(ms)}ms`
  return `${(ms / 1000).toFixed(1)}s`
}

export { dayjs }

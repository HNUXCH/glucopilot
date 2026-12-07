import { del, get, post } from './http'
import type {
  GlucoseForecast,
  GlucoseQuery,
  GlucoseReading,
  GlucoseReadingCreate,
  GlucoseReport,
  GlucoseSummary,
  HourlyPoint,
  PageResult,
  PeriodPoint,
  ReportType,
  TrendDays,
  TrendPoint
} from '@/types'

/** GET /glucose/readings */
export function getReadings(query: GlucoseQuery = {}): Promise<PageResult<GlucoseReading>> {
  return get<PageResult<GlucoseReading>>('/glucose/readings', query)
}

/** POST /glucose/readings */
export function createReading(payload: GlucoseReadingCreate): Promise<GlucoseReading> {
  return post<GlucoseReading>('/glucose/readings', payload)
}

/** DELETE /glucose/readings/{id} */
export function deleteReading(id: number): Promise<void> {
  return del<void>(`/glucose/readings/${id}`)
}

/** GET /glucose/summary?days=7|14|30|90 */
export function getSummary(days: TrendDays = 7): Promise<GlucoseSummary> {
  return get<GlucoseSummary>('/glucose/summary', { days })
}

/** GET /glucose/trend?days=30 */
export function getTrend(days: TrendDays = 30): Promise<TrendPoint[]> {
  return get<TrendPoint[]>('/glucose/trend', { days })
}

/** GET /glucose/hourly-distribution?days=30 */
export function getHourlyDistribution(days: TrendDays = 30): Promise<HourlyPoint[]> {
  return get<HourlyPoint[]>('/glucose/hourly-distribution', { days })
}

/** GET /glucose/period-distribution?days=30 */
export function getPeriodDistribution(days: TrendDays = 30): Promise<PeriodPoint[]> {
  return get<PeriodPoint[]>('/glucose/period-distribution', { days })
}

/** GET /glucose/report?type=WEEK|MONTH */
export function getReport(type: ReportType = 'WEEK'): Promise<GlucoseReport> {
  return get<GlucoseReport>('/glucose/report', { type })
}

/** POST /glucose/forecast */
export function createForecast(hours = 2): Promise<GlucoseForecast> {
  return post<GlucoseForecast>('/glucose/forecast', { hours })
}

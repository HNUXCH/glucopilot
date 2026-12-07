import type { PageQuery } from './common'

// 血糖数据

export type GlucoseLevel = 'LOW' | 'IN_RANGE' | 'HIGH' | 'VERY_HIGH'

export type GlucosePeriod =
  | 'FASTING'
  | 'BREAKFAST_2H'
  | 'LUNCH_2H'
  | 'DINNER_2H'
  | 'BEDTIME'
  | 'NIGHT'
  | 'RANDOM'

export type ScoreLevel = 'EXCELLENT' | 'GOOD' | 'FAIR' | 'POOR'

export interface GlucoseReading {
  id: number
  value: number
  measuredAt: string
  period: GlucosePeriod | string
  level: GlucoseLevel | string
  source?: string
  note?: string | null
}

export interface GlucoseSummary {
  days: number
  count: number
  avg: number
  fastingAvg: number
  postprandialAvg: number
  max: number
  min: number
  sd: number
  cv: number
  tir: number
  tbr: number
  tar: number
  gmi: number
  score: number
  scoreLevel: ScoreLevel | string
}

export interface GlucoseTrendPoint {
  date: string
  avg: number
  fasting: number
  postprandial: number
  min: number
  max: number
  count: number
}

export interface HourlyDistribution {
  hour: number
  avg: number
  count: number
  highRate: number
}

export interface PeriodDistribution {
  period: GlucosePeriod | string
  avg: number
  count: number
  inRangeRate: number
}

export interface GlucoseBucket {
  bucket: string
  count: number
}

export interface GlucoseReadingQuery extends PageQuery {
  from?: string
  to?: string
  period?: GlucosePeriod
  patientId?: number
}

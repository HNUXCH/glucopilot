import { get } from './http'
import type { GlucoseBucketCount } from '@/types/dashboard'
import type {
  GlucoseBucket,
  GlucoseSummary,
  GlucoseTrendPoint,
  HourlyDistribution,
  PeriodDistribution,
} from '@/types/glucose'

/**
 * 运营端血糖分析接口。
 *
 * 注意：这里**不能**调用患者域的 `/glucose/*`（那是「当前登录患者自己的数据」），
 * 运营账号没有患者身份，调用会被鉴权拦住返回 401，前端拦截器随即清 token 跳登录页 ——
 * 表现就是「点开血糖分析又掉回登录页」。运营端看的是全平台聚合，走 `/admin/glucose/*`。
 */

export function fetchGlucoseSummary(days = 30): Promise<GlucoseSummary> {
  return get<GlucoseSummary>('/admin/glucose/summary', { days })
}

export function fetchGlucoseTrend(days = 30): Promise<GlucoseTrendPoint[]> {
  return get<GlucoseTrendPoint[]>('/admin/glucose/trend', { days })
}

export function fetchHourlyDistribution(days = 30): Promise<HourlyDistribution[]> {
  return get<HourlyDistribution[]>('/admin/glucose/hourly-distribution', { days })
}

export function fetchPeriodDistribution(days = 30): Promise<PeriodDistribution[]> {
  return get<PeriodDistribution[]>('/admin/glucose/period-distribution', { days })
}

/** 运营端区间分布（真实接口） */
export function fetchAdminGlucoseDistribution(days = 7): Promise<GlucoseBucketCount[]> {
  return get<GlucoseBucketCount[]>('/admin/dashboard/glucose-distribution', { days })
}

/**
 * 区间分布兼容获取：
 * 优先运营端接口；若尚未提供，则用 summary 的 TIR/TBR/TAR 估算三段计数。
 */
export async function fetchGlucoseBuckets(days = 7): Promise<GlucoseBucket[]> {
  try {
    const buckets = await get<GlucoseBucket[]>('/admin/dashboard/glucose-distribution', { days }, { silent: true })
    if (Array.isArray(buckets) && buckets.length > 0) return buckets
  } catch {
    // 运营端接口暂未实现，走 summary 兜底
  }
  const summary = await fetchGlucoseSummary(days)
  const count = summary.count ?? 0
  return [
    { bucket: '<3.9', count: Math.round(count * (summary.tbr ?? 0)) },
    { bucket: '3.9-10.0', count: Math.round(count * (summary.tir ?? 0)) },
    { bucket: '>10.0', count: Math.round(count * (summary.tar ?? 0)) },
  ]
}

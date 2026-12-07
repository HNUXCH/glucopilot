<script setup lang="ts">
import { computed, ref, useId, watch } from 'vue'
import AppHeader from '@/components/AppHeader.vue'
import EmptyState from '@/components/EmptyState.vue'
import { getReport } from '@/api/glucose'
import { useCountUp } from '@/composables/useCountUp'
import type { GlucoseReport, ReportType } from '@/types'
import {
  formatCv,
  formatDateRange,
  formatGlucose,
  formatPercent
} from '@/utils/format'
import { scoreLevelFromValue, scoreLevelMeta } from '@/utils/glucose'

const type = ref<ReportType>('WEEK')
const report = ref<GlucoseReport | null>(null)
const loading = ref(true)
const loadFailed = ref(false)

const periodLabel = computed(() => (type.value === 'WEEK' ? '本周' : '本月'))

const score = computed(() => report.value?.summary.score ?? 0)
const scoreLevel = computed(
  () => report.value?.summary.scoreLevel ?? scoreLevelFromValue(score.value)
)
const scoreMeta = computed(() => scoreLevelMeta(scoreLevel.value))

const scoreHint = computed(() => {
  switch (scoreLevel.value) {
    case 'EXCELLENT':
      return '血糖管理非常出色，继续保持'
    case 'GOOD':
      return '整体控制良好，细节还能更稳'
    case 'FAIR':
      return '还有提升空间，关注波动时段'
    default:
      return '建议重点关注异常血糖'
  }
})

const animatedScore = useCountUp(() => report.value?.summary.score ?? null, {
  duration: 1100,
  decimals: 0
})

const RADIUS = 74
const CIRCUMFERENCE = 2 * Math.PI * RADIUS
const dashOffset = computed(
  () => CIRCUMFERENCE * (1 - Math.min(Math.max(animatedScore.value / 100, 0), 1))
)

const gradientId = `score-grad-${useId().replace(/[^a-zA-Z0-9_-]/g, '')}`

const gradientEnd = computed(() => {
  switch (scoreLevel.value) {
    case 'EXCELLENT':
      return '#86EFAC'
    case 'GOOD':
      return '#6EE7DB'
    case 'FAIR':
      return '#FCD34D'
    default:
      return '#FCA5A5'
  }
})

interface MetricCard {
  label: string
  value: string
  unit: string
  hint: string
  icon: string
  tone: 'green' | 'primary' | 'blue' | 'amber'
}

const metrics = computed<MetricCard[]>(() => {
  const summary = report.value?.summary
  if (!summary) return []
  return [
    {
      label: 'TIR',
      value: formatPercent(summary.tir),
      unit: '',
      hint: '目标范围内时间',
      icon: 'passed',
      tone: 'green'
    },
    {
      label: 'GMI',
      value: formatGlucose(summary.gmi),
      unit: '%',
      hint: '预估糖化血红蛋白',
      icon: 'chart-trending-o',
      tone: 'primary'
    },
    {
      label: 'CV',
      value: formatCv(summary.cv),
      unit: '',
      hint: '血糖波动系数',
      icon: 'exchange',
      tone: 'blue'
    },
    {
      label: '平均血糖',
      value: formatGlucose(summary.avg),
      unit: 'mmol/L',
      hint: `共 ${summary.count} 次记录`,
      icon: 'bar-chart-o',
      tone: 'amber'
    }
  ]
})

interface InsightSection {
  key: string
  title: string
  icon: string
  tone: 'green' | 'amber' | 'primary'
  items: string[]
  empty: string
}

const sections = computed<InsightSection[]>(() => {
  const data = report.value
  return [
    {
      key: 'highlights',
      title: `${periodLabel.value}亮点`,
      icon: 'good-job-o',
      tone: 'green',
      items: data?.highlights ?? [],
      empty: '继续记录，亮点正在积累'
    },
    {
      key: 'risks',
      title: '风险提示',
      icon: 'warning-o',
      tone: 'amber',
      items: data?.risks ?? [],
      empty: '暂未发现明显风险'
    },
    {
      key: 'suggestions',
      title: '行动建议',
      icon: 'bulb-o',
      tone: 'primary',
      items: data?.suggestions ?? [],
      empty: '保持规律作息与监测'
    }
  ]
})

async function loadData(): Promise<void> {
  loading.value = true
  loadFailed.value = false
  try {
    report.value = await getReport(type.value)
  } catch {
    report.value = null
    loadFailed.value = true
  } finally {
    loading.value = false
  }
}

watch(
  type,
  () => {
    void loadData()
  },
  { immediate: true }
)
</script>

<template>
  <div class="page page--no-tab report-page">
    <AppHeader title="健康报告" back>
      <template #right>
        <span class="report-date" v-if="report">
          {{ formatDateRange(report.start, report.end) }}
        </span>
      </template>
    </AppHeader>

    <div class="report-body">
      <div class="period-tabs">
        <button
          class="period-tab"
          :class="{ 'is-active': type === 'WEEK' }"
          type="button"
          @click="type = 'WEEK'"
        >
          本周
        </button>
        <button
          class="period-tab"
          :class="{ 'is-active': type === 'MONTH' }"
          type="button"
          @click="type = 'MONTH'"
        >
          本月
        </button>
      </div>

      <div v-if="loading" class="skeleton-card gp-card">
        <van-skeleton title avatar :row="6" />
      </div>

      <template v-else>
        <div v-if="loadFailed || !report" class="gp-card empty-card">
          <EmptyState
            icon="chart-trending-o"
            title="报告生成中"
            description="需要更多血糖记录才能生成健康报告"
            action-text="重新加载"
            @action="loadData"
          />
        </div>

        <template v-else>
          <section class="score-card gp-card">
            <div class="score-card__head">
              <div>
                <p class="score-card__kicker">{{ periodLabel }}健康评分</p>
                <p class="score-card__date">
                  {{ formatDateRange(report.start, report.end) }} · 共 {{ report.summary.count }} 次记录
                </p>
              </div>
              <span class="ai-badge">
                <svg viewBox="0 0 16 16" width="11" height="11" aria-hidden="true">
                  <path
                    d="M8 1.5l1.4 4.1L13.5 7l-4.1 1.4L8 12.5 6.6 8.4 2.5 7l4.1-1.4L8 1.5z"
                    fill="currentColor"
                  />
                </svg>
                由 AI 生成
              </span>
            </div>

            <div class="score-ring">
              <svg viewBox="0 0 180 180" role="img" aria-label="综合健康评分">
                <defs>
                  <linearGradient :id="gradientId" x1="0%" y1="0%" x2="100%" y2="100%">
                    <stop offset="0%" :stop-color="scoreMeta.color" />
                    <stop offset="100%" :stop-color="gradientEnd" />
                  </linearGradient>
                </defs>
                <circle cx="90" cy="90" r="86" fill="none" stroke="#EAF4F3" stroke-width="1" stroke-dasharray="2 7" />
                <circle cx="90" cy="90" :r="RADIUS" fill="none" stroke="#EEF5F5" stroke-width="11" />
                <circle
                  class="score-ring__progress"
                  cx="90"
                  cy="90"
                  :r="RADIUS"
                  fill="none"
                  :stroke="`url(#${gradientId})`"
                  stroke-width="11"
                  stroke-linecap="round"
                  :stroke-dasharray="CIRCUMFERENCE"
                  :stroke-dashoffset="dashOffset"
                  transform="rotate(-90 90 90)"
                />
              </svg>
              <div class="score-ring__center">
                <span class="score-number num">{{ animatedScore }}</span>
                <span class="score-caption">综合评分</span>
                <span
                  class="score-level"
                  :style="{ color: scoreMeta.color, background: scoreMeta.softColor }"
                >
                  {{ scoreMeta.label }}
                </span>
              </div>
            </div>

            <p class="score-hint">{{ scoreHint }}</p>
            <div class="score-foot">
              <span><i />基于 {{ report.summary.count }} 次血糖记录</span>
              <span>{{ report.generatedBy === 'LLM' ? 'AI 深度分析' : 'AI 规则引擎' }}</span>
            </div>
          </section>

          <section class="section">
            <div class="section-head">
              <h2 class="section-title">核心指标</h2>
              <span class="section-sub">近 {{ report.summary.days }} 天</span>
            </div>
            <div class="metric-grid">
              <div
                v-for="metric in metrics"
                :key="metric.label"
                class="metric-card gp-card"
                :class="`metric-card--${metric.tone}`"
              >
                <div class="metric-card__head">
                  <span class="metric-card__label">{{ metric.label }}</span>
                  <span class="metric-card__icon">
                    <van-icon :name="metric.icon" />
                  </span>
                </div>
                <div class="metric-card__value num">
                  {{ metric.value }}
                  <em v-if="metric.unit">{{ metric.unit }}</em>
                </div>
                <p class="metric-card__hint">{{ metric.hint }}</p>
              </div>
            </div>
          </section>

          <section
            v-for="section in sections"
            :key="section.key"
            class="insight-card gp-card"
            :class="`insight-card--${section.tone}`"
          >
            <div class="insight-head">
              <span class="insight-icon">
                <van-icon :name="section.icon" />
              </span>
              <h2 class="insight-title">{{ section.title }}</h2>
              <span class="insight-count">{{ section.items.length }}</span>
            </div>
            <ul v-if="section.items.length" class="insight-list">
              <li v-for="(item, index) in section.items" :key="index">
                <span class="insight-dot" />
                <span>{{ item }}</span>
              </li>
            </ul>
            <p v-else class="insight-empty">{{ section.empty }}</p>
          </section>

          <p class="report-footer">
            报告由 AI 结合规则引擎生成，仅供健康管理参考，不替代医生诊断
          </p>
        </template>
      </template>
    </div>
  </div>
</template>

<style scoped lang="scss">
.report-body {
  padding: 12px 16px calc(26px + env(safe-area-inset-bottom, 0px));
}

.report-date {
  color: #9aafb7 !important;
  font-size: 10px !important;
  white-space: nowrap;
}

.period-tabs {
  display: flex;
  gap: 3px;
  padding: 3px;
  border-radius: 999px;
  background: #e9f1f1;
}

.period-tab {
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

.empty-card {
  margin-top: 14px;
}

.score-card {
  position: relative;
  margin-top: 14px;
  padding: 16px 16px 14px;
  overflow: hidden;

  &::before {
    content: '';
    position: absolute;
    top: -80px;
    left: 50%;
    width: 240px;
    height: 200px;
    border-radius: 50%;
    background: radial-gradient(circle, rgba(18, 181, 165, 0.06), transparent 68%);
    transform: translateX(-50%);
    pointer-events: none;
  }
}

.score-card__head {
  position: relative;
  z-index: 1;
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px;
}

.score-card__kicker {
  color: #16323a;
  font-size: 15px;
  font-weight: 600;
}

.score-card__date {
  margin-top: 3px;
  color: #9aafb7;
  font-size: 10px;
}

.ai-badge {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  flex-shrink: 0;
  padding: 4px 8px;
  border: 1px solid rgba(18, 181, 165, 0.18);
  border-radius: 999px;
  color: #0e9e91;
  background: #eefaf8;
  font-size: 9px;
  font-weight: 500;
}

.score-ring {
  position: relative;
  width: 196px;
  height: 196px;
  margin: 2px auto 0;
}

.score-ring svg {
  display: block;
  width: 100%;
  height: 100%;
}

.score-ring__progress {
  filter: drop-shadow(0 4px 8px rgba(18, 181, 165, 0.18));
  transition: stroke-dashoffset 1s cubic-bezier(0.22, 1, 0.36, 1);
}

.score-ring__center {
  position: absolute;
  inset: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
}

.score-number {
  color: #16323a;
  font-size: 52px;
  font-weight: 600;
  line-height: 1;
  letter-spacing: -2px;
}

.score-caption {
  margin-top: 4px;
  color: #9aafb7;
  font-size: 10px;
}

.score-level {
  margin-top: 7px;
  padding: 3px 10px;
  border-radius: 999px;
  font-size: 11px;
  font-weight: 600;
}

.score-hint {
  margin-top: 2px;
  color: #6b8089;
  font-size: 12px;
  text-align: center;
}

.score-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-top: 14px;
  padding: 9px 11px;
  border-radius: 11px;
  color: #9aafb7;
  background: #f7fbfb;
  font-size: 9px;
}

.score-foot span:first-child {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.score-foot i {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: #22c55e;
}

.metric-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 9px;
}

.metric-card {
  position: relative;
  padding: 13px 13px 12px;
  overflow: hidden;

  &::after {
    content: '';
    position: absolute;
    right: -18px;
    bottom: -24px;
    width: 64px;
    height: 64px;
    border-radius: 50%;
    background: var(--accent-soft);
    opacity: 0.8;
  }

  &--green {
    --accent: #22c55e;
    --accent-soft: #e9f9ef;
  }

  &--primary {
    --accent: #12b5a5;
    --accent-soft: #e7f8f5;
  }

  &--blue {
    --accent: #3b82f6;
    --accent-soft: #eaf2fe;
  }

  &--amber {
    --accent: #f59e0b;
    --accent-soft: #fef4e6;
  }
}

.metric-card__head {
  position: relative;
  z-index: 1;
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.metric-card__label {
  color: #6b8089;
  font-size: 11px;
  font-weight: 500;
}

.metric-card__icon {
  display: grid;
  place-items: center;
  width: 22px;
  height: 22px;
  border-radius: 7px;
  color: var(--accent);
  background: var(--accent-soft);
  font-size: 12px;
}

.metric-card__value {
  position: relative;
  z-index: 1;
  margin-top: 8px;
  color: #16323a;
  font-size: 24px;
  font-weight: 600;
  line-height: 1.1;

  em {
    margin-left: 2px;
    color: #9aafb7;
    font-size: 9px;
    font-style: normal;
    font-weight: 500;
  }
}

.metric-card__hint {
  position: relative;
  z-index: 1;
  margin-top: 3px;
  color: #b2c3c9;
  font-size: 9px;
}

.insight-card {
  margin-top: 12px;
  padding: 15px 16px;
  border-left: 3px solid var(--tone);

  &--green {
    --tone: #22c55e;
    --tone-soft: #e9f9ef;
  }

  &--amber {
    --tone: #f59e0b;
    --tone-soft: #fef4e6;
  }

  &--primary {
    --tone: #12b5a5;
    --tone-soft: #e7f8f5;
  }
}

.insight-head {
  display: flex;
  align-items: center;
  gap: 8px;
}

.insight-icon {
  display: grid;
  place-items: center;
  width: 26px;
  height: 26px;
  border-radius: 9px;
  color: var(--tone);
  background: var(--tone-soft);
  font-size: 14px;
}

.insight-title {
  color: #16323a;
  font-size: 14px;
  font-weight: 600;
}

.insight-count {
  display: grid;
  place-items: center;
  min-width: 18px;
  height: 18px;
  margin-left: auto;
  padding: 0 5px;
  border-radius: 999px;
  color: var(--tone);
  background: var(--tone-soft);
  font-size: 9px;
  font-weight: 600;
}

.insight-list {
  margin-top: 10px;

  li {
    position: relative;
    display: flex;
    align-items: flex-start;
    gap: 7px;
    padding: 5px 0;
    color: #4d666f;
    font-size: 12px;
    line-height: 1.6;
  }
}

.insight-dot {
  flex-shrink: 0;
  width: 5px;
  height: 5px;
  margin-top: 7px;
  border-radius: 50%;
  background: var(--tone);
  opacity: 0.8;
}

.insight-empty {
  margin-top: 10px;
  color: #b2c3c9;
  font-size: 11px;
}

.report-footer {
  margin: 18px 0 0;
  color: #b2c3c9;
  font-size: 9px;
  line-height: 1.6;
  text-align: center;
}
</style>

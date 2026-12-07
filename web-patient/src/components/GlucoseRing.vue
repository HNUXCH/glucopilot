<script setup lang="ts">
import { computed, useId } from 'vue'
import type { GlucoseLevel } from '@/types'
import {
  gaugeProgress,
  levelMeta,
  resolveLevel,
  tirProgress
} from '@/utils/glucose'
import { formatPercent, formatRelative, formatGlucose } from '@/utils/format'
import { useCountUp } from '@/composables/useCountUp'
import GlucoseLevelTag from './GlucoseLevelTag.vue'

const props = withDefaults(
  defineProps<{
    value: number | null
    level?: GlucoseLevel | null
    tir?: number | null
    targetLow?: number
    targetHigh?: number
    measuredAt?: string | null
  }>(),
  {
    level: null,
    tir: null,
    targetLow: 3.9,
    targetHigh: 10,
    measuredAt: null
  }
)

const RADIUS = 86
const CENTER = 110
const CIRCUMFERENCE = 2 * Math.PI * RADIUS

const currentLevel = computed<GlucoseLevel | null>(() => {
  if (props.level) return props.level
  if (props.value === null || !Number.isFinite(props.value)) return null
  return resolveLevel(props.value, props.targetLow, props.targetHigh)
})

const meta = computed(() => (currentLevel.value ? levelMeta(currentLevel.value) : null))

const gradient = computed(() => {
  switch (currentLevel.value) {
    case 'LOW':
      return { start: '#3B82F6', end: '#60A5FA' }
    case 'HIGH':
      return { start: '#F59E0B', end: '#FBBF24' }
    case 'VERY_HIGH':
      return { start: '#EF4444', end: '#F87171' }
    default:
      return { start: '#12B5A5', end: '#38D9C0' }
  }
})

const progress = computed(() => {
  if (props.tir !== null && props.tir !== undefined) return tirProgress(props.tir)
  return gaugeProgress(props.value)
})

const dashOffset = computed(() => CIRCUMFERENCE * (1 - progress.value))

const marker = computed(() => {
  const angle = ((progress.value * 360 - 90) * Math.PI) / 180
  return {
    x: CENTER + RADIUS * Math.cos(angle),
    y: CENTER + RADIUS * Math.sin(angle)
  }
})

const gradientId = `ring-grad-${useId().replace(/[^a-zA-Z0-9_-]/g, '')}`
const innerId = `ring-inner-${useId().replace(/[^a-zA-Z0-9_-]/g, '')}`

const animatedValue = useCountUp(() => props.value, { duration: 1000, decimals: 1 })
const valueText = computed(() =>
  props.value === null ? '--' : formatGlucose(animatedValue.value)
)

const footLeft = computed(() => {
  if (props.tir !== null && props.tir !== undefined) {
    return `目标区间达标率 ${formatPercent(props.tir)}`
  }
  return meta.value ? `当前血糖${meta.value.label}` : '等待首次测量'
})

const relativeTime = computed(() =>
  props.measuredAt ? `${formatRelative(props.measuredAt)}测量` : '暂无测量记录'
)
</script>

<template>
  <div
    class="glucose-ring"
    :style="{ '--ring-color': gradient.start, '--ring-soft': meta?.softColor ?? '#E7F8F5' }"
  >
    <div class="glucose-ring__chart">
      <svg viewBox="0 0 220 220" role="img" aria-label="目标区间达标进度">
        <defs>
          <linearGradient :id="gradientId" x1="0%" y1="0%" x2="100%" y2="100%">
            <stop offset="0%" :stop-color="gradient.start" />
            <stop offset="100%" :stop-color="gradient.end" />
          </linearGradient>
          <radialGradient :id="innerId">
            <stop offset="0%" :stop-color="gradient.start" stop-opacity="0.07" />
            <stop offset="75%" :stop-color="gradient.end" stop-opacity="0.02" />
            <stop offset="100%" :stop-color="gradient.end" stop-opacity="0" />
          </radialGradient>
        </defs>

        <circle :cx="CENTER" :cy="CENTER" r="99" fill="none" stroke="#EAF4F3" stroke-width="1" stroke-dasharray="2 7" opacity="0.8" />
        <circle :cx="CENTER" :cy="CENTER" :r="RADIUS - 22" :fill="`url(#${innerId})`" />
        <circle
          :cx="CENTER"
          :cy="CENTER"
          :r="RADIUS"
          fill="none"
          stroke="#EAF3F3"
          :stroke-width="13"
          stroke-linecap="round"
        />
        <circle
          class="glucose-ring__progress"
          :cx="CENTER"
          :cy="CENTER"
          :r="RADIUS"
          fill="none"
          :stroke="`url(#${gradientId})`"
          :stroke-width="13"
          stroke-linecap="round"
          :stroke-dasharray="CIRCUMFERENCE"
          :stroke-dashoffset="dashOffset"
          :transform="`rotate(-90 ${CENTER} ${CENTER})`"
        />
        <circle
          v-if="progress > 0.01"
          :cx="marker.x"
          :cy="marker.y"
          r="6"
          fill="#fff"
          :stroke="gradient.start"
          stroke-width="3"
          class="glucose-ring__marker"
        />
      </svg>

      <div class="glucose-ring__center">
        <div class="glucose-ring__value-row">
          <span class="glucose-ring__value num">{{ valueText }}</span>
          <span class="glucose-ring__unit">mmol/L</span>
        </div>
        <GlucoseLevelTag v-if="currentLevel" :level="currentLevel" size="md" class="glucose-ring__tag" />
        <span class="glucose-ring__target">
          目标 {{ targetLow.toFixed(1) }} – {{ targetHigh.toFixed(1) }}
        </span>
      </div>
    </div>

    <div class="glucose-ring__foot">
      <span class="glucose-ring__foot-left">
        <i class="glucose-ring__dot" />
        {{ footLeft }}
      </span>
      <span class="glucose-ring__time">{{ relativeTime }}</span>
    </div>
  </div>
</template>

<style scoped lang="scss">
.glucose-ring {
  display: flex;
  flex-direction: column;
  align-items: center;
}

.glucose-ring__chart {
  position: relative;
  width: 224px;
  height: 224px;
}

.glucose-ring__chart svg {
  display: block;
  width: 100%;
  height: 100%;
  overflow: visible;
}

.glucose-ring__progress {
  filter: drop-shadow(0 4px 7px rgba(18, 181, 165, 0.18));
  transition: stroke-dashoffset 0.9s cubic-bezier(0.22, 1, 0.36, 1);
}

.glucose-ring__marker {
  filter: drop-shadow(0 2px 4px rgba(12, 74, 74, 0.14));
}

.glucose-ring__center {
  position: absolute;
  inset: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding-top: 2px;
  pointer-events: none;
}

.glucose-ring__value-row {
  display: flex;
  align-items: baseline;
  gap: 4px;
}

.glucose-ring__value {
  color: #16323a;
  font-size: 48px;
  font-weight: 600;
  line-height: 1;
  letter-spacing: -1.8px;
}

.glucose-ring__unit {
  color: #9aafb7;
  font-size: 11px;
  font-weight: 500;
  letter-spacing: 0.2px;
}

.glucose-ring__tag {
  margin-top: 9px;
}

.glucose-ring__target {
  margin-top: 7px;
  color: #9aafb7;
  font-size: 10px;
  letter-spacing: 0.2px;
}

.glucose-ring__foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  width: 100%;
  max-width: 290px;
  margin-top: 12px;
  padding: 9px 12px;
  border-radius: 12px;
  background: #f7fbfb;
  color: #6b8089;
  font-size: 10px;
}

.glucose-ring__foot-left {
  display: inline-flex;
  align-items: center;
  gap: 5px;
}

.glucose-ring__dot {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: var(--ring-color);
}

.glucose-ring__time {
  color: #9aafb7;
  white-space: nowrap;
}
</style>

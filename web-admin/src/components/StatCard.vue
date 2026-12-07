<template>
  <section class="stat-card" :class="`stat-card--${tone}`">
    <template v-if="loading">
      <div class="stat-card__skeleton">
        <span class="skeleton-block skeleton-icon" />
        <span class="skeleton-block skeleton-label" />
        <span class="skeleton-block skeleton-value" />
        <span class="skeleton-block skeleton-hint" />
      </div>
    </template>
    <template v-else>
      <div class="stat-card__top">
        <div class="stat-card__identity">
          <div v-if="icon" class="stat-card__icon">
            <el-icon :size="19"><component :is="icon" /></el-icon>
          </div>
          <span class="stat-card__label">{{ label }}</span>
        </div>
        <div class="stat-card__visual">
          <slot name="visual">
            <div v-if="spark && spark.length > 1" class="stat-card__spark">
              <svg viewBox="0 0 88 34" preserveAspectRatio="none" aria-hidden="true">
                <defs>
                  <linearGradient :id="gradientId" x1="0" y1="0" x2="0" y2="1">
                    <stop offset="0%" stop-color="currentColor" stop-opacity="0.26" />
                    <stop offset="100%" stop-color="currentColor" stop-opacity="0.01" />
                  </linearGradient>
                </defs>
                <path :d="sparkAreaPath" :fill="`url(#${gradientId})`" />
                <polyline
                  :points="sparkLinePoints"
                  fill="none"
                  stroke="currentColor"
                  stroke-width="1.8"
                  stroke-linecap="round"
                  stroke-linejoin="round"
                />
                <circle
                  v-if="lastSparkPoint"
                  :cx="lastSparkPoint.x"
                  :cy="lastSparkPoint.y"
                  r="2.4"
                  fill="#fff"
                  stroke="currentColor"
                  stroke-width="1.6"
                />
              </svg>
            </div>
            <div v-else-if="ring" class="stat-card__ring" :title="ring.label">
              <svg viewBox="0 0 48 48" aria-hidden="true">
                <circle class="ring-track" cx="24" cy="24" r="19" />
                <circle
                  class="ring-value"
                  cx="24"
                  cy="24"
                  r="19"
                  :stroke-dasharray="`${ringDash} 119.4`"
                />
              </svg>
              <span class="stat-card__ring-text">
                {{ Math.round(ring.percent) }}<i>%</i>
              </span>
            </div>
          </slot>
        </div>
      </div>
      <div class="stat-card__value-row">
        <span class="stat-card__value" :class="{ 'is-empty': value === null }">{{ formattedValue }}</span>
        <span v-if="suffix && value !== null" class="stat-card__suffix">{{ suffix }}</span>
      </div>
      <div class="stat-card__meta">
        <span v-if="trendText" class="stat-card__trend" :class="`stat-card__trend--${trendTone}`">
          <span class="stat-card__trend-arrow">{{ trendArrow }}</span>
          {{ trendText }}
        </span>
        <span v-if="hint" class="stat-card__hint">{{ hint }}</span>
      </div>
    </template>
  </section>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, ref, useId, watch, type Component } from 'vue'
import { formatNumber } from '@/utils/format'

type Tone = 'primary' | 'info' | 'warning' | 'danger' | 'success' | 'violet'
type TrendTone = 'up' | 'down' | 'flat'

interface RingConfig {
  percent: number
  label: string
}

interface Props {
  label: string
  value: number | null
  suffix?: string
  icon?: Component
  tone?: Tone
  hint?: string
  precision?: number
  trendText?: string
  trendTone?: TrendTone
  spark?: number[]
  ring?: RingConfig
  loading?: boolean
}

const props = withDefaults(defineProps<Props>(), {
  suffix: '',
  tone: 'primary',
  hint: '',
  precision: 0,
  trendText: '',
  trendTone: 'flat',
  spark: undefined,
  ring: undefined,
  icon: undefined,
  loading: false,
})

const gradientId = `gp-spark-${useId().replace(/[^a-zA-Z0-9_-]/g, '')}`

const animatedValue = ref<number | null>(props.value)
let animationFrame = 0

watch(
  () => props.value,
  (next, previous) => {
    cancelAnimationFrame(animationFrame)
    if (next == null) {
      animatedValue.value = null
      return
    }
    const from = previous ?? 0
    const duration = 520
    const startedAt = performance.now()

    const tick = (now: number) => {
      const progress = Math.min(1, (now - startedAt) / duration)
      const eased = 1 - Math.pow(1 - progress, 3)
      animatedValue.value = from + (next - from) * eased
      if (progress < 1) {
        animationFrame = requestAnimationFrame(tick)
      }
    }
    animationFrame = requestAnimationFrame(tick)
  },
  { immediate: true },
)

onBeforeUnmount(() => cancelAnimationFrame(animationFrame))

const formattedValue = computed(() => {
  if (animatedValue.value == null) return '—'
  return formatNumber(animatedValue.value, props.precision)
})

const trendArrow = computed(() => {
  if (props.trendTone === 'up') return '↑'
  if (props.trendTone === 'down') return '↓'
  return '→'
})

const sparkPoints = computed(() => props.spark ?? [])

const sparkCoords = computed(() => {
  const data = sparkPoints.value
  if (data.length < 2) return [] as Array<{ x: number; y: number }>
  const width = 88
  const height = 34
  const padding = 3
  const min = Math.min(...data)
  const max = Math.max(...data)
  const span = max - min || 1
  return data.map((value, index) => ({
    x: (index / (data.length - 1)) * width,
    y: height - padding - ((value - min) / span) * (height - padding * 2),
  }))
})

const sparkLinePoints = computed(() =>
  sparkCoords.value.map((point) => `${point.x.toFixed(1)},${point.y.toFixed(1)}`).join(' '),
)

const sparkAreaPath = computed(() => {
  const coords = sparkCoords.value
  if (coords.length === 0) return ''
  const line = coords.map((point) => `${point.x.toFixed(1)},${point.y.toFixed(1)}`).join(' L')
  return `M0,34 L${line} L88,34 Z`
})

const lastSparkPoint = computed(() => {
  const coords = sparkCoords.value
  return coords.length > 0 ? coords[coords.length - 1] : null
})

const ringDash = computed(() => {
  const percent = Math.min(100, Math.max(0, props.ring?.percent ?? 0))
  return (percent / 100) * 119.4
})
</script>

<style scoped lang="scss">
.stat-card {
  --tone: var(--gp-primary);
  --tone-soft: var(--gp-primary-light);

  position: relative;
  min-width: 0;
  padding: 18px 18px 16px;
  overflow: hidden;
  background: var(--gp-card);
  border: 1px solid var(--gp-border);
  border-radius: var(--gp-radius-card);
  box-shadow: var(--gp-shadow-card);
  transition:
    box-shadow 0.25s var(--gp-ease),
    transform 0.25s var(--gp-ease),
    border-color 0.25s var(--gp-ease);

  &::after {
    position: absolute;
    top: -46px;
    right: -34px;
    width: 128px;
    height: 128px;
    pointer-events: none;
    content: '';
    background: radial-gradient(circle, var(--tone-soft) 0%, transparent 68%);
    opacity: 0.75;
  }

  &:hover {
    border-color: color-mix(in srgb, var(--tone) 26%, var(--gp-border));
    box-shadow: var(--gp-shadow-hover);
    transform: translateY(-2px);
  }

  &--primary {
    --tone: #12b5a5;
    --tone-soft: #e6f7f5;
  }

  &--info {
    --tone: #3b82f6;
    --tone-soft: #ebf3fe;
  }

  &--warning {
    --tone: #f59e0b;
    --tone-soft: #fef5e6;
  }

  &--danger {
    --tone: #ef4444;
    --tone-soft: #fdecec;
  }

  &--success {
    --tone: #22c55e;
    --tone-soft: #e9faef;
  }

  &--violet {
    --tone: #8b5cf6;
    --tone-soft: #f2edfe;
  }

  &__top {
    display: flex;
    align-items: flex-start;
    justify-content: space-between;
    gap: 12px;
  }

  &__identity {
    display: flex;
    align-items: center;
    gap: 10px;
    min-width: 0;
  }

  &__icon {
    display: grid;
    flex-shrink: 0;
    width: 38px;
    height: 38px;
    color: var(--tone);
    background: var(--tone-soft);
    border: 1px solid color-mix(in srgb, var(--tone) 14%, transparent);
    border-radius: 11px;
    place-items: center;
  }

  &__label {
    overflow: hidden;
    color: var(--gp-text-secondary);
    font-size: 13px;
    font-weight: 500;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  &__visual {
    display: flex;
    align-items: center;
    justify-content: flex-end;
    flex-shrink: 0;
    min-width: 0;
    height: 40px;
    color: var(--tone);
  }

  &__spark {
    width: 88px;
    height: 34px;

    svg {
      display: block;
      width: 100%;
      height: 100%;
      overflow: visible;
    }
  }

  &__ring {
    position: relative;
    width: 46px;
    height: 46px;

    svg {
      display: block;
      width: 100%;
      height: 100%;
      transform: rotate(-90deg);
    }

    .ring-track {
      fill: none;
      stroke: #eef2f6;
      stroke-width: 4;
    }

    .ring-value {
      fill: none;
      stroke: var(--tone);
      stroke-width: 4;
      stroke-linecap: round;
      transition: stroke-dasharray 0.6s var(--gp-ease);
    }
  }

  &__ring-text {
    position: absolute;
    inset: 0;
    display: flex;
    align-items: center;
    justify-content: center;
    color: var(--gp-text);
    font-size: 12px;
    font-weight: 700;
    font-variant-numeric: tabular-nums;

    i {
      margin-left: 1px;
      color: var(--gp-text-muted);
      font-size: 8px;
      font-style: normal;
      font-weight: 500;
    }
  }

  &__value-row {
    display: flex;
    align-items: baseline;
    gap: 5px;
    margin-top: 14px;
    min-height: 40px;
  }

  &__value {
    color: var(--gp-text);
    font-size: 30px;
    font-weight: 700;
    line-height: 1.15;
    letter-spacing: -0.025em;
    font-variant-numeric: tabular-nums;

    &.is-empty {
      color: #b9c5d2;
      font-size: 22px;
      font-weight: 500;
      letter-spacing: 0;
    }
  }

  &__suffix {
    color: var(--gp-text-muted);
    font-size: 12px;
    font-weight: 500;
  }

  &__meta {
    display: flex;
    align-items: center;
    gap: 8px;
    min-height: 20px;
    margin-top: 6px;
    font-size: 12px;
    line-height: 1.5;
  }

  &__trend {
    display: inline-flex;
    align-items: center;
    gap: 2px;
    flex-shrink: 0;
    font-weight: 600;
    font-variant-numeric: tabular-nums;

    &--up {
      color: var(--gp-success);
    }

    &--down {
      color: var(--gp-danger);
    }

    &--flat {
      color: var(--gp-text-muted);
    }
  }

  &__trend-arrow {
    font-size: 11px;
  }

  &__hint {
    overflow: hidden;
    color: var(--gp-text-muted);
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  &__skeleton {
    display: flex;
    flex-direction: column;
    gap: 10px;
  }

  .skeleton-block {
    display: block;
    background: linear-gradient(90deg, #f2f5f8 25%, #f8fafc 37%, #f2f5f8 63%);
    background-size: 400% 100%;
    border-radius: 6px;
    animation: gp-shimmer 1.4s ease infinite;
  }

  .skeleton-icon {
    width: 38px;
    height: 38px;
    border-radius: 11px;
  }

  .skeleton-label {
    width: 72px;
    height: 12px;
  }

  .skeleton-value {
    width: 120px;
    height: 28px;
    margin-top: 4px;
  }

  .skeleton-hint {
    width: 88px;
    height: 11px;
  }
}

@media (max-width: 1280px) {
  .stat-card {
    &__value {
      font-size: 27px;
    }

    &__spark {
      width: 64px;
    }
  }
}
</style>

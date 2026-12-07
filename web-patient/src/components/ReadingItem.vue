<script setup lang="ts">
import { computed } from 'vue'
import type { GlucoseReading } from '@/types'
import {
  GLUCOSE_UNIT,
  levelMeta,
  periodLabel,
  readingLevel
} from '@/utils/glucose'
import { dayjs, formatDate, formatGlucose, formatTime } from '@/utils/format'
import GlucoseLevelTag from './GlucoseLevelTag.vue'

const props = withDefaults(
  defineProps<{
    reading: GlucoseReading
    targetLow?: number
    targetHigh?: number
  }>(),
  {
    targetLow: 3.9,
    targetHigh: 10
  }
)

const level = computed(() =>
  readingLevel(props.reading, props.targetLow, props.targetHigh)
)
const meta = computed(() => levelMeta(level.value))

const timeLabel = computed(() => {
  const measured = dayjs(props.reading.measuredAt)
  if (!measured.isValid()) return '--'
  return measured.isSame(dayjs(), 'day')
    ? formatTime(props.reading.measuredAt)
    : formatDate(props.reading.measuredAt, 'M/D HH:mm')
})

const sourceLabel = computed(() => {
  switch (props.reading.source) {
    case 'DEVICE':
      return '设备'
    case 'MANUAL':
      return '手动'
    default:
      return props.reading.source || '记录'
  }
})
</script>

<template>
  <article
    class="reading-item"
    :style="{ '--level': meta.color, '--level-soft': meta.softColor }"
  >
    <span class="reading-item__bar" />
    <div class="reading-item__row">
      <div class="reading-item__value">
        <span class="reading-item__number num">{{ formatGlucose(reading.value) }}</span>
        <span class="reading-item__unit">{{ GLUCOSE_UNIT }}</span>
      </div>
      <div class="reading-item__meta">
        <div class="reading-item__tags">
          <GlucoseLevelTag :level="level" />
          <span class="reading-item__period">{{ periodLabel(reading.period) }}</span>
        </div>
        <p v-if="reading.note" class="reading-item__note">
          <van-icon name="notes-o" size="10" />
          {{ reading.note }}
        </p>
      </div>
      <div class="reading-item__side">
        <span class="reading-item__time num">{{ timeLabel }}</span>
        <span class="reading-item__source">{{ sourceLabel }}</span>
      </div>
    </div>
  </article>
</template>

<style scoped lang="scss">
.reading-item {
  position: relative;
  padding: 13px 13px 13px 17px;
  border-radius: 14px;
  background: #fff;
  box-shadow: 0 4px 14px rgba(12, 74, 74, 0.05);
  overflow: hidden;
  transition: transform 0.18s ease;

  &:active {
    transform: scale(0.99);
  }
}

.reading-item__bar {
  position: absolute;
  left: 0;
  top: 11px;
  bottom: 11px;
  width: 4px;
  border-radius: 0 4px 4px 0;
  background: var(--level);
}

.reading-item__row {
  display: flex;
  align-items: center;
  gap: 10px;
}

.reading-item__value {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  flex-shrink: 0;
  min-width: 74px;
}

.reading-item__number {
  color: #16323a;
  font-size: 24px;
  font-weight: 600;
  line-height: 1.05;
  letter-spacing: -0.4px;
}

.reading-item__unit {
  margin-top: 1px;
  color: #9aafb7;
  font-size: 9px;
  letter-spacing: 0.2px;
}

.reading-item__meta {
  flex: 1;
  min-width: 0;
}

.reading-item__tags {
  display: flex;
  align-items: center;
  gap: 6px;
}

.reading-item__period {
  padding: 2px 7px;
  border-radius: 999px;
  color: #6b8089;
  background: #f3f7f8;
  font-size: 10px;
  white-space: nowrap;
}

.reading-item__note {
  display: flex;
  align-items: center;
  gap: 3px;
  margin-top: 4px;
  overflow: hidden;
  color: #9aafb7;
  font-size: 10px;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.reading-item__side {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 2px;
  flex-shrink: 0;
}

.reading-item__time {
  color: #6b8089;
  font-size: 11px;
  font-weight: 500;
  white-space: nowrap;
}

.reading-item__source {
  color: #b2c3c9;
  font-size: 9px;
}
</style>

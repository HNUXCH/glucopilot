<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { showSuccessToast, showToast } from 'vant'
import AppHeader from '@/components/AppHeader.vue'
import GlucoseLevelTag from '@/components/GlucoseLevelTag.vue'
import { createReading } from '@/api/glucose'
import { usePatientStore } from '@/stores/patient'
import type { GlucoseLevel, GlucosePeriod } from '@/types'
import {
  PERIOD_OPTIONS,
  gaugeProgress,
  levelMeta,
  resolveLevel
} from '@/utils/glucose'
import { clamp, dayjs, formatDate, toIsoLocal } from '@/utils/format'

const router = useRouter()
const patient = usePatientStore()

const valueText = ref('')
const showKeyboard = ref(false)
const period = ref<GlucosePeriod>('FASTING')
const measuredAt = ref(dayjs())
const note = ref('')
const submitting = ref(false)

const showPicker = ref(false)
const pickerValues = ref<string[]>([
  dayjs().format('YYYY-MM-DD'),
  dayjs().format('HH'),
  dayjs().format('mm')
])

const numericValue = computed(() => {
  const parsed = Number.parseFloat(valueText.value)
  return Number.isFinite(parsed) ? parsed : Number.NaN
})

const isValidValue = computed(
  () => Number.isFinite(numericValue.value) && numericValue.value >= 1 && numericValue.value <= 33.3
)

const level = computed<GlucoseLevel | null>(() =>
  isValidValue.value
    ? resolveLevel(numericValue.value, patient.targetLow, patient.targetHigh)
    : null
)

const meta = computed(() => (level.value ? levelMeta(level.value) : null))

const displayValue = computed(() => {
  if (!valueText.value) return '0.0'
  const parsed = Number.parseFloat(valueText.value)
  return Number.isFinite(parsed) ? parsed.toFixed(1) : valueText.value
})

const markerLeft = computed(() => `${gaugeProgress(numericValue.value) * 100}%`)

const bandStyle = computed(() => {
  const left = clamp(((patient.targetLow - 2) / 16) * 100, 0, 100)
  const right = clamp(((patient.targetHigh - 2) / 16) * 100, 0, 100)
  return {
    left: `${left}%`,
    width: `${Math.max(right - left, 3)}%`
  }
})

const minuteOptions = Array.from({ length: 60 }, (_, index) => {
  const value = String(index).padStart(2, '0')
  return { text: value, value }
})

const hourOptions = Array.from({ length: 24 }, (_, index) => {
  const value = String(index).padStart(2, '0')
  return { text: value, value }
})

const dateOptions = computed(() =>
  Array.from({ length: 30 }, (_, index) => {
    const date = dayjs().subtract(index, 'day')
    const text =
      index === 0
        ? '今天'
        : index === 1
          ? '昨天'
          : date.format('M月D日 ddd')
    return { text, value: date.format('YYYY-MM-DD') }
  })
)

const pickerColumns = computed(() => [dateOptions.value, hourOptions, minuteOptions])

function openPicker(): void {
  pickerValues.value = [
    measuredAt.value.format('YYYY-MM-DD'),
    measuredAt.value.format('HH'),
    measuredAt.value.format('mm')
  ]
  showPicker.value = true
}

function onPickerConfirm(event: { selectedValues: Array<string | number> }): void {
  const [dateValue, hourValue, minuteValue] = event.selectedValues.map(String)
  const next = dayjs(`${dateValue}T${hourValue}:${minuteValue}:00`)
  if (next.isValid()) measuredAt.value = next
  showPicker.value = false
}

async function submit(): Promise<void> {
  if (!isValidValue.value) {
    showToast({ message: '请输入 1.0 - 33.3 之间的血糖值', position: 'bottom' })
    return
  }
  if (submitting.value) return

  submitting.value = true
  showKeyboard.value = false
  try {
    await createReading({
      value: Math.round(numericValue.value * 10) / 10,
      measuredAt: toIsoLocal(measuredAt.value),
      period: period.value,
      note: note.value.trim() || undefined
    })
    showSuccessToast('记录成功 · +10 积分')
    const historyState = window.history.state as { back?: string | null } | null
    if (historyState?.back) router.back()
    else void router.replace('/records')
  } catch {
    showToast({ message: '保存失败，请稍后重试', position: 'bottom' })
  } finally {
    submitting.value = false
  }
}

onMounted(() => {
  if (!patient.profile) {
    void patient.loadProfile().catch(() => {
      // 目标区间使用默认值即可
    })
  }
})
</script>

<template>
  <div class="page page--no-tab record-create">
    <AppHeader title="记录血糖" back />

    <div class="create-body">
      <section class="value-card gp-card">
        <div class="value-card__head">
          <span class="value-card__label">血糖值</span>
          <span class="value-card__unit-label">mmol/L</span>
        </div>

        <button class="value-display" type="button" @click="showKeyboard = true">
          <span class="value-display__number num">{{ displayValue }}</span>
          <span class="value-display__unit">mmol/L</span>
        </button>

        <div class="value-status">
          <GlucoseLevelTag v-if="level" :level="level" size="md" />
          <span v-if="meta" class="value-status__advice">{{ meta.advice }}</span>
          <span v-else class="value-status__placeholder">点击上方数字，用键盘输入</span>
        </div>

        <div class="scale">
          <div class="scale__track">
            <span class="scale__band" :style="bandStyle" />
            <span
              v-if="isValidValue"
              class="scale__marker"
              :style="{ left: markerLeft, background: meta?.color ?? '#12B5A5' }"
            />
          </div>
          <div class="scale__labels">
            <span>2.0</span>
            <span>目标 {{ patient.targetLow.toFixed(1) }} - {{ patient.targetHigh.toFixed(1) }}</span>
            <span>18.0</span>
          </div>
        </div>
      </section>

      <section class="section">
        <div class="section-head">
          <h2 class="section-title">测量时段</h2>
          <span class="section-sub">选择最接近的场景</span>
        </div>
        <div class="period-grid">
          <button
            v-for="item in PERIOD_OPTIONS"
            :key="item.value"
            class="period-chip"
            :class="{ 'is-active': period === item.value }"
            type="button"
            @click="period = item.value"
          >
            {{ item.label }}
          </button>
        </div>
      </section>

      <section class="form-card gp-card">
        <button class="form-row" type="button" @click="openPicker">
          <span class="form-row__icon form-row__icon--mint">
            <van-icon name="calendar-o" />
          </span>
          <span class="form-row__text">
            <span class="form-row__label">测量时间</span>
            <span class="form-row__value">{{ formatDate(measuredAt, 'M月D日 HH:mm') }}</span>
          </span>
          <van-icon name="arrow" size="12" class="form-row__arrow" />
        </button>

        <div class="form-divider" />

        <div class="note-block">
          <div class="note-block__head">
            <span class="form-row__icon form-row__icon--blue">
              <van-icon name="notes-o" />
            </span>
            <span class="form-row__label">备注</span>
          </div>
          <van-field
            v-model="note"
            type="textarea"
            rows="3"
            maxlength="60"
            show-word-limit
            class="note-field"
            placeholder="记录饮食、运动或身体感受（选填）"
          />
        </div>
      </section>

      <div class="submit-bar">
        <van-button
          block
          round
          type="primary"
          :loading="submitting"
          :disabled="!isValidValue || submitting"
          @click="submit"
        >
          保存记录
        </van-button>
        <p class="submit-tip">提交后可获得 10 积分，积分可在积分商城兑换好物</p>
      </div>
    </div>

    <van-number-keyboard
      v-model="valueText"
      :show="showKeyboard"
      theme="custom"
      extra-key="."
      close-button-text="完成"
      :maxlength="4"
      @close="showKeyboard = false"
    />

    <van-popup v-model:show="showPicker" position="bottom" round>
      <van-picker
        v-model="pickerValues"
        :columns="pickerColumns"
        title="测量时间"
        @confirm="onPickerConfirm"
        @cancel="showPicker = false"
      />
    </van-popup>
  </div>
</template>

<style scoped lang="scss">
.create-body {
  padding: 14px 16px calc(24px + env(safe-area-inset-bottom, 0px));
}

.value-card {
  position: relative;
  padding: 16px 16px 14px;
  overflow: hidden;

  &::after {
    content: '';
    position: absolute;
    top: -54px;
    right: -42px;
    width: 140px;
    height: 140px;
    border-radius: 50%;
    background: radial-gradient(circle, rgba(18, 181, 165, 0.08), transparent 70%);
    pointer-events: none;
  }
}

.value-card__head {
  position: relative;
  z-index: 1;
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.value-card__label {
  color: #16323a;
  font-size: 14px;
  font-weight: 600;
}

.value-card__unit-label {
  color: #9aafb7;
  font-size: 10px;
}

.value-display {
  display: flex;
  align-items: baseline;
  justify-content: center;
  gap: 6px;
  width: 100%;
  margin-top: 2px;
  padding: 8px 0 2px;
  border: none;
  background: transparent;
}

.value-display__number {
  color: #16323a;
  font-size: 62px;
  font-weight: 600;
  line-height: 1.05;
  letter-spacing: -2.5px;
  text-shadow: 0 6px 18px rgba(12, 74, 74, 0.06);
}

.value-display__unit {
  color: #9aafb7;
  font-size: 12px;
}

.value-status {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  min-height: 24px;
  margin-top: 2px;
  text-align: center;
}

.value-status__advice {
  color: #6b8089;
  font-size: 10px;
}

.value-status__placeholder {
  color: #b2c3c9;
  font-size: 10px;
}

.scale {
  margin-top: 18px;
}

.scale__track {
  position: relative;
  height: 8px;
  border-radius: 999px;
  background: #edf3f4;
  overflow: visible;
}

.scale__band {
  position: absolute;
  top: 0;
  bottom: 0;
  border-radius: 999px;
  background: linear-gradient(90deg, rgba(34, 197, 94, 0.28), rgba(34, 197, 94, 0.16));
  border-left: 1px dashed rgba(34, 197, 94, 0.45);
  border-right: 1px dashed rgba(34, 197, 94, 0.45);
}

.scale__marker {
  position: absolute;
  top: 50%;
  width: 13px;
  height: 13px;
  border: 3px solid #fff;
  border-radius: 50%;
  box-shadow: 0 2px 6px rgba(12, 74, 74, 0.2);
  transform: translate(-50%, -50%);
  transition:
    left 0.3s cubic-bezier(0.22, 1, 0.36, 1),
    background 0.2s ease;
}

.scale__labels {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 8px;
  color: #b2c3c9;
  font-size: 9px;

  span:nth-child(2) {
    color: #7fa39d;
  }
}

.period-grid {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 8px;
}

.period-chip {
  height: 38px;
  padding: 0 4px;
  border: 1px solid #e7eef0;
  border-radius: 999px;
  color: #6b8089;
  background: #fff;
  font-size: 11px;
  transition:
    color 0.18s ease,
    background 0.18s ease,
    border-color 0.18s ease,
    transform 0.16s ease;

  &:active {
    transform: scale(0.95);
  }

  &.is-active {
    border-color: transparent;
    color: #fff;
    background: linear-gradient(135deg, #12b5a5, #38d9c0);
    box-shadow: 0 5px 12px rgba(18, 181, 165, 0.22);
    font-weight: 600;
  }
}

.form-card {
  margin-top: 18px;
  padding: 4px 16px;
}

.form-row {
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;
  padding: 13px 0;
  border: none;
  background: transparent;
  text-align: left;
}

.form-row__icon {
  display: grid;
  place-items: center;
  flex-shrink: 0;
  width: 32px;
  height: 32px;
  border-radius: 10px;
  font-size: 16px;

  &--mint {
    color: #0e9e91;
    background: #e7f8f5;
  }

  &--blue {
    color: #3b82f6;
    background: #eaf2fe;
  }
}

.form-row__text {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.form-row__label {
  color: #16323a;
  font-size: 13px;
  font-weight: 500;
}

.form-row__value {
  color: #6b8089;
  font-size: 12px;
}

.form-row__arrow {
  color: #b2c3c9;
}

.form-divider {
  height: 1px;
  margin-left: 42px;
  background: #f1f5f6;
}

.note-block {
  padding: 12px 0 4px;
}

.note-block__head {
  display: flex;
  align-items: center;
  gap: 10px;
  padding-bottom: 4px;
}

.note-field {
  padding: 0 0 0 42px;
  background: transparent;

  :deep(.van-field__control) {
    font-size: 13px;
    line-height: 1.65;
  }

  :deep(.van-field__word-limit) {
    font-size: 10px;
  }
}

.submit-bar {
  margin-top: 22px;
}

.submit-tip {
  margin-top: 10px;
  color: #b2c3c9;
  font-size: 10px;
  text-align: center;
}
</style>

<script setup lang="ts">
import { computed, onActivated, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { showToast } from 'vant'
import AppHeader from '@/components/AppHeader.vue'
import EmptyState from '@/components/EmptyState.vue'
import GlucoseRing from '@/components/GlucoseRing.vue'
import ReadingItem from '@/components/ReadingItem.vue'
import StatPill from '@/components/StatPill.vue'
import { getReadings, getSummary } from '@/api/glucose'
import { usePatientStore } from '@/stores/patient'
import type { GlucoseReading, GlucoseSummary } from '@/types'
import {
  formatCv,
  formatGlucose,
  formatPercent,
  dayjs,
  getGreeting
} from '@/utils/format'
import {
  levelMeta,
  readingLevel,
  summarizeReadings,
  type LocalGlucoseStats
} from '@/utils/glucose'

const router = useRouter()
const patient = usePatientStore()

const summary = ref<GlucoseSummary | null>(null)
const todayStats = ref<LocalGlucoseStats | null>(null)
const recent = ref<GlucoseReading[]>([])
const loading = ref(true)
const refreshing = ref(false)
const loadFailed = ref(false)

let loadedOnce = false

const latest = computed<GlucoseReading | null>(() => recent.value[0] ?? null)
const latestLevel = computed(() =>
  latest.value ? readingLevel(latest.value, patient.targetLow, patient.targetHigh) : null
)
const latestMeta = computed(() => (latestLevel.value ? levelMeta(latestLevel.value) : null))

const greetingTitle = computed(() => `${getGreeting()}，${patient.nickname}`)

const subtitle = computed(() => {
  const date = dayjs()
  const parts = [date.format('M月D日'), date.format('ddd')]
  if (patient.profile?.city) parts.push(patient.profile.city)
  return parts.join(' · ')
})

const deviceText = computed(() => {
  if (!patient.deviceBound || !patient.device) return '设备未绑定 · 点击连接'
  const device = patient.device
  if (device.status !== 'ONLINE') return `设备已连接 · ${device.model} 离线`
  return `设备已连接 · 电量 ${Math.round(device.battery)}%`
})

const deviceOnline = computed(() => patient.device?.status === 'ONLINE')

const tir = computed<number | null>(() => todayStats.value?.tir ?? summary.value?.tir ?? null)
const avgValue = computed<number | null>(() => todayStats.value?.avg ?? summary.value?.avg ?? null)
const cvValue = computed<number | null>(() => todayStats.value?.cv ?? summary.value?.cv ?? null)
const metricHint = computed(() => {
  if (todayStats.value) return `今日 ${todayStats.value.count} 次测量`
  if (summary.value) return '近 7 天统计'
  return '等待首次记录'
})

const quickActions = [
  { label: '记血糖', icon: 'edit', path: '/records/create', tone: 'mint' },
  { label: '测糖提醒', icon: 'clock-o', path: '/me/reminder', tone: 'blue' },
  { label: '趋势分析', icon: 'chart-trending-o', path: '/trend', tone: 'amber' },
  { label: '兑换积分', icon: 'gift-o', path: '/reward/mall', tone: 'pink' }
] as const

const aiPrompt = computed(() => {
  const level = latest.value?.level
  if (level === 'LOW') return '最近血糖偏低，应该怎么科学加餐？'
  if (level === 'HIGH' || level === 'VERY_HIGH') return '餐后血糖偏高，饮食该怎么调整？'
  if (level === 'IN_RANGE') return '血糖控制得不错，日常如何继续保持？'
  return '第一次使用，怎么记录血糖更科学？'
})

const showSkeleton = computed(() => loading.value && !summary.value && recent.value.length === 0)

async function loadData(force = false): Promise<void> {
  if (!force) loading.value = true
  const now = dayjs()
  const from = now.startOf('day').format('YYYY-MM-DDTHH:mm:ss')
  const to = now.format('YYYY-MM-DDTHH:mm:ss')

  const results = await Promise.allSettled([
    patient.loadProfile(force),
    patient.loadDevice(force),
    getSummary(7),
    getReadings({ page: 1, size: 5 }),
    getReadings({ from, to, page: 1, size: 100 })
  ])

  const [profileResult, deviceResult, summaryResult, latestResult, todayResult] = results
  loadFailed.value = results.every((item) => item.status === 'rejected')

  if (summaryResult.status === 'fulfilled') summary.value = summaryResult.value
  if (latestResult.status === 'fulfilled') recent.value = latestResult.value.records.slice(0, 5)
  if (todayResult.status === 'fulfilled') {
    todayStats.value = summarizeReadings(
      todayResult.value.records,
      patient.targetLow,
      patient.targetHigh
    )
  }
  if (profileResult.status === 'rejected') patient.profile = null
  if (deviceResult.status === 'rejected') {
    patient.deviceBound = false
    patient.device = null
  }

  loading.value = false
  refreshing.value = false
}

async function onRefresh(): Promise<void> {
  refreshing.value = true
  await loadData(true)
  showToast({ message: '已刷新', position: 'bottom' })
}

function go(path: string): void {
  void router.push(path)
}

onMounted(async () => {
  await loadData()
  loadedOnce = true
})

onActivated(() => {
  if (loadedOnce) void loadData(true)
})
</script>

<template>
  <div class="page home-page">
    <AppHeader
      variant="home"
      :title="greetingTitle"
      :subtitle="subtitle"
      :avatar="patient.avatar"
      :initials="patient.nickname"
      :device-text="deviceText"
      :device-online="deviceOnline"
      :device-bound="patient.deviceBound"
      show-avatar
      show-device
      @avatar-click="go('/me')"
      @device-click="go('/me/device')"
    />

    <van-pull-refresh
      v-model="refreshing"
      class="home-refresh"
      success-text="刷新成功"
      @refresh="onRefresh"
    >
      <div class="home-body">
        <div v-if="showSkeleton" class="home-skeleton gp-card">
          <van-skeleton title avatar :row="5" />
        </div>

        <template v-else>
          <div v-if="loadFailed" class="load-error">
            <van-icon name="warning-o" />
            <span>数据加载失败，请稍后重试</span>
            <button type="button" @click="loadData(true)">重试</button>
          </div>

          <section class="glucose-card gp-card anim-up" style="--i: 0">
            <div class="glucose-card__head">
              <div>
                <p class="glucose-card__title">血糖概览</p>
                <p class="glucose-card__sub">
                  {{ latest ? `${latestMeta?.label ?? ''} · 最近一次测量` : '还没有测量记录' }}
                </p>
              </div>
              <button class="glucose-card__add" type="button" @click="go('/records/create')">
                <van-icon name="plus" size="12" />
                记录
              </button>
            </div>
            <GlucoseRing
              :value="latest?.value ?? null"
              :level="latestLevel"
              :tir="tir"
              :target-low="patient.targetLow"
              :target-high="patient.targetHigh"
              :measured-at="latest?.measuredAt ?? null"
            />
          </section>

          <section class="quick-card gp-card anim-up" style="--i: 1">
            <button
              v-for="action in quickActions"
              :key="action.path"
              class="quick-item"
              type="button"
              @click="go(action.path)"
            >
              <span class="quick-item__icon" :class="`quick-item__icon--${action.tone}`">
                <van-icon :name="action.icon" />
              </span>
              <span class="quick-item__label">{{ action.label }}</span>
            </button>
          </section>

          <section class="section overview anim-up" style="--i: 2">
            <div class="section-head">
              <h2 class="section-title">今日概览</h2>
              <span class="section-sub">{{ metricHint }}</span>
            </div>
            <div class="overview__grid">
              <StatPill
                label="达标率 TIR"
                :value="formatPercent(tir)"
                icon="passed"
                tone="green"
              />
              <StatPill
                label="平均血糖"
                :value="formatGlucose(avgValue)"
                unit="mmol/L"
                icon="bar-chart-o"
                tone="primary"
              />
              <StatPill
                label="波动 CV"
                :value="formatCv(cvValue)"
                icon="chart-trending-o"
                tone="blue"
              />
            </div>
          </section>

          <section class="section anim-up" style="--i: 3">
            <div class="section-head">
              <h2 class="section-title">最近记录</h2>
              <button class="section-more" type="button" @click="go('/records')">
                查看全部
                <van-icon name="arrow" size="10" />
              </button>
            </div>

            <div v-if="recent.length" class="recent-list">
              <ReadingItem
                v-for="reading in recent"
                :key="reading.id"
                :reading="reading"
                :target-low="patient.targetLow"
                :target-high="patient.targetHigh"
              />
            </div>
            <div v-else class="gp-card">
              <EmptyState
                icon="records-o"
                title="还没有血糖记录"
                description="记录第一条血糖，开始你的控糖旅程"
                action-text="去记录"
                @action="go('/records/create')"
              />
            </div>
          </section>

          <section class="ai-banner anim-up" style="--i: 4" @click="go('/ai')">
            <span class="ai-banner__glow" />
            <span class="ai-banner__avatar">
              <svg viewBox="0 0 24 24" width="22" height="22" fill="none" aria-hidden="true">
                <path
                  d="M12 3.3c-4.8 0-8.7 3.45-8.7 7.7 0 2.32 1.16 4.4 3 5.8l-.62 3.34 3.6-1.73c.85.2 1.76.3 2.72.3 4.8 0 8.7-3.45 8.7-7.7S16.8 3.3 12 3.3Z"
                  stroke="currentColor"
                  stroke-width="1.7"
                  stroke-linejoin="round"
                />
                <path
                  d="M8.3 11h.01M12 11h.01M15.7 11h.01"
                  stroke="currentColor"
                  stroke-width="2.3"
                  stroke-linecap="round"
                />
              </svg>
            </span>
            <div class="ai-banner__content">
              <p class="ai-banner__kicker">
                <i />
                AI 健康小助手 · 糖糖
              </p>
              <p class="ai-banner__title">问我：{{ aiPrompt }}</p>
              <p class="ai-banner__sub">基于你的血糖数据，给出更懂你的建议</p>
            </div>
            <span class="ai-banner__arrow">
              <van-icon name="arrow" size="13" />
            </span>
          </section>

          <p class="home-footer">数据仅供健康管理参考，如有不适请及时就医</p>
        </template>
      </div>
    </van-pull-refresh>
  </div>
</template>

<style scoped lang="scss">
.home-page {
  padding-bottom: calc(var(--gp-tabbar-height) + 20px + env(safe-area-inset-bottom, 0px));
}

.home-refresh {
  min-height: 60vh;
}

.home-body {
  padding: 0 16px 8px;
}

.home-skeleton {
  margin-top: 16px;
  padding: 20px;
}

.load-error {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-top: 12px;
  padding: 9px 12px;
  border-radius: 12px;
  color: #b45309;
  background: #fff7e6;
  font-size: 11px;

  button {
    margin-left: auto;
    padding: 0;
    border: none;
    color: #12b5a5;
    background: transparent;
    font-size: 11px;
    font-weight: 600;
  }
}

.glucose-card {
  position: relative;
  margin-top: -34px;
  padding: 16px 16px 18px;
  overflow: hidden;

  &::before {
    content: '';
    position: absolute;
    top: -50px;
    right: -50px;
    width: 130px;
    height: 130px;
    border-radius: 50%;
    background: radial-gradient(circle, rgba(18, 181, 165, 0.08), transparent 70%);
  }
}

.glucose-card__head {
  position: relative;
  z-index: 1;
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px;
  padding: 0 2px 2px;
}

.glucose-card__title {
  color: #16323a;
  font-size: 15px;
  font-weight: 600;
}

.glucose-card__sub {
  margin-top: 2px;
  color: #9aafb7;
  font-size: 10px;
}

.glucose-card__add {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  height: 28px;
  padding: 0 11px;
  border: none;
  border-radius: 999px;
  color: #12b5a5;
  background: #e7f8f5;
  font-size: 11px;
  font-weight: 600;
  transition: transform 0.16s ease;

  &:active {
    transform: scale(0.95);
  }
}

.quick-card {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 4px;
  margin-top: 14px;
  padding: 14px 8px 12px;
}

.quick-item {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 7px;
  padding: 0;
  border: none;
  background: transparent;
  transition: transform 0.16s ease;

  &:active {
    transform: scale(0.94);
  }
}

.quick-item__icon {
  display: grid;
  place-items: center;
  width: 44px;
  height: 44px;
  border-radius: 15px;
  font-size: 20px;

  &--mint {
    color: #0e9e91;
    background: linear-gradient(145deg, #e3f9f5, #d4f4ee);
  }

  &--blue {
    color: #3b82f6;
    background: linear-gradient(145deg, #eef4ff, #e2ecff);
  }

  &--amber {
    color: #e08a00;
    background: linear-gradient(145deg, #fff6e6, #ffefd1);
  }

  &--pink {
    color: #ec6c8d;
    background: linear-gradient(145deg, #fff0f4, #ffe4ec);
  }
}

.quick-item__label {
  color: #4d666f;
  font-size: 11px;
  font-weight: 500;
}

.overview__grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 8px;
}

.recent-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.ai-banner {
  position: relative;
  display: flex;
  align-items: center;
  gap: 12px;
  margin-top: 20px;
  padding: 15px 14px;
  overflow: hidden;
  border-radius: 18px;
  color: #fff;
  background: linear-gradient(120deg, #0e9e92 0%, #12b5a5 52%, #38d9c0 100%);
  box-shadow: 0 10px 24px rgba(18, 181, 165, 0.24);
  transition: transform 0.18s ease;

  &:active {
    transform: scale(0.985);
  }
}

.ai-banner__glow {
  position: absolute;
  top: -46px;
  right: -22px;
  width: 118px;
  height: 118px;
  border-radius: 50%;
  background: radial-gradient(circle, rgba(255, 255, 255, 0.22), transparent 68%);
}

.ai-banner__avatar {
  position: relative;
  z-index: 1;
  display: grid;
  place-items: center;
  flex-shrink: 0;
  width: 42px;
  height: 42px;
  border: 1px solid rgba(255, 255, 255, 0.35);
  border-radius: 14px;
  color: #fff;
  background: rgba(255, 255, 255, 0.18);
  backdrop-filter: blur(6px);
}

.ai-banner__content {
  position: relative;
  z-index: 1;
  flex: 1;
  min-width: 0;
}

.ai-banner__kicker {
  display: flex;
  align-items: center;
  gap: 5px;
  color: rgba(255, 255, 255, 0.78);
  font-size: 10px;
  letter-spacing: 0.2px;

  i {
    width: 5px;
    height: 5px;
    border-radius: 50%;
    background: #9dffe4;
    animation: gp-pulse 1.8s ease-in-out infinite;
  }
}

.ai-banner__title {
  margin-top: 3px;
  overflow: hidden;
  font-size: 13px;
  font-weight: 600;
  line-height: 1.45;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.ai-banner__sub {
  margin-top: 2px;
  overflow: hidden;
  color: rgba(255, 255, 255, 0.68);
  font-size: 10px;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.ai-banner__arrow {
  position: relative;
  z-index: 1;
  display: grid;
  place-items: center;
  flex-shrink: 0;
  width: 26px;
  height: 26px;
  border-radius: 50%;
  color: #0e9e92;
  background: rgba(255, 255, 255, 0.9);
}

.home-footer {
  margin: 20px 0 4px;
  color: #b2c3c9;
  font-size: 10px;
  text-align: center;
  letter-spacing: 0.2px;
}
</style>

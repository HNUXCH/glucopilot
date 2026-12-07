<script setup lang="ts">
import { computed, onActivated, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { showConfirmDialog, showSuccessToast, showToast } from 'vant'
import AppHeader from '@/components/AppHeader.vue'
import EmptyState from '@/components/EmptyState.vue'
import ReadingItem from '@/components/ReadingItem.vue'
import { deleteReading, getReadings } from '@/api/glucose'
import { usePatientStore } from '@/stores/patient'
import type { GlucoseReading } from '@/types'
import { dayjs, formatDayLabel } from '@/utils/format'
import { isPostprandial } from '@/utils/glucose'

type FilterKey = 'ALL' | 'FASTING' | 'POSTPRANDIAL'

interface DayGroup {
  date: string
  label: string
  weekday: string
  records: GlucoseReading[]
}

const router = useRouter()
const patient = usePatientStore()

const filterOptions: Array<{ key: FilterKey; label: string }> = [
  { key: 'ALL', label: '全部' },
  { key: 'FASTING', label: '空腹' },
  { key: 'POSTPRANDIAL', label: '餐后' }
]

const activeFilter = ref<FilterKey>('ALL')
const items = ref<GlucoseReading[]>([])
const total = ref(0)
const page = ref(1)
const loadingMore = ref(false)
const finished = ref(false)
const initialLoading = ref(true)
let loadedOnce = false

const filtered = computed<GlucoseReading[]>(() => {
  if (activeFilter.value === 'FASTING') {
    return items.value.filter((item) => item.period === 'FASTING')
  }
  if (activeFilter.value === 'POSTPRANDIAL') {
    return items.value.filter((item) => isPostprandial(item.period))
  }
  return items.value
})

const groups = computed<DayGroup[]>(() => {
  const map = new Map<string, GlucoseReading[]>()
  for (const reading of filtered.value) {
    const key = dayjs(reading.measuredAt).format('YYYY-MM-DD')
    const list = map.get(key)
    if (list) list.push(reading)
    else map.set(key, [reading])
  }
  return Array.from(map.entries())
    .sort((a, b) => b[0].localeCompare(a[0]))
    .map(([date, records]) => ({
      date,
      label: formatDayLabel(date),
      weekday: dayjs(date).format('ddd'),
      records: records
        .slice()
        .sort((a, b) => dayjs(b.measuredAt).valueOf() - dayjs(a.measuredAt).valueOf())
    }))
})

const filterCount = computed(() => filtered.value.length)

const emptyTitle = computed(() =>
  activeFilter.value === 'ALL' ? '还没有血糖记录' : `没有${activeFilter.value === 'FASTING' ? '空腹' : '餐后'}记录`
)

const emptyDesc = computed(() =>
  activeFilter.value === 'ALL'
    ? '点击右下角按钮，记录第一条血糖数据'
    : '换个筛选条件，或记录一条新的血糖数据'
)

async function fetchPage(reset = false): Promise<void> {
  if (reset) {
    page.value = 1
    finished.value = false
    items.value = []
  }
  if (finished.value && !reset) {
    loadingMore.value = false
    return
  }

  loadingMore.value = true
  const targetPage = page.value
  try {
    const result = await getReadings({ page: targetPage, size: 30 })
    if (targetPage === 1) {
      items.value = result.records
    } else {
      items.value.push(...result.records)
    }
    total.value = result.total
    finished.value =
      result.records.length === 0 || targetPage >= Math.max(result.pages, 1)
    page.value = targetPage + 1
  } catch {
    if (targetPage === 1) items.value = []
    finished.value = true
  } finally {
    loadingMore.value = false
    initialLoading.value = false
  }
}

function onLoad(): void {
  void fetchPage(false)
}

async function removeReading(reading: GlucoseReading): Promise<void> {
  try {
    await showConfirmDialog({
      title: '删除记录',
      message: '确定删除这条血糖记录吗？删除后不可恢复。',
      confirmButtonText: '删除',
      confirmButtonColor: '#EF4444'
    })
  } catch {
    return
  }

  try {
    await deleteReading(reading.id)
    items.value = items.value.filter((item) => item.id !== reading.id)
    total.value = Math.max(total.value - 1, 0)
    showSuccessToast('记录已删除')
  } catch {
    showToast({ message: '删除失败，请稍后重试', position: 'bottom' })
  }
}

function go(path: string): void {
  void router.push(path)
}

onMounted(async () => {
  await fetchPage(true)
  loadedOnce = true
})

onActivated(() => {
  if (loadedOnce) void fetchPage(true)
})

watch(activeFilter, () => {
  // 客户端筛选后如果列表太短，继续拉一页，避免筛选结果不完整
  if (!initialLoading.value && !finished.value && filtered.value.length < 8) {
    void fetchPage(false)
  }
})
</script>

<template>
  <div class="page record-page">
    <AppHeader title="血糖记录">
      <template #right>
        <button type="button" @click="go('/trend')">趋势</button>
      </template>
    </AppHeader>

    <div class="filter-bar">
      <div class="filter-chips hide-scrollbar">
        <button
          v-for="option in filterOptions"
          :key="option.key"
          class="filter-chip"
          :class="{ 'is-active': activeFilter === option.key }"
          type="button"
          @click="activeFilter = option.key"
        >
          {{ option.label }}
        </button>
      </div>
      <span class="filter-count">共 {{ total }} 条</span>
    </div>

    <div class="record-body">
      <div v-if="initialLoading" class="skeleton-list">
        <div v-for="index in 4" :key="index" class="skeleton-card gp-card">
          <van-skeleton :row="2" />
        </div>
      </div>

      <template v-else>
        <van-list
          v-model:loading="loadingMore"
          :finished="finished"
          :immediate-check="false"
          :finished-text="groups.length ? '没有更多了' : ''"
          @load="onLoad"
        >
          <div v-for="group in groups" :key="group.date" class="day-group">
            <div class="day-head">
              <span class="day-label">{{ group.label }}</span>
              <span class="day-week">{{ group.weekday }}</span>
              <span class="day-count">{{ group.records.length }} 次</span>
            </div>
            <div class="timeline">
              <van-swipe-cell
                v-for="reading in group.records"
                :key="reading.id"
                class="record-swipe"
              >
                <ReadingItem
                  :reading="reading"
                  :target-low="patient.targetLow"
                  :target-high="patient.targetHigh"
                />
                <template #right>
                  <van-button
                    square
                    type="danger"
                    text="删除"
                    class="record-delete"
                    @click="removeReading(reading)"
                  />
                </template>
              </van-swipe-cell>
            </div>
          </div>
        </van-list>

        <div v-if="!groups.length" class="gp-card empty-card">
          <EmptyState
            icon="records-o"
            :title="emptyTitle"
            :description="emptyDesc"
            action-text="记录血糖"
            @action="go('/records/create')"
          />
        </div>

        <p v-if="filterCount && !finished" class="load-tip">上滑加载更多</p>
      </template>
    </div>

    <button class="fab" type="button" aria-label="新增血糖记录" @click="go('/records/create')">
      <van-icon name="plus" size="22" />
    </button>
  </div>
</template>

<style scoped lang="scss">
.record-page {
  position: relative;
}

.filter-bar {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 16px 8px;
}

.filter-chips {
  display: flex;
  gap: 8px;
  overflow-x: auto;
}

.filter-chip {
  flex-shrink: 0;
  height: 30px;
  padding: 0 15px;
  border: 1px solid #e7eef0;
  border-radius: 999px;
  color: #6b8089;
  background: #fff;
  font-size: 12px;
  transition:
    color 0.18s ease,
    background 0.18s ease,
    border-color 0.18s ease;

  &.is-active {
    border-color: transparent;
    color: #fff;
    background: linear-gradient(135deg, #12b5a5, #38d9c0);
    box-shadow: 0 5px 12px rgba(18, 181, 165, 0.24);
    font-weight: 600;
  }
}

.filter-count {
  margin-left: auto;
  flex-shrink: 0;
  color: #9aafb7;
  font-size: 10px;
}

.record-body {
  padding: 4px 16px 10px;
}

.skeleton-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.skeleton-card {
  padding: 16px;
}

.day-group {
  margin-bottom: 14px;
}

.day-head {
  display: flex;
  align-items: center;
  gap: 6px;
  margin: 4px 2px 8px;
}

.day-label {
  color: #16323a;
  font-size: 13px;
  font-weight: 600;
}

.day-week {
  color: #9aafb7;
  font-size: 10px;
}

.day-count {
  margin-left: auto;
  color: #b2c3c9;
  font-size: 10px;
}

.timeline {
  position: relative;
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding-left: 14px;

  &::before {
    content: '';
    position: absolute;
    top: 12px;
    bottom: 12px;
    left: 3px;
    width: 2px;
    border-radius: 2px;
    background: linear-gradient(180deg, #d9efeb, #eef5f5);
  }
}

.record-swipe {
  position: relative;

  &::before {
    content: '';
    position: absolute;
    top: 50%;
    left: -14px;
    width: 7px;
    height: 7px;
    margin-top: -3.5px;
    border: 2px solid #fff;
    border-radius: 50%;
    background: #b7ded8;
    box-shadow: 0 0 0 2px #e8f6f3;
    z-index: 2;
  }

  & + & {
    margin-top: 0;
  }
}

.record-delete {
  height: 100%;
  border-radius: 0 14px 14px 0 !important;
  font-size: 12px;
}

.empty-card {
  margin-top: 6px;
}

.load-tip {
  margin: 10px 0 0;
  color: #b2c3c9;
  font-size: 10px;
  text-align: center;
}

.fab {
  position: fixed;
  right: max(16px, calc((100vw - 480px) / 2 + 16px));
  bottom: calc(var(--gp-tabbar-height) + 24px + env(safe-area-inset-bottom, 0px));
  z-index: 20;
  display: grid;
  place-items: center;
  width: 52px;
  height: 52px;
  padding: 0;
  border: none;
  border-radius: 50%;
  color: #fff;
  background: linear-gradient(135deg, #12b5a5, #38d9c0);
  box-shadow: 0 10px 24px rgba(18, 181, 165, 0.38);
  transition:
    transform 0.18s ease,
    box-shadow 0.18s ease;

  &:active {
    transform: scale(0.92);
    box-shadow: 0 6px 14px rgba(18, 181, 165, 0.3);
  }
}
</style>

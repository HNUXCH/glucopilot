<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { showConfirmDialog, showSuccessToast, showToast } from 'vant'
import AppHeader from '@/components/AppHeader.vue'
import EmptyState from '@/components/EmptyState.vue'
import { createReminder, deleteReminder, getReminders, updateReminder } from '@/api/reminder'
import type { Reminder } from '@/types'
import { WEEKDAY_OPTIONS, formatWeekdays, weekdaysToArray } from '@/utils/format'

const reminders = ref<Reminder[]>([])
const loading = ref(true)
const loadFailed = ref(false)
const showEdit = ref(false)
const editingId = ref<number | null>(null)
const saving = ref(false)
const togglingIds = ref<number[]>([])

const form = reactive({
  label: '',
  remindTime: '07:00',
  weekdays: [1, 2, 3, 4, 5] as number[]
})

async function loadReminders(): Promise<void> {
  loading.value = true
  loadFailed.value = false
  try {
    const data = await getReminders()
    reminders.value = [...data].sort((a, b) => a.remindTime.localeCompare(b.remindTime))
  } catch {
    reminders.value = []
    loadFailed.value = true
  } finally {
    loading.value = false
  }
}

function openCreate(): void {
  editingId.value = null
  form.label = ''
  form.remindTime = '07:00'
  form.weekdays = [1, 2, 3, 4, 5]
  showEdit.value = true
}

function openEdit(reminder: Reminder): void {
  editingId.value = reminder.id
  form.label = reminder.label
  form.remindTime = reminder.remindTime.slice(0, 5)
  form.weekdays = weekdaysToArray(reminder.weekdays)
  showEdit.value = true
}

function toggleWeekday(value: number): void {
  if (form.weekdays.includes(value)) {
    form.weekdays = form.weekdays.filter((item) => item !== value)
  } else {
    form.weekdays = [...form.weekdays, value].sort((a, b) => a - b)
  }
}

async function save(): Promise<void> {
  if (!form.label.trim()) {
    showToast({ message: '请填写提醒名称', position: 'bottom' })
    return
  }
  if (!/^([01]\d|2[0-3]):[0-5]\d$/.test(form.remindTime)) {
    showToast({ message: '请选择提醒时间', position: 'bottom' })
    return
  }
  if (!form.weekdays.length) {
    showToast({ message: '请至少选择一天', position: 'bottom' })
    return
  }
  if (saving.value) return

  saving.value = true
  try {
    const editing = editingId.value !== null
    const current = reminders.value.find((item) => item.id === editingId.value)
    const payload = {
      label: form.label.trim(),
      remindTime: form.remindTime.slice(0, 5),
      weekdays: [...form.weekdays].sort((a, b) => a - b).join(','),
      enabled: current?.enabled ?? true
    }

    if (editing && editingId.value !== null) {
      await updateReminder(editingId.value, payload)
    } else {
      await createReminder(payload)
    }

    showEdit.value = false
    showSuccessToast(editing ? '提醒已更新' : '提醒已创建')
    await loadReminders()
  } catch {
    showToast({ message: '保存失败，请稍后重试', position: 'bottom' })
  } finally {
    saving.value = false
  }
}

async function toggleEnabled(reminder: Reminder, value: string | number | boolean): Promise<void> {
  if (togglingIds.value.includes(reminder.id)) return
  const enabled = Boolean(value)
  const previous = reminder.enabled
  reminder.enabled = enabled
  togglingIds.value = [...togglingIds.value, reminder.id]

  try {
    await updateReminder(reminder.id, {
      label: reminder.label,
      remindTime: reminder.remindTime,
      weekdays: reminder.weekdays,
      enabled
    })
  } catch {
    reminder.enabled = previous
    showToast({ message: '操作失败，请稍后重试', position: 'bottom' })
  } finally {
    togglingIds.value = togglingIds.value.filter((id) => id !== reminder.id)
  }
}

async function remove(reminder: Reminder): Promise<void> {
  try {
    await showConfirmDialog({
      title: '删除提醒',
      message: `确定删除「${reminder.label}」这条提醒吗？`,
      confirmButtonText: '删除',
      confirmButtonColor: '#EF4444'
    })
  } catch {
    return
  }

  try {
    await deleteReminder(reminder.id)
    reminders.value = reminders.value.filter((item) => item.id !== reminder.id)
    showSuccessToast('提醒已删除')
  } catch {
    showToast({ message: '删除失败，请稍后重试', position: 'bottom' })
  }
}

onMounted(() => {
  void loadReminders()
})
</script>

<template>
  <div class="page page--no-tab reminder-page">
    <AppHeader title="测糖提醒" back>
      <template #right>
        <button type="button" @click="openCreate">新增</button>
      </template>
    </AppHeader>

    <div class="reminder-body">
      <div class="reminder-intro">
        <span class="reminder-intro__icon">
          <van-icon name="clock-o" size="20" />
        </span>
        <div>
          <h2 class="reminder-intro__title">按时测量，控糖更轻松</h2>
          <p class="reminder-intro__desc">设置提醒后，到点会收到通知，帮你养成测量习惯</p>
        </div>
      </div>

      <div v-if="loading" class="skeleton-list">
        <div v-for="index in 3" :key="index" class="skeleton-card gp-card">
          <van-skeleton :row="2" />
        </div>
      </div>

      <template v-else>
        <div v-if="loadFailed" class="load-error">
          <van-icon name="warning-o" />
          <span>提醒加载失败</span>
          <button type="button" @click="loadReminders">重试</button>
        </div>

        <div v-if="reminders.length" class="reminder-list">
          <article
            v-for="reminder in reminders"
            :key="reminder.id"
            class="reminder-card gp-card"
            :class="{ 'is-disabled': !reminder.enabled }"
            @click="openEdit(reminder)"
          >
            <div class="reminder-time">
              <strong class="num">{{ reminder.remindTime.slice(0, 5) }}</strong>
              <span>每日提醒</span>
            </div>
            <div class="reminder-info">
              <h3 class="reminder-label">{{ reminder.label }}</h3>
              <p class="reminder-weekdays">{{ formatWeekdays(reminder.weekdays) }}</p>
            </div>
            <div class="reminder-actions" @click.stop>
              <van-switch
                :model-value="reminder.enabled"
                :loading="togglingIds.includes(reminder.id)"
                size="22px"
                @update:model-value="(value) => toggleEnabled(reminder, value)"
              />
              <button class="reminder-delete" type="button" @click="remove(reminder)">
                <van-icon name="delete-o" size="15" />
              </button>
            </div>
          </article>
        </div>

        <div v-else-if="!loadFailed" class="gp-card empty-card">
          <EmptyState
            icon="clock-o"
            title="还没有测糖提醒"
            description="设置一条提醒，从每天按时测量开始"
            action-text="新增提醒"
            @action="openCreate"
          />
        </div>

        <p v-if="reminders.length" class="reminder-footer">
          提醒仅在本应用内生效，请保持通知权限开启
        </p>
      </template>
    </div>

    <van-popup v-model:show="showEdit" position="bottom" round>
      <div class="edit">
        <div class="edit__head">
          <div>
            <p class="edit__kicker">{{ editingId === null ? '新增提醒' : '编辑提醒' }}</p>
            <h2 class="edit__title">设置测量提醒</h2>
          </div>
          <button class="edit__close" type="button" @click="showEdit = false">
            <van-icon name="cross" size="16" />
          </button>
        </div>

        <div class="edit__body">
          <label class="field">
            <span class="field__label">提醒名称</span>
            <input v-model="form.label" type="text" maxlength="20" placeholder="例如：空腹血糖" />
          </label>

          <div class="time-block">
            <span class="field__label">提醒时间</span>
            <input v-model="form.remindTime" type="time" class="time-input" />
          </div>

          <div class="weekday-block">
            <span class="field__label">重复周期</span>
            <div class="weekday-chips">
              <button
                v-for="day in WEEKDAY_OPTIONS"
                :key="day.value"
                class="weekday-chip"
                :class="{ 'is-active': form.weekdays.includes(day.value) }"
                type="button"
                @click="toggleWeekday(day.value)"
              >
                {{ day.label.replace('周', '') }}
              </button>
            </div>
          </div>

          <p class="edit-tip">建议在测量后立即记录，数据会更准确</p>
        </div>

        <div class="edit__foot">
          <van-button
            block
            round
            type="primary"
            :loading="saving"
            :disabled="saving"
            @click="save"
          >
            保存提醒
          </van-button>
        </div>
      </div>
    </van-popup>
  </div>
</template>

<style scoped lang="scss">
.reminder-body {
  padding: 14px 16px calc(24px + env(safe-area-inset-bottom, 0px));
}

.reminder-intro {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  padding: 13px 14px;
  border-radius: 14px;
  background: linear-gradient(135deg, #e9faf7, #f4fcfb);
}

.reminder-intro__icon {
  display: grid;
  place-items: center;
  flex-shrink: 0;
  width: 38px;
  height: 38px;
  border-radius: 12px;
  color: #0e9e91;
  background: #fff;
  box-shadow: 0 4px 12px rgba(18, 181, 165, 0.1);
}

.reminder-intro__title {
  color: #16323a;
  font-size: 13px;
  font-weight: 600;
}

.reminder-intro__desc {
  margin-top: 3px;
  color: #9aafb7;
  font-size: 10px;
  line-height: 1.6;
}

.skeleton-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
  margin-top: 14px;
}

.skeleton-card {
  padding: 16px;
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

.reminder-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
  margin-top: 14px;
}

.reminder-card {
  display: flex;
  align-items: center;
  gap: 11px;
  padding: 14px;
  transition:
    opacity 0.2s ease,
    transform 0.18s ease;

  &:active {
    transform: scale(0.99);
  }

  &.is-disabled {
    opacity: 0.62;
  }
}

.reminder-time {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  flex-shrink: 0;
  width: 74px;

  strong {
    color: #0e9e91;
    font-size: 25px;
    font-weight: 600;
    line-height: 1.1;
    letter-spacing: -0.5px;
  }

  span {
    margin-top: 2px;
    color: #b2c3c9;
    font-size: 8px;
  }
}

.reminder-info {
  flex: 1;
  min-width: 0;
}

.reminder-label {
  overflow: hidden;
  color: #16323a;
  font-size: 13px;
  font-weight: 600;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.reminder-weekdays {
  margin-top: 3px;
  overflow: hidden;
  color: #9aafb7;
  font-size: 10px;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.reminder-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-shrink: 0;
}

.reminder-delete {
  display: grid;
  place-items: center;
  width: 28px;
  height: 28px;
  padding: 0;
  border: none;
  border-radius: 8px;
  color: #c0d0d5;
  background: #f8fbfb;

  &:active {
    color: #ef4444;
    background: #fff0f0;
  }
}

.empty-card {
  margin-top: 14px;
}

.reminder-footer {
  margin: 16px 0 2px;
  color: #b2c3c9;
  font-size: 9px;
  text-align: center;
}

.edit {
  padding-bottom: calc(12px + env(safe-area-inset-bottom, 0px));
}

.edit__head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px;
  padding: 18px 18px 8px;
}

.edit__kicker {
  color: #9aafb7;
  font-size: 10px;
}

.edit__title {
  margin-top: 2px;
  color: #16323a;
  font-size: 17px;
  font-weight: 600;
}

.edit__close {
  display: grid;
  place-items: center;
  width: 30px;
  height: 30px;
  padding: 0;
  border: none;
  border-radius: 50%;
  color: #9aafb7;
  background: #f4f8f8;
}

.edit__body {
  padding: 4px 18px 8px;
}

.field {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 0;
  border-bottom: 1px solid #f4f8f8;

  input {
    flex: 1;
    min-width: 0;
    padding: 0;
    border: none;
    outline: none;
    color: #16323a;
    background: transparent;
    font-size: 13px;
    text-align: right;

    &::placeholder {
      color: #c0d0d5;
    }
  }
}

.field__label {
  flex-shrink: 0;
  color: #6b8089;
  font-size: 12px;
}

.time-block {
  padding: 12px 0;
  border-bottom: 1px solid #f4f8f8;
}

.time-input {
  width: 100%;
  height: 52px;
  margin-top: 6px;
  padding: 0;
  border: none;
  outline: none;
  color: #0e9e91;
  background: transparent;
  font-size: 32px;
  font-weight: 600;
  letter-spacing: 1px;
  text-align: center;
}

.weekday-block {
  padding: 12px 0 4px;
}

.weekday-chips {
  display: flex;
  gap: 6px;
  margin-top: 9px;
}

.weekday-chip {
  flex: 1;
  height: 36px;
  padding: 0;
  border: 1px solid #e7eef0;
  border-radius: 10px;
  color: #6b8089;
  background: #fff;
  font-size: 11px;
  transition:
    color 0.18s ease,
    background 0.18s ease,
    border-color 0.18s ease;

  &.is-active {
    border-color: transparent;
    color: #fff;
    background: linear-gradient(135deg, #12b5a5, #38d9c0);
    font-weight: 600;
  }
}

.edit-tip {
  margin-top: 12px;
  color: #b2c3c9;
  font-size: 9px;
}

.edit__foot {
  padding: 8px 18px 0;
}
</style>

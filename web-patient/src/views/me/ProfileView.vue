<script setup lang="ts">
import { computed, onActivated, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { showConfirmDialog, showDialog, showSuccessToast, showToast } from 'vant'
import { useAuthStore } from '@/stores/auth'
import { usePatientStore } from '@/stores/patient'
import type { DiabetesType, PatientProfileUpdate } from '@/types'
import { dayjs, formatDate, formatPoints, maskPhone } from '@/utils/format'

const auth = useAuthStore()
const patient = usePatientStore()
const router = useRouter()

const loading = ref(true)
const loadFailed = ref(false)
const showEdit = ref(false)
const saving = ref(false)
let loadedOnce = false

const DIABETES_LABELS: Record<DiabetesType, string> = {
  T1: '1 型糖尿病',
  T2: '2 型糖尿病',
  GDM: '妊娠糖尿病',
  OTHER: '其他类型'
}

const DIABETES_OPTIONS = (Object.keys(DIABETES_LABELS) as DiabetesType[]).map((value) => ({
  value,
  label: DIABETES_LABELS[value]
}))

const profile = computed(() => patient.profile)
const nickname = computed(() => profile.value?.nickname || '糖友')
const avatarLetter = computed(() => nickname.value.trim().slice(0, 1) || '糖')
const diabetesLabel = computed(() =>
  profile.value?.diabetesType ? DIABETES_LABELS[profile.value.diabetesType] : '未填写'
)
const phoneText = computed(() => maskPhone(profile.value?.phone))
const bodyText = computed(() => {
  const height = profile.value?.heightCm
  const weight = profile.value?.weightKg
  if (height == null && weight == null) return '未填写'
  return `${height ?? '--'} cm · ${weight ?? '--'} kg`
})
const diagnosedText = computed(() =>
  profile.value?.diagnosedAt ? formatDate(profile.value.diagnosedAt, 'YYYY年M月') : '未填写'
)
const targetText = computed(
  () => `${patient.targetLow.toFixed(1)} - ${patient.targetHigh.toFixed(1)} mmol/L`
)
const cityText = computed(() => profile.value?.city || '未填写')

const form = reactive({
  nickname: '',
  heightCm: '',
  weightKg: '',
  diabetesType: 'T2' as DiabetesType,
  diagnosedAt: '',
  targetLow: '3.9',
  targetHigh: '10.0',
  city: ''
})

const canSave = computed(() => {  const height = form.heightCm ? Number(form.heightCm) : null
  const weight = form.weightKg ? Number(form.weightKg) : null
  const low = Number(form.targetLow)
  const high = Number(form.targetHigh)
  return (
    form.nickname.trim().length > 0 &&
    (height === null || (Number.isFinite(height) && height >= 80 && height <= 250)) &&
    (weight === null || (Number.isFinite(weight) && weight >= 20 && weight <= 250)) &&
    Number.isFinite(low) &&
    Number.isFinite(high) &&
    low >= 2 &&
    low < high &&
    high <= 20 &&
    !saving.value
  )
})

async function loadData(): Promise<void> {
  loading.value = true
  loadFailed.value = false
  const results = await Promise.allSettled([
    patient.loadProfile(true),
    patient.loadDevice(true)
  ])
  loadFailed.value = results.every((item) => item.status === 'rejected')
  loading.value = false
}

function openEdit(): void {
  const data = profile.value
  form.nickname = data?.nickname ?? ''
  form.heightCm = data?.heightCm != null ? String(data.heightCm) : ''
  form.weightKg = data?.weightKg != null ? String(data.weightKg) : ''
  form.diabetesType = data?.diabetesType ?? 'T2'
  form.diagnosedAt = data?.diagnosedAt ?? ''
  form.targetLow = data?.targetLow != null ? String(data.targetLow) : '3.9'
  form.targetHigh = data?.targetHigh != null ? String(data.targetHigh) : '10.0'
  form.city = data?.city ?? ''
  showEdit.value = true
}

async function saveProfile(): Promise<void> {
  if (!canSave.value) {
    if (!form.nickname.trim()) {
      showToast({ message: '昵称不能为空', position: 'bottom' })
      return
    }
    if (Number(form.targetLow) >= Number(form.targetHigh)) {
      showToast({ message: '目标下限需小于上限', position: 'bottom' })
      return
    }
    showToast({ message: '请检查身高、体重与目标区间', position: 'bottom' })
    return
  }

  saving.value = true
  try {
    const payload: PatientProfileUpdate = {
      nickname: form.nickname.trim(),
      heightCm: form.heightCm ? Number(form.heightCm) : null,
      weightKg: form.weightKg ? Number(form.weightKg) : null,
      diabetesType: form.diabetesType,
      diagnosedAt: form.diagnosedAt || null,
      targetLow: Number(form.targetLow),
      targetHigh: Number(form.targetHigh),
      city: form.city.trim()
    }
    await patient.updateProfile(payload)
    showEdit.value = false
    showSuccessToast('健康档案已更新')
  } catch {
    showToast({ message: '保存失败，请稍后重试', position: 'bottom' })
  } finally {
    saving.value = false
  }
}

function go(path: string): void {
  void router.push(path)
}

function showAbout(): void {
  showDialog({
    title: '关于糖航 GlucoPilot',
    message:
      'GlucoPilot 糖航 v1.0.0\nAI 驱动的糖尿病全周期管理平台\n\n血糖数据与 AI 建议仅供健康管理参考，不替代医生诊断。',
    confirmButtonText: '知道了'
  }).catch(() => undefined)
}

async function logout(): Promise<void> {
  try {
    await showConfirmDialog({
      title: '退出登录',
      message: '确定要退出当前账号吗？',
      confirmButtonText: '退出',
      confirmButtonColor: '#EF4444'
    })
  } catch {
    return
  }
  auth.logout()
  patient.reset()
  await router.replace('/login')
  showToast({ message: '已退出登录', position: 'bottom' })
}

onMounted(async () => {
  await loadData()
  loadedOnce = true
})

onActivated(() => {
  if (loadedOnce) void loadData()
})
</script>

<template>
  <div class="page profile-page">
    <header class="profile-header">
      <span class="profile-header__deco profile-header__deco--one" />
      <span class="profile-header__deco profile-header__deco--two" />
      <div class="profile-header__bar">
        <span class="profile-header__title">我的</span>
        <button class="profile-header__setting" type="button" @click="showAbout">
          <van-icon name="setting-o" size="18" />
        </button>
      </div>

      <div class="profile-user">
        <span class="gp-avatar profile-avatar">
          <img v-if="patient.avatar" :src="patient.avatar" alt="头像" />
          <span v-else>{{ avatarLetter }}</span>
          <i class="profile-avatar__badge">
            <van-icon name="edit" size="9" />
          </i>
        </span>
        <div class="profile-user__info">
          <h1 class="profile-name">{{ nickname }}</h1>
          <p class="profile-phone">{{ phoneText }}</p>
          <div class="profile-tags">
            <span>{{ diabetesLabel }}</span>
            <span v-if="profile?.city">{{ profile.city }}</span>
            <span v-if="profile?.birthYear">{{ dayjs().year() - profile.birthYear }} 岁</span>
          </div>
        </div>
      </div>
    </header>

    <div class="profile-body">
      <div v-if="loading" class="profile-skeleton gp-card">
        <van-skeleton title :row="4" />
      </div>

      <template v-else>
        <div v-if="loadFailed" class="load-error">
          <van-icon name="warning-o" />
          <span>档案加载失败</span>
          <button type="button" @click="loadData">重试</button>
        </div>

        <section class="profile-stats gp-card">
          <button type="button" @click="go('/reward/mall')">
            <strong class="num">{{ formatPoints(patient.pointsBalance) }}</strong>
            <span>我的积分</span>
          </button>
          <i class="profile-stats__divider" />
          <button type="button" @click="go('/me/device')">
            <strong>{{ patient.deviceBound ? '已连接' : '未绑定' }}</strong>
            <span>智能设备</span>
          </button>
          <i class="profile-stats__divider" />
          <button type="button" @click="openEdit">
            <strong class="num">{{ patient.targetLow.toFixed(1) }}-{{ patient.targetHigh.toFixed(1) }}</strong>
            <span>目标区间</span>
          </button>
        </section>

        <section class="section">
          <div class="section-head">
            <h2 class="section-title">健康档案</h2>
            <button class="section-more" type="button" @click="openEdit">
              编辑
              <van-icon name="edit" size="11" />
            </button>
          </div>
          <div class="info-card gp-card">
            <div class="info-row">
              <span class="info-icon info-icon--mint"><van-icon name="idcard" /></span>
              <span class="info-label">身高体重</span>
              <span class="info-value">{{ bodyText }}</span>
            </div>
            <div class="info-row">
              <span class="info-icon info-icon--blue"><van-icon name="certificate" /></span>
              <span class="info-label">糖尿病类型</span>
              <span class="info-value">{{ diabetesLabel }}</span>
            </div>
            <div class="info-row">
              <span class="info-icon info-icon--amber"><van-icon name="calendar-o" /></span>
              <span class="info-label">诊断时间</span>
              <span class="info-value">{{ diagnosedText }}</span>
            </div>
            <div class="info-row">
              <span class="info-icon info-icon--green"><van-icon name="aim" /></span>
              <span class="info-label">目标血糖</span>
              <span class="info-value">{{ targetText }}</span>
            </div>
            <div class="info-row">
              <span class="info-icon info-icon--pink"><van-icon name="location-o" /></span>
              <span class="info-label">所在城市</span>
              <span class="info-value">{{ cityText }}</span>
            </div>
          </div>
        </section>

        <section class="section">
          <div class="section-head">
            <h2 class="section-title">健康服务</h2>
          </div>
          <div class="menu-card gp-card">
            <button class="menu-row" type="button" @click="go('/me/device')">
              <span class="menu-icon menu-icon--mint"><van-icon name="link-o" /></span>
              <span class="menu-label">设备管理</span>
              <span class="menu-value">{{ patient.deviceBound ? patient.device?.model ?? '已绑定' : '未绑定' }}</span>
              <van-icon name="arrow" size="12" class="menu-arrow" />
            </button>
            <button class="menu-row" type="button" @click="go('/me/reminder')">
              <span class="menu-icon menu-icon--blue"><van-icon name="clock-o" /></span>
              <span class="menu-label">测糖提醒</span>
              <span class="menu-value">按时测量</span>
              <van-icon name="arrow" size="12" class="menu-arrow" />
            </button>
            <button class="menu-row" type="button" @click="go('/reward/mall')">
              <span class="menu-icon menu-icon--amber"><van-icon name="gift-o" /></span>
              <span class="menu-label">积分商城</span>
              <span class="menu-value">{{ formatPoints(patient.pointsBalance) }} 积分</span>
              <van-icon name="arrow" size="12" class="menu-arrow" />
            </button>
            <button class="menu-row" type="button" @click="go('/reward/orders')">
              <span class="menu-icon menu-icon--pink"><van-icon name="logistics" /></span>
              <span class="menu-label">我的订单</span>
              <van-icon name="arrow" size="12" class="menu-arrow" />
            </button>
            <button class="menu-row" type="button" @click="showAbout">
              <span class="menu-icon menu-icon--gray"><van-icon name="info-o" /></span>
              <span class="menu-label">关于 GlucoPilot</span>
              <span class="menu-value">v1.0.0</span>
              <van-icon name="arrow" size="12" class="menu-arrow" />
            </button>
          </div>
        </section>

        <button class="logout-btn" type="button" @click="logout">退出登录</button>
        <p class="profile-footer">糖航 · 让每一次血糖都被温柔看见</p>
      </template>
    </div>

    <van-popup v-model:show="showEdit" position="bottom" round :style="{ maxHeight: '88vh' }">
      <div class="edit">
        <div class="edit__head">
          <div>
            <p class="edit__kicker">健康档案</p>
            <h2 class="edit__title">完善你的健康信息</h2>
          </div>
          <button class="edit__close" type="button" @click="showEdit = false">
            <van-icon name="cross" size="16" />
          </button>
        </div>

        <div class="edit__scroll">
          <div class="edit-item">
            <span class="edit-item__label">昵称</span>
            <input v-model="form.nickname" type="text" maxlength="20" placeholder="怎么称呼你" />
          </div>

          <div class="edit-grid">
            <div class="edit-item">
              <span class="edit-item__label">身高</span>
              <div class="edit-input">
                <input v-model="form.heightCm" type="number" inputmode="decimal" placeholder="170" />
                <em>cm</em>
              </div>
            </div>
            <div class="edit-item">
              <span class="edit-item__label">体重</span>
              <div class="edit-input">
                <input v-model="form.weightKg" type="number" inputmode="decimal" placeholder="65" />
                <em>kg</em>
              </div>
            </div>
          </div>

          <div class="edit-block">
            <span class="edit-item__label">糖尿病类型</span>
            <div class="edit-chips">
              <button
                v-for="item in DIABETES_OPTIONS"
                :key="item.value"
                class="edit-chip"
                :class="{ 'is-active': form.diabetesType === item.value }"
                type="button"
                @click="form.diabetesType = item.value"
              >
                {{ item.label }}
              </button>
            </div>
          </div>

          <div class="edit-item">
            <span class="edit-item__label">诊断时间</span>
            <input v-model="form.diagnosedAt" type="date" class="edit-date" />
          </div>

          <div class="edit-block">
            <span class="edit-item__label">目标血糖区间（mmol/L）</span>
            <div class="edit-grid">
              <div class="edit-item">
                <span class="edit-item__sublabel">下限</span>
                <input v-model="form.targetLow" type="number" inputmode="decimal" step="0.1" />
              </div>
              <div class="edit-item">
                <span class="edit-item__sublabel">上限</span>
                <input v-model="form.targetHigh" type="number" inputmode="decimal" step="0.1" />
              </div>
            </div>
          </div>

          <div class="edit-item">
            <span class="edit-item__label">所在城市</span>
            <input v-model="form.city" type="text" maxlength="20" placeholder="例如：杭州" />
          </div>

          <p class="edit-tip">
            目标血糖区间用于计算 TIR 与血糖等级，建议遵医嘱设置
          </p>
        </div>

        <div class="edit__foot">
          <van-button
            block
            round
            type="primary"
            :loading="saving"
            :disabled="!canSave"
            @click="saveProfile"
          >
            保存档案
          </van-button>
        </div>
      </div>
    </van-popup>
  </div>
</template>

<style scoped lang="scss">
.profile-page {
  padding-bottom: calc(var(--gp-tabbar-height) + 20px + env(safe-area-inset-bottom, 0px));
}

.profile-header {
  position: relative;
  padding: calc(14px + env(safe-area-inset-top, 0px)) 18px 30px;
  overflow: hidden;
  border-radius: 0 0 28px 28px;
  color: #fff;
  background: linear-gradient(135deg, #0ea79b 0%, #12b5a5 50%, #38d9c0 100%);
  box-shadow: 0 12px 30px rgba(18, 181, 165, 0.22);
}

.profile-header__deco {
  position: absolute;
  border-radius: 50%;

  &--one {
    top: -80px;
    right: -40px;
    width: 180px;
    height: 180px;
    background: radial-gradient(circle, rgba(255, 255, 255, 0.17), transparent 70%);
  }

  &--two {
    bottom: -80px;
    left: -30px;
    width: 150px;
    height: 150px;
    background: radial-gradient(circle, rgba(255, 255, 255, 0.1), transparent 70%);
  }
}

.profile-header__bar {
  position: relative;
  z-index: 1;
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.profile-header__title {
  font-size: 17px;
  font-weight: 600;
  letter-spacing: 0.3px;
}

.profile-header__setting {
  display: grid;
  place-items: center;
  width: 34px;
  height: 34px;
  padding: 0;
  border: 1px solid rgba(255, 255, 255, 0.24);
  border-radius: 50%;
  color: #fff;
  background: rgba(255, 255, 255, 0.14);
  backdrop-filter: blur(6px);
}

.profile-user {
  position: relative;
  z-index: 1;
  display: flex;
  align-items: center;
  gap: 13px;
  margin-top: 14px;
}

.profile-avatar {
  width: 62px;
  height: 62px;
  border: 2px solid rgba(255, 255, 255, 0.6);
  font-size: 20px;
  box-shadow: 0 8px 20px rgba(6, 80, 74, 0.2);
}

.profile-avatar__badge {
  position: absolute;
  right: -1px;
  bottom: -1px;
  display: grid;
  place-items: center;
  width: 20px;
  height: 20px;
  border: 2px solid #12b5a5;
  border-radius: 50%;
  color: #12b5a5;
  background: #fff;
  font-size: 9px;
}

.profile-user__info {
  flex: 1;
  min-width: 0;
}

.profile-name {
  font-size: 21px;
  font-weight: 600;
  line-height: 1.3;
  letter-spacing: 0.3px;
}

.profile-phone {
  margin-top: 3px;
  color: rgba(255, 255, 255, 0.7);
  font-size: 10px;
}

.profile-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 5px;
  margin-top: 7px;

  span {
    padding: 2px 7px;
    border-radius: 999px;
    color: rgba(255, 255, 255, 0.9);
    background: rgba(255, 255, 255, 0.16);
    font-size: 9px;
  }
}

.profile-body {
  padding: 0 16px;
}

.profile-skeleton {
  margin-top: -18px;
  padding: 18px;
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

.profile-stats {
  position: relative;
  display: flex;
  align-items: center;
  margin-top: -18px;
  padding: 15px 6px;

  button {
    display: flex;
    flex: 1;
    flex-direction: column;
    align-items: center;
    gap: 2px;
    padding: 0;
    border: none;
    background: transparent;

    strong {
      max-width: 100%;
      overflow: hidden;
      color: #16323a;
      font-size: 16px;
      font-weight: 600;
      white-space: nowrap;
      text-overflow: ellipsis;
    }

    span {
      color: #9aafb7;
      font-size: 9px;
    }
  }
}

.profile-stats__divider {
  width: 1px;
  height: 24px;
  background: #f1f5f6;
}

.info-card {
  padding: 4px 15px;
}

.info-row {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 11px 0;

  & + & {
    border-top: 1px solid #f4f8f8;
  }
}

.info-icon {
  display: grid;
  place-items: center;
  flex-shrink: 0;
  width: 28px;
  height: 28px;
  border-radius: 9px;
  font-size: 14px;

  &--mint {
    color: #0e9e91;
    background: #e7f8f5;
  }

  &--blue {
    color: #3b82f6;
    background: #eaf2fe;
  }

  &--amber {
    color: #d9930a;
    background: #fef4e6;
  }

  &--green {
    color: #16a34a;
    background: #e9f9ef;
  }

  &--pink {
    color: #ec6c8d;
    background: #fff0f4;
  }
}

.info-label {
  color: #6b8089;
  font-size: 11px;
}

.info-value {
  margin-left: auto;
  overflow: hidden;
  color: #16323a;
  font-size: 12px;
  font-weight: 500;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.menu-card {
  padding: 2px 15px;
}

.menu-row {
  display: flex;
  align-items: center;
  gap: 9px;
  width: 100%;
  padding: 11px 0;
  border: none;
  background: transparent;
  text-align: left;

  & + & {
    border-top: 1px solid #f4f8f8;
  }

  &:active {
    opacity: 0.7;
  }
}

.menu-icon {
  display: grid;
  place-items: center;
  flex-shrink: 0;
  width: 30px;
  height: 30px;
  border-radius: 10px;
  font-size: 15px;

  &--mint {
    color: #0e9e91;
    background: #e7f8f5;
  }

  &--blue {
    color: #3b82f6;
    background: #eaf2fe;
  }

  &--amber {
    color: #d9930a;
    background: #fef4e6;
  }

  &--pink {
    color: #ec6c8d;
    background: #fff0f4;
  }

  &--gray {
    color: #8aa0a8;
    background: #f1f5f6;
  }
}

.menu-label {
  color: #16323a;
  font-size: 12px;
}

.menu-value {
  margin-left: auto;
  color: #9aafb7;
  font-size: 10px;
}

.menu-arrow {
  flex-shrink: 0;
  color: #c0d0d5;
}

.logout-btn {
  width: 100%;
  height: 44px;
  margin-top: 18px;
  border: none;
  border-radius: 999px;
  color: #ef4444;
  background: #fff;
  box-shadow: 0 4px 14px rgba(12, 74, 74, 0.05);
  font-size: 13px;
  font-weight: 500;

  &:active {
    background: #fff8f8;
  }
}

.profile-footer {
  margin: 18px 0 4px;
  color: #b2c3c9;
  font-size: 9px;
  text-align: center;
  letter-spacing: 0.2px;
}

.edit {
  display: flex;
  flex-direction: column;
  max-height: 88vh;
}

.edit__head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px;
  padding: 18px 18px 10px;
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

.edit__scroll {
  flex: 1;
  min-height: 0;
  padding: 2px 18px 8px;
  overflow-y: auto;
}

.edit-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 11px 0;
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

.edit-item__label {
  flex-shrink: 0;
  color: #6b8089;
  font-size: 12px;
}

.edit-item__sublabel {
  color: #9aafb7;
  font-size: 11px;
}

.edit-grid {
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  gap: 18px;

  .edit-item {
    padding: 10px 0;
  }
}

.edit-input {
  display: flex;
  align-items: baseline;
  gap: 3px;
  flex: 1;

  input {
    width: 100%;
    text-align: right;
  }

  em {
    color: #9aafb7;
    font-size: 10px;
    font-style: normal;
  }
}

.edit-block {
  padding: 12px 0;
  border-bottom: 1px solid #f4f8f8;
}

.edit-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 7px;
  margin-top: 9px;
}

.edit-chip {
  height: 30px;
  padding: 0 11px;
  border: 1px solid #e7eef0;
  border-radius: 999px;
  color: #6b8089;
  background: #fff;
  font-size: 10px;

  &.is-active {
    border-color: transparent;
    color: #fff;
    background: linear-gradient(135deg, #12b5a5, #38d9c0);
    font-weight: 600;
  }
}

.edit-date {
  flex: 1;
  border: none;
  outline: none;
  color: #16323a;
  background: transparent;
  font-size: 13px;
  text-align: right;
}

.edit-tip {
  margin-top: 12px;
  color: #b2c3c9;
  font-size: 9px;
  line-height: 1.6;
}

.edit__foot {
  flex-shrink: 0;
  padding: 10px 18px calc(14px + env(safe-area-inset-bottom, 0px));
  border-top: 1px solid #f4f8f8;
}
</style>

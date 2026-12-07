<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { showConfirmDialog, showSuccessToast, showToast } from 'vant'
import AppHeader from '@/components/AppHeader.vue'
import { usePatientStore } from '@/stores/patient'
import { formatFullDateTime, formatRelative } from '@/utils/format'

const patient = usePatientStore()

const loading = ref(true)
const loadFailed = ref(false)
const sn = ref('')
const binding = ref(false)
const unbinding = ref(false)

const device = computed(() => patient.device)
const bound = computed(() => patient.deviceBound && Boolean(patient.device))

const statusMeta = computed(() => {
  switch (device.value?.status) {
    case 'ONLINE':
      return { label: '在线', color: '#15803D', background: '#E9F9EF', dot: '#22C55E' }
    case 'FAULT':
      return { label: '故障', color: '#B91C1C', background: '#FDECEC', dot: '#EF4444' }
    default:
      return { label: '离线', color: '#6B8089', background: '#F1F5F6', dot: '#9AAFB7' }
  }
})

const battery = computed(() => Math.min(Math.max(Math.round(device.value?.battery ?? 0), 0), 100))
const batteryColor = computed(() => {
  if (battery.value > 50) return '#22C55E'
  if (battery.value > 20) return '#F59E0B'
  return '#EF4444'
})

const snValid = computed(() => /^[A-Za-z0-9-]{4,32}$/.test(sn.value.trim()))

async function loadData(): Promise<void> {
  loading.value = true
  loadFailed.value = false
  try {
    await patient.loadDevice(true)
  } catch {
    loadFailed.value = true
  } finally {
    loading.value = false
  }
}

async function bind(): Promise<void> {
  if (!snValid.value) {
    showToast({ message: '请输入正确的设备 SN 码', position: 'bottom' })
    return
  }
  if (binding.value) return

  binding.value = true
  try {
    await patient.bind(sn.value.trim())
    sn.value = ''
    showSuccessToast('设备绑定成功')
  } catch {
    showToast({ message: '绑定失败，请检查 SN 是否正确', position: 'bottom' })
  } finally {
    binding.value = false
  }
}

async function unbind(): Promise<void> {
  try {
    await showConfirmDialog({
      title: '解绑设备',
      message: '解绑后将无法自动同步血糖数据，确定继续吗？',
      confirmButtonText: '解绑',
      confirmButtonColor: '#EF4444'
    })
  } catch {
    return
  }

  unbinding.value = true
  try {
    await patient.unbind()
    showSuccessToast('设备已解绑')
  } catch {
    showToast({ message: '解绑失败，请稍后重试', position: 'bottom' })
  } finally {
    unbinding.value = false
  }
}

onMounted(() => {
  void loadData()
})
</script>

<template>
  <div class="page page--no-tab device-page">
    <AppHeader title="设备管理" back />

    <div class="device-body">
      <div v-if="loading" class="skeleton-card gp-card">
        <van-skeleton title avatar :row="5" />
      </div>

      <template v-else>
        <div v-if="loadFailed" class="load-error">
          <van-icon name="warning-o" />
          <span>设备信息加载失败</span>
          <button type="button" @click="loadData">重试</button>
        </div>

        <template v-if="bound && device">
          <section class="device-hero">
            <span class="device-hero__glow" />
            <div class="device-hero__top">
              <div>
                <p class="device-hero__kicker">我的设备</p>
                <h1 class="device-hero__model">{{ device.model }}</h1>
                <p class="device-hero__sn">SN {{ device.sn }}</p>
              </div>
              <span
                class="device-status"
                :style="{
                  color: statusMeta.color,
                  background: statusMeta.background
                }"
              >
                <i :style="{ background: statusMeta.dot }" />
                {{ statusMeta.label }}
              </span>
            </div>

            <div class="device-illustration">
              <svg viewBox="0 0 240 116" width="100%" height="116" aria-hidden="true">
                <defs>
                  <linearGradient id="device-body" x1="0" y1="0" x2="1" y2="1">
                    <stop offset="0" stop-color="#FFFFFF" stop-opacity="0.96" />
                    <stop offset="1" stop-color="#DDF7F2" stop-opacity="0.85" />
                  </linearGradient>
                </defs>
                <ellipse cx="120" cy="102" rx="64" ry="8" fill="rgba(6,80,74,0.08)" />
                <rect x="72" y="14" width="96" height="80" rx="22" fill="url(#device-body)" stroke="rgba(255,255,255,0.8)" />
                <rect x="86" y="28" width="68" height="42" rx="12" fill="#0E9E92" />
                <path
                  d="M94 50h9l4-9 6 18 5-11 3 4h11"
                  fill="none"
                  stroke="#8CFFE3"
                  stroke-width="2"
                  stroke-linecap="round"
                  stroke-linejoin="round"
                />
                <circle cx="120" cy="82" r="3.4" fill="#12B5A5" opacity="0.5" />
                <path d="M66 42c-8 0-12 5-12 12s4 12 12 12" fill="none" stroke="rgba(255,255,255,0.8)" stroke-width="6" stroke-linecap="round" />
                <path d="M174 42c8 0 12 5 12 12s-4 12-12 12" fill="none" stroke="rgba(255,255,255,0.8)" stroke-width="6" stroke-linecap="round" />
              </svg>
            </div>

            <div class="battery">
              <div class="battery__head">
                <span>设备电量</span>
                <strong class="num" :style="{ color: batteryColor }">{{ battery }}%</strong>
              </div>
              <div class="battery__track">
                <span
                  class="battery__fill"
                  :style="{ width: `${battery}%`, background: batteryColor }"
                />
              </div>
            </div>
          </section>

          <section class="info-card gp-card">
            <div class="info-row">
              <span class="info-label">设备型号</span>
              <span class="info-value">{{ device.model }}</span>
            </div>
            <div class="info-row">
              <span class="info-label">序列号</span>
              <span class="info-value num">{{ device.sn }}</span>
            </div>
            <div class="info-row">
              <span class="info-label">固件版本</span>
              <span class="info-value">{{ device.firmwareVersion || '—' }}</span>
            </div>
            <div class="info-row">
              <span class="info-label">最后心跳</span>
              <span class="info-value">
                {{ device.lastHeartbeatAt ? formatFullDateTime(device.lastHeartbeatAt) : '—' }}
                <em v-if="device.lastHeartbeatAt">{{ formatRelative(device.lastHeartbeatAt) }}</em>
              </span>
            </div>
          </section>

          <div class="device-tip">
            <van-icon name="info-o" size="13" />
            设备在线时会自动同步血糖数据，断开连接后会切换为手动记录
          </div>

          <van-button
            block
            round
            plain
            type="primary"
            class="unbind-btn"
            :loading="unbinding"
            @click="unbind"
          >
            解绑设备
          </van-button>
        </template>

        <template v-else>
          <section class="unbound-hero gp-card">
            <div class="unbound-art">
              <span class="unbound-art__ring" />
              <span class="unbound-art__device">
                <svg viewBox="0 0 64 64" width="44" height="44" fill="none" aria-hidden="true">
                  <rect x="14" y="6" width="36" height="52" rx="12" stroke="currentColor" stroke-width="2" />
                  <rect x="21" y="16" width="22" height="20" rx="5" fill="currentColor" opacity="0.12" />
                  <path d="M24 26h4l2-4 2.5 8 2.5-6 1 2h4" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round" />
                  <circle cx="32" cy="46" r="2" fill="currentColor" opacity="0.5" />
                </svg>
              </span>
              <span class="unbound-art__dot unbound-art__dot--one" />
              <span class="unbound-art__dot unbound-art__dot--two" />
            </div>
            <h1 class="unbound-title">还没有绑定设备</h1>
            <p class="unbound-desc">
              绑定 GlucoPilot 智能血糖仪<br />
              血糖数据自动同步，测量更省心
            </p>
          </section>

          <section class="bind-card gp-card">
            <div class="bind-card__head">
              <h2>绑定新设备</h2>
              <span>输入设备背面的 SN 码</span>
            </div>
            <div class="bind-input">
              <van-icon name="scan" size="17" />
              <input
                v-model="sn"
                type="text"
                maxlength="32"
                placeholder="例如 GP-2024-0001"
                autocomplete="off"
                @keydown.enter="bind"
              />
            </div>
            <van-button
              block
              round
              type="primary"
              class="bind-btn"
              :loading="binding"
              :disabled="!snValid"
              @click="bind"
            >
              绑定设备
            </van-button>
            <p class="bind-tip">绑定即表示同意设备数据用于健康分析</p>
          </section>

          <section class="help-card gp-card">
            <h2 class="help-title">绑定遇到问题？</h2>
            <div class="help-row">
              <span class="help-index">1</span>
              <p>设备 SN 码位于设备背面或包装盒侧面</p>
            </div>
            <div class="help-row">
              <span class="help-index">2</span>
              <p>请确保设备已开机，且指示灯处于闪烁状态</p>
            </div>
            <div class="help-row">
              <span class="help-index">3</span>
              <p>一个设备只能绑定一个账号，如需换绑请先解绑</p>
            </div>
          </section>
        </template>
      </template>
    </div>
  </div>
</template>

<style scoped lang="scss">
.device-body {
  padding: 14px 16px calc(24px + env(safe-area-inset-bottom, 0px));
}

.skeleton-card {
  padding: 18px;
}

.load-error {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-bottom: 12px;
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

.device-hero {
  position: relative;
  padding: 17px 17px 14px;
  overflow: hidden;
  border-radius: 22px;
  color: #fff;
  background: linear-gradient(135deg, #0e9e92 0%, #12b5a5 48%, #38d9c0 100%);
  box-shadow: 0 12px 28px rgba(18, 181, 165, 0.26);
}

.device-hero__glow {
  position: absolute;
  top: -70px;
  right: -40px;
  width: 180px;
  height: 180px;
  border-radius: 50%;
  background: radial-gradient(circle, rgba(255, 255, 255, 0.18), transparent 70%);
}

.device-hero__top {
  position: relative;
  z-index: 1;
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px;
}

.device-hero__kicker {
  color: rgba(255, 255, 255, 0.7);
  font-size: 10px;
}

.device-hero__model {
  margin-top: 2px;
  font-size: 24px;
  font-weight: 600;
  letter-spacing: 0.3px;
}

.device-hero__sn {
  margin-top: 2px;
  color: rgba(255, 255, 255, 0.65);
  font-size: 9px;
}

.device-status {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  flex-shrink: 0;
  padding: 4px 9px;
  border-radius: 999px;
  font-size: 9px;
  font-weight: 600;

  i {
    width: 5px;
    height: 5px;
    border-radius: 50%;
    animation: gp-pulse 2s ease-in-out infinite;
  }
}

.device-illustration {
  position: relative;
  z-index: 1;
  margin: 2px 0 0;
}

.battery {
  position: relative;
  z-index: 1;
  padding: 9px 11px;
  border: 1px solid rgba(255, 255, 255, 0.18);
  border-radius: 11px;
  background: rgba(255, 255, 255, 0.12);
  backdrop-filter: blur(6px);
}

.battery__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  color: rgba(255, 255, 255, 0.8);
  font-size: 9px;

  span {
    display: inline-flex;
    align-items: center;
    gap: 4px;
  }

  strong {
    font-size: 11px;
    font-weight: 600;
  }
}

.battery__track {
  height: 5px;
  margin-top: 6px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.22);
  overflow: hidden;
}

.battery__fill {
  display: block;
  height: 100%;
  border-radius: 999px;
  transition: width 0.5s ease;
}

.info-card {
  margin-top: 12px;
  padding: 4px 16px;
}

.info-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 12px 0;

  & + & {
    border-top: 1px solid #f4f8f8;
  }
}

.info-label {
  color: #6b8089;
  font-size: 11px;
}

.info-value {
  display: inline-flex;
  align-items: baseline;
  gap: 5px;
  color: #16323a;
  font-size: 12px;
  font-weight: 500;

  em {
    color: #b2c3c9;
    font-size: 9px;
    font-style: normal;
  }
}

.device-tip {
  display: flex;
  align-items: flex-start;
  gap: 6px;
  margin-top: 12px;
  padding: 10px 12px;
  border-radius: 11px;
  color: #0e7c72;
  background: #eefaf8;
  font-size: 9px;
  line-height: 1.6;
}

.unbind-btn {
  margin-top: 18px;
  color: #ef4444 !important;
  border-color: rgba(239, 68, 68, 0.25) !important;
  background: #fff5f5 !important;
}

.unbound-hero {
  display: flex;
  flex-direction: column;
  align-items: center;
  padding: 26px 20px 24px;
  text-align: center;
}

.unbound-art {
  position: relative;
  display: grid;
  place-items: center;
  width: 108px;
  height: 108px;
  margin-bottom: 8px;
}

.unbound-art__ring {
  position: absolute;
  inset: 4px;
  border-radius: 50%;
  background: radial-gradient(circle, rgba(18, 181, 165, 0.12), transparent 66%);
  animation: gp-pulse 4s ease-in-out infinite;
}

.unbound-art__device {
  position: relative;
  display: grid;
  place-items: center;
  width: 66px;
  height: 66px;
  border: 3px solid #fff;
  border-radius: 22px;
  color: #12b5a5;
  background: #e7f8f5;
  box-shadow: 0 10px 24px rgba(18, 181, 165, 0.16);
}

.unbound-art__dot {
  position: absolute;
  border-radius: 50%;
  background: #38d9c0;
  opacity: 0.4;

  &--one {
    top: 14px;
    right: 12px;
    width: 6px;
    height: 6px;
  }

  &--two {
    bottom: 18px;
    left: 8px;
    width: 4px;
    height: 4px;
  }
}

.unbound-title {
  color: #16323a;
  font-size: 18px;
  font-weight: 600;
}

.unbound-desc {
  margin-top: 6px;
  color: #9aafb7;
  font-size: 11px;
  line-height: 1.7;
}

.bind-card {
  margin-top: 12px;
  padding: 16px;
}

.bind-card__head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 8px;

  h2 {
    color: #16323a;
    font-size: 15px;
    font-weight: 600;
  }

  span {
    color: #b2c3c9;
    font-size: 9px;
  }
}

.bind-input {
  display: flex;
  align-items: center;
  gap: 8px;
  height: 46px;
  margin-top: 12px;
  padding: 0 13px;
  border: 1px solid #e7eef0;
  border-radius: 12px;
  color: #9aafb7;
  background: #f9fcfc;
  transition: border-color 0.18s ease;

  &:focus-within {
    border-color: rgba(18, 181, 165, 0.45);
    background: #fff;
  }

  input {
    flex: 1;
    min-width: 0;
    padding: 0;
    border: none;
    outline: none;
    color: #16323a;
    background: transparent;
    font-size: 13px;
    letter-spacing: 0.4px;

    &::placeholder {
      color: #c0d0d5;
      letter-spacing: 0;
    }
  }
}

.bind-btn {
  margin-top: 14px;
}

.bind-tip {
  margin-top: 9px;
  color: #b2c3c9;
  font-size: 9px;
  text-align: center;
}

.help-card {
  margin-top: 12px;
  padding: 16px;
}

.help-title {
  color: #16323a;
  font-size: 13px;
  font-weight: 600;
}

.help-row {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  margin-top: 10px;

  p {
    color: #6b8089;
    font-size: 10px;
    line-height: 1.65;
  }
}

.help-index {
  display: grid;
  place-items: center;
  flex-shrink: 0;
  width: 17px;
  height: 17px;
  margin-top: 1px;
  border-radius: 50%;
  color: #0e9e91;
  background: #e7f8f5;
  font-size: 9px;
  font-weight: 600;
}
</style>

import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import {
  bindDevice as bindDeviceApi,
  getDevice,
  getProfile,
  unbindDevice as unbindDeviceApi,
  updateProfile as updateProfileApi
} from '@/api/patient'
import type {
  DeviceInfo,
  PatientProfile,
  PatientProfileUpdate
} from '@/types'

export const usePatientStore = defineStore('patient', () => {
  const profile = ref<PatientProfile | null>(null)
  const device = ref<DeviceInfo | null>(null)
  const deviceBound = ref(false)
  const profileLoading = ref(false)
  const deviceLoading = ref(false)

  const nickname = computed(() => profile.value?.nickname || '糖友')
  const avatar = computed(() => profile.value?.avatar ?? null)
  const pointsBalance = computed(() => profile.value?.pointsBalance ?? 0)
  const targetLow = computed(() => profile.value?.targetLow ?? 3.9)
  const targetHigh = computed(() => profile.value?.targetHigh ?? 10)

  async function loadProfile(force = false): Promise<PatientProfile> {
    if (profile.value && !force) return profile.value
    profileLoading.value = true
    try {
      const data = await getProfile()
      profile.value = data
      return data
    } finally {
      profileLoading.value = false
    }
  }

  async function loadDevice(force = false): Promise<DeviceInfo | null> {
    if (deviceBound.value && device.value && !force) return device.value
    deviceLoading.value = true
    try {
      const data = await getDevice()
      deviceBound.value = data.bound
      device.value = data.device
      return data.device
    } finally {
      deviceLoading.value = false
    }
  }

  function setProfile(data: PatientProfile): void {
    profile.value = data
  }

  function patchProfile(patch: Partial<PatientProfile>): void {
    profile.value = profile.value ? { ...profile.value, ...patch } : null
  }

  function setPoints(points: number): void {
    if (profile.value) profile.value = { ...profile.value, pointsBalance: points }
  }

  async function updateProfile(payload: PatientProfileUpdate): Promise<PatientProfile> {
    const data = await updateProfileApi(payload)
    if (data && typeof data.id === 'number') {
      profile.value = data
      return data
    }
    const merged = { ...(profile.value ?? {}), ...payload } as PatientProfile
    profile.value = merged
    return merged
  }

  async function bind(sn: string): Promise<void> {
    const result = await bindDeviceApi(sn)
    deviceBound.value = result?.bound ?? true
    device.value = result?.device ?? null
    try {
      await loadDevice(true)
    } catch {
      // 绑定已成功，设备详情刷新失败不阻断流程
    }
  }

  async function unbind(): Promise<void> {
    await unbindDeviceApi()
    deviceBound.value = false
    device.value = null
  }

  function reset(): void {
    profile.value = null
    device.value = null
    deviceBound.value = false
    profileLoading.value = false
    deviceLoading.value = false
  }

  return {
    profile,
    device,
    deviceBound,
    profileLoading,
    deviceLoading,
    nickname,
    avatar,
    pointsBalance,
    targetLow,
    targetHigh,
    loadProfile,
    loadDevice,
    setProfile,
    patchProfile,
    setPoints,
    updateProfile,
    bind,
    unbind,
    reset
  }
})

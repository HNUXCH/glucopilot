<script setup lang="ts">
import { computed } from 'vue'
import { useRouter, type RouteLocationRaw } from 'vue-router'

const props = withDefaults(
  defineProps<{
    variant?: 'home' | 'page'
    title?: string
    subtitle?: string
    back?: boolean
    backTo?: RouteLocationRaw
    avatar?: string | null
    initials?: string
    showAvatar?: boolean
    deviceText?: string
    deviceOnline?: boolean
    deviceBound?: boolean
    showDevice?: boolean
  }>(),
  {
    variant: 'page',
    title: '',
    subtitle: '',
    back: false,
    avatar: null,
    initials: '糖',
    showAvatar: false,
    deviceText: '',
    deviceOnline: true,
    deviceBound: false,
    showDevice: false
  }
)

const emit = defineEmits<{
  'avatar-click': []
  'device-click': []
}>()

const router = useRouter()

const avatarLetter = computed(() => props.initials.trim().slice(0, 1) || '糖')

function goBack(): void {
  if (props.backTo) {
    void router.replace(props.backTo)
    return
  }
  const state = window.history.state as { back?: string | null } | null
  if (state?.back) {
    router.back()
  } else {
    void router.replace('/')
  }
}
</script>

<template>
  <header v-if="variant === 'home'" class="home-header">
    <span class="home-header__deco home-header__deco--one" />
    <span class="home-header__deco home-header__deco--two" />
    <svg
      class="home-header__wave"
      viewBox="0 0 480 90"
      preserveAspectRatio="none"
      aria-hidden="true"
    >
      <path
        d="M0,48 C80,90 160,6 250,42 C340,78 400,20 480,44 L480,90 L0,90 Z"
        fill="rgba(255,255,255,0.07)"
      />
      <path
        d="M0,64 C90,100 180,28 280,58 C370,86 430,48 480,62 L480,90 L0,90 Z"
        fill="rgba(255,255,255,0.09)"
      />
    </svg>

    <div class="home-header__top">
      <div class="home-header__greet">
        <p class="home-header__hello">{{ title }}</p>
        <p class="home-header__date">{{ subtitle }}</p>
      </div>
      <button
        v-if="showAvatar"
        class="home-header__avatar"
        type="button"
        aria-label="进入我的"
        @click="emit('avatar-click')"
      >
        <span class="gp-avatar gp-avatar--ring home-header__avatar-img">
          <img v-if="avatar" :src="avatar" alt="头像" />
          <span v-else>{{ avatarLetter }}</span>
        </span>
        <i class="home-header__online" />
      </button>
    </div>

    <button
      v-if="showDevice"
      class="home-header__device"
      type="button"
      @click="emit('device-click')"
    >
      <i
        class="home-header__device-dot"
        :class="{ 'is-off': !deviceBound || !deviceOnline }"
      />
      <span class="home-header__device-text">{{ deviceText }}</span>
      <van-icon name="arrow" size="10" class="home-header__device-arrow" />
    </button>
  </header>

  <header v-else class="page-header">
    <button
      v-if="back"
      class="page-header__back"
      type="button"
      aria-label="返回"
      @click="goBack"
    >
      <van-icon name="arrow-left" size="17" />
    </button>
    <h1 class="page-header__title">{{ title }}</h1>
    <div class="page-header__right">
      <slot name="right" />
    </div>
  </header>
</template>

<style scoped lang="scss">
.home-header {
  position: relative;
  padding: calc(20px + env(safe-area-inset-top, 0px)) 20px 30px;
  overflow: hidden;
  border-radius: 0 0 30px 30px;
  background: linear-gradient(135deg, #0ea79b 0%, #12b5a5 48%, #38d9c0 100%);
  box-shadow: 0 12px 30px rgba(18, 181, 165, 0.22);
  color: #fff;
}

.home-header__deco {
  position: absolute;
  border-radius: 50%;
  pointer-events: none;

  &--one {
    top: -96px;
    right: -54px;
    width: 210px;
    height: 210px;
    background: radial-gradient(circle, rgba(255, 255, 255, 0.18), rgba(255, 255, 255, 0));
  }

  &--two {
    bottom: -70px;
    left: -50px;
    width: 170px;
    height: 170px;
    background: radial-gradient(circle, rgba(255, 255, 255, 0.12), rgba(255, 255, 255, 0));
  }
}

.home-header__wave {
  position: absolute;
  left: 0;
  right: 0;
  bottom: 0;
  width: 100%;
  height: 64px;
  pointer-events: none;
}

.home-header__top {
  position: relative;
  z-index: 1;
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 14px;
}

.home-header__hello {
  font-size: 21px;
  font-weight: 600;
  line-height: 1.3;
  letter-spacing: 0.3px;
  text-shadow: 0 1px 8px rgba(6, 74, 69, 0.12);
}

.home-header__date {
  margin-top: 5px;
  color: rgba(255, 255, 255, 0.76);
  font-size: 12px;
  letter-spacing: 0.2px;
}

.home-header__avatar {
  position: relative;
  flex-shrink: 0;
  padding: 0;
  border: none;
  background: transparent;
  line-height: 0;
}

.home-header__avatar-img {
  width: 46px;
  height: 46px;
  border: 1px solid rgba(255, 255, 255, 0.5);
  font-size: 17px;
  box-shadow: 0 6px 16px rgba(6, 80, 74, 0.18);
  background: rgba(255, 255, 255, 0.26);
}

.home-header__online {
  position: absolute;
  right: 1px;
  bottom: 1px;
  width: 10px;
  height: 10px;
  border: 2px solid #12b5a5;
  border-radius: 50%;
  background: #7cffd8;
}

.home-header__device {
  position: relative;
  z-index: 1;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  margin-top: 18px;
  padding: 6px 10px;
  border: 1px solid rgba(255, 255, 255, 0.24);
  border-radius: 999px;
  color: rgba(255, 255, 255, 0.94);
  background: rgba(255, 255, 255, 0.16);
  font-size: 11px;
  line-height: 1.3;
  backdrop-filter: blur(8px);
  -webkit-backdrop-filter: blur(8px);
  transition: transform 0.18s ease;

  &:active {
    transform: scale(0.97);
  }
}

.home-header__device-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #7cffd8;
  animation: gp-pulse-ring 2.4s ease-out infinite;

  &.is-off {
    background: rgba(255, 255, 255, 0.55);
    animation: none;
  }
}

.home-header__device-arrow {
  opacity: 0.7;
}

.page-header {
  position: sticky;
  top: 0;
  z-index: 30;
  display: flex;
  align-items: center;
  justify-content: center;
  height: 56px;
  padding: 0 14px;
  background: rgba(244, 247, 249, 0.9);
  border-bottom: 1px solid rgba(237, 242, 243, 0.9);
  backdrop-filter: blur(16px);
  -webkit-backdrop-filter: blur(16px);
}

.page-header__back {
  position: absolute;
  left: 14px;
  display: grid;
  place-items: center;
  width: 36px;
  height: 36px;
  padding: 0;
  border: none;
  border-radius: 50%;
  color: #16323a;
  background: #fff;
  box-shadow: 0 4px 12px rgba(12, 74, 74, 0.08);
  transition: transform 0.16s ease;

  &:active {
    transform: scale(0.92);
  }
}

.page-header__title {
  max-width: 60%;
  overflow: hidden;
  color: #16323a;
  font-size: 17px;
  font-weight: 600;
  letter-spacing: 0.2px;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.page-header__right {
  position: absolute;
  right: 14px;
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 36px;
  justify-content: flex-end;
  color: #12b5a5;
  font-size: 12px;

  :deep(button) {
    padding: 0;
    border: none;
    color: #12b5a5;
    background: transparent;
    font-size: 12px;
  }
}
</style>

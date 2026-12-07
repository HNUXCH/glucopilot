<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { showSuccessToast, showToast } from 'vant'
import { useAuthStore } from '@/stores/auth'
import { usePatientStore } from '@/stores/patient'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const patient = usePatientStore()

const openId = ref('')
const loading = ref(false)

const redirect = computed(() => {
  const target = route.query.redirect
  return typeof target === 'string' && target.startsWith('/') ? target : '/'
})

async function login(useDemo = false): Promise<void> {
  if (useDemo) openId.value = 'demo-patient-1'
  const id = openId.value.trim()
  if (!id) {
    showToast({ message: '请输入 OpenID 或使用体验账号', position: 'bottom' })
    return
  }
  if (loading.value) return

  loading.value = true
  try {
    const result = await auth.login({ openId: id })
    patient.setProfile(result.patient)
    showSuccessToast(`欢迎回来，${result.patient.nickname}`)
    await router.replace(redirect.value)
  } catch (error) {
    showToast({
      message: error instanceof Error && error.message ? error.message : '登录失败，请稍后重试',
      position: 'bottom'
    })
  } finally {
    loading.value = false
  }
}

function fillDemoId(): void {
  openId.value = 'demo-patient-1'
}
</script>

<template>
  <div class="login-page">
    <div class="login-bg">
      <span class="login-bg__circle login-bg__circle--one" />
      <span class="login-bg__circle login-bg__circle--two" />
      <span class="login-bg__circle login-bg__circle--three" />
      <svg
        class="login-bg__wave"
        viewBox="0 0 480 220"
        preserveAspectRatio="none"
        aria-hidden="true"
      >
        <path
          d="M0,112 C62,70 120,154 196,120 C272,86 326,148 396,112 C432,94 458,100 480,88 L480,220 L0,220 Z"
          fill="rgba(255,255,255,0.06)"
        />
        <path
          d="M0,152 C74,110 140,186 220,150 C300,114 360,176 430,142 C452,131 468,132 480,125 L480,220 L0,220 Z"
          fill="rgba(255,255,255,0.08)"
        />
      </svg>
    </div>

    <div class="login-hero">
      <div class="brand">
        <span class="brand__logo">
          <svg viewBox="0 0 32 32" width="24" height="24" fill="none" aria-hidden="true">
            <path
              d="M16 5c4.1 5.1 7.5 9.5 7.5 13.4C23.5 23.2 20.1 26 16 26s-7.5-2.8-7.5-7.6C8.5 14.5 11.9 10.1 16 5Z"
              fill="currentColor"
              fill-opacity="0.95"
            />
            <path
              d="M10 17h3.2l1.4-3 2.2 6 1.5-3.5 1 2H22"
              stroke="#12B5A5"
              stroke-width="1.5"
              stroke-linecap="round"
              stroke-linejoin="round"
            />
          </svg>
        </span>
        <div class="brand__text">
          <span class="brand__name">糖航 GlucoPilot</span>
          <span class="brand__sub">AI 糖尿病全周期管理</span>
        </div>
        <span class="brand__version">v1.0</span>
      </div>

      <div class="hero-copy">
        <h1 class="hero-title">让每一次血糖<br />都被温柔看见</h1>
        <p class="hero-desc">记录、解读、陪伴，AI 健康顾问糖糖<br />陪你走好控糖的每一天</p>
      </div>

      <div class="hero-card">
        <div class="hero-card__head">
          <span class="hero-card__live"><i />今日血糖曲线</span>
          <span class="hero-card__range">目标 3.9 - 10.0</span>
        </div>
        <svg viewBox="0 0 260 98" preserveAspectRatio="none" aria-hidden="true">
          <defs>
            <linearGradient id="login-area" x1="0" y1="0" x2="0" y2="1">
              <stop offset="0%" stop-color="#FFFFFF" stop-opacity="0.3" />
              <stop offset="100%" stop-color="#FFFFFF" stop-opacity="0" />
            </linearGradient>
            <linearGradient id="login-line" x1="0" y1="0" x2="1" y2="0">
              <stop offset="0%" stop-color="#B9FFF0" />
              <stop offset="100%" stop-color="#FFFFFF" />
            </linearGradient>
          </defs>
          <rect x="0" y="30" width="260" height="40" fill="rgba(255,255,255,0.07)" rx="4" />
          <path
            d="M0,72 C16,64 26,50 42,54 C58,58 66,34 82,39 C98,44 106,68 122,60 C138,52 146,26 162,32 C178,38 186,56 202,44 C218,32 230,38 244,26 C250,21 256,20 260,17 L260,98 L0,98 Z"
            fill="url(#login-area)"
          />
          <path
            class="hero-line"
            d="M0,72 C16,64 26,50 42,54 C58,58 66,34 82,39 C98,44 106,68 122,60 C138,52 146,26 162,32 C178,38 186,56 202,44 C218,32 230,38 244,26 C250,21 256,20 260,17"
            fill="none"
            stroke="url(#login-line)"
            stroke-width="2.4"
            stroke-linecap="round"
            stroke-linejoin="round"
          />
          <circle cx="82" cy="39" r="3.4" fill="#FFFFFF" />
          <circle cx="162" cy="32" r="3.4" fill="#FFFFFF" />
          <circle cx="244" cy="26" r="3.4" fill="#FFFFFF" />
        </svg>
        <div class="hero-chip hero-chip--tir">
          <span>TIR</span>
          <strong>71%</strong>
        </div>
        <div class="hero-chip hero-chip--ai">
          <i />
          AI 糖糖在线
        </div>
      </div>

      <div class="hero-trust">
        <span><van-icon name="passed" size="11" /> 医疗级数据加密</span>
        <span><van-icon name="clock-o" size="11" /> 7×24 小时陪伴</span>
      </div>
    </div>

    <section class="login-sheet">
      <div class="login-sheet__handle" />
      <h2 class="login-title">欢迎回来</h2>
      <p class="login-sub">登录后查看你的血糖健康档案</p>

      <div class="login-input">
        <van-icon name="user-o" size="18" />
        <input
          v-model="openId"
          type="text"
          maxlength="40"
          placeholder="请输入 OpenID"
          autocomplete="username"
          @keydown.enter="login(false)"
        />
        <button v-if="openId" class="login-input__clear" type="button" @click="openId = ''">
          <van-icon name="cross" size="12" />
        </button>
      </div>

      <van-button
        block
        round
        type="primary"
        class="login-btn"
        :loading="loading"
        :disabled="loading"
        @click="login(false)"
      >
        登 录
      </van-button>

      <button class="demo-btn" type="button" :disabled="loading" @click="login(true)">
        <span class="demo-btn__icon">
          <van-icon name="smile-o" size="15" />
        </span>
        直接使用体验账号
        <van-icon name="arrow" size="11" />
      </button>

      <div class="demo-hint">
        <span>演示账号：demo-patient-1</span>
        <button type="button" @click="fillDemoId">填入</button>
      </div>

      <p class="login-agreement">
        登录即表示同意《用户服务协议》与《隐私政策》
      </p>
    </section>
  </div>
</template>

<style scoped lang="scss">
.login-page {
  position: relative;
  display: flex;
  flex-direction: column;
  min-height: 100vh;
  min-height: 100dvh;
  background: #0b857b;
}

.login-bg {
  position: absolute;
  inset: 0;
  overflow: hidden;
  background: linear-gradient(165deg, #0b857b 0%, #0fa596 36%, #12b5a5 64%, #6fe3d2 100%);
}

.login-bg__circle {
  position: absolute;
  border-radius: 50%;

  &--one {
    top: -100px;
    right: -80px;
    width: 260px;
    height: 260px;
    background: radial-gradient(circle, rgba(255, 255, 255, 0.16), transparent 68%);
  }

  &--two {
    top: 180px;
    left: -90px;
    width: 220px;
    height: 220px;
    background: radial-gradient(circle, rgba(255, 255, 255, 0.1), transparent 70%);
  }

  &--three {
    top: 330px;
    right: -40px;
    width: 120px;
    height: 120px;
    background: radial-gradient(circle, rgba(255, 255, 255, 0.12), transparent 70%);
  }
}

.login-bg__wave {
  position: absolute;
  right: 0;
  bottom: 0;
  left: 0;
  width: 100%;
  height: 260px;
}

.login-hero {
  position: relative;
  z-index: 1;
  display: flex;
  flex: 1;
  flex-direction: column;
  padding: calc(16px + env(safe-area-inset-top, 0px)) 22px 24px;
  color: #fff;
}

.brand {
  display: flex;
  align-items: center;
  gap: 9px;
}

.brand__logo {
  display: grid;
  place-items: center;
  width: 40px;
  height: 40px;
  border: 1px solid rgba(255, 255, 255, 0.3);
  border-radius: 13px;
  color: #fff;
  background: rgba(255, 255, 255, 0.18);
  backdrop-filter: blur(8px);
  box-shadow: 0 6px 16px rgba(6, 80, 74, 0.16);
}

.brand__text {
  display: flex;
  flex-direction: column;
  gap: 1px;
}

.brand__name {
  font-size: 15px;
  font-weight: 600;
  letter-spacing: 0.3px;
}

.brand__sub {
  color: rgba(255, 255, 255, 0.64);
  font-size: 9px;
  letter-spacing: 0.3px;
}

.brand__version {
  margin-left: auto;
  padding: 2px 7px;
  border: 1px solid rgba(255, 255, 255, 0.22);
  border-radius: 999px;
  color: rgba(255, 255, 255, 0.72);
  font-size: 8px;
}

.hero-copy {
  margin-top: 30px;
}

.hero-title {
  font-size: 27px;
  font-weight: 600;
  line-height: 1.38;
  letter-spacing: 0.5px;
  text-shadow: 0 2px 14px rgba(6, 74, 69, 0.16);
}

.hero-desc {
  margin-top: 10px;
  color: rgba(255, 255, 255, 0.72);
  font-size: 11px;
  line-height: 1.75;
  letter-spacing: 0.2px;
}

.hero-card {
  position: relative;
  margin-top: 20px;
  padding: 12px 14px 8px;
  overflow: visible;
  border: 1px solid rgba(255, 255, 255, 0.2);
  border-radius: 18px;
  background: rgba(255, 255, 255, 0.13);
  box-shadow: 0 14px 32px rgba(5, 67, 62, 0.14);
  backdrop-filter: blur(14px);
  -webkit-backdrop-filter: blur(14px);
}

.hero-card__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  color: rgba(255, 255, 255, 0.78);
  font-size: 9px;
}

.hero-card__live {
  display: inline-flex;
  align-items: center;
  gap: 5px;

  i {
    width: 5px;
    height: 5px;
    border-radius: 50%;
    background: #9dffe4;
    animation: gp-pulse 1.9s ease-in-out infinite;
  }
}

.hero-card__range {
  color: rgba(255, 255, 255, 0.55);
}

.hero-card svg {
  display: block;
  width: 100%;
  height: 92px;
  margin-top: 2px;
  overflow: visible;
}

.hero-line {
  stroke-dasharray: 480;
  stroke-dashoffset: 480;
  animation: draw-line 2.2s ease-out 0.2s forwards;
}

@keyframes draw-line {
  to {
    stroke-dashoffset: 0;
  }
}

.hero-chip {
  position: absolute;
  display: flex;
  align-items: center;
  gap: 4px;
  padding: 4px 9px;
  border: 1px solid rgba(255, 255, 255, 0.26);
  border-radius: 999px;
  color: #fff;
  background: rgba(7, 94, 86, 0.5);
  box-shadow: 0 5px 14px rgba(5, 60, 56, 0.18);
  backdrop-filter: blur(8px);
  font-size: 8px;

  &--tir {
    right: 14px;
    bottom: 30px;

    span {
      color: rgba(255, 255, 255, 0.66);
    }

    strong {
      font-size: 11px;
      font-weight: 600;
    }
  }

  &--ai {
    top: 38px;
    left: 12px;
    background: rgba(255, 255, 255, 0.92);
    color: #0b7c72;
    font-weight: 600;

    i {
      width: 5px;
      height: 5px;
      border-radius: 50%;
      background: #22c55e;
      animation: gp-pulse 1.8s ease-in-out infinite;
    }
  }
}

.hero-trust {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-top: auto;
  padding-top: 18px;
  color: rgba(255, 255, 255, 0.62);
  font-size: 9px;

  span {
    display: inline-flex;
    align-items: center;
    gap: 4px;
  }
}

.login-sheet {
  position: relative;
  z-index: 2;
  flex-shrink: 0;
  padding: 12px 22px calc(16px + env(safe-area-inset-bottom, 0px));
  border-radius: 30px 30px 0 0;
  background: #fff;
  box-shadow: 0 -14px 40px rgba(6, 74, 69, 0.16);
}

.login-sheet__handle {
  width: 36px;
  height: 4px;
  margin: 0 auto 14px;
  border-radius: 999px;
  background: #e7efef;
}

.login-title {
  color: #16323a;
  font-size: 21px;
  font-weight: 600;
  letter-spacing: 0.2px;
}

.login-sub {
  margin-top: 4px;
  color: #9aafb7;
  font-size: 11px;
}

.login-input {
  display: flex;
  align-items: center;
  gap: 9px;
  height: 50px;
  margin-top: 16px;
  padding: 0 14px;
  border: 1px solid #e7efef;
  border-radius: 14px;
  color: #9aafb7;
  background: #f6fafa;
  transition:
    border-color 0.2s ease,
    background 0.2s ease;

  &:focus-within {
    border-color: rgba(18, 181, 165, 0.45);
    background: #fff;
    box-shadow: 0 0 0 3px rgba(18, 181, 165, 0.06);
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

    &::placeholder {
      color: #b6c6cb;
    }
  }
}

.login-input__clear {
  display: grid;
  place-items: center;
  width: 20px;
  height: 20px;
  padding: 0;
  border: none;
  border-radius: 50%;
  color: #9aafb7;
  background: #e9f1f1;
}

.login-btn {
  height: 48px;
  margin-top: 14px;
  font-size: 15px;
  letter-spacing: 3px;
}

.demo-btn {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  width: 100%;
  height: 44px;
  margin-top: 9px;
  border: none;
  border-radius: 999px;
  color: #0e9e91;
  background: #eefaf8;
  font-size: 12px;
  font-weight: 500;
  transition: background 0.18s ease;

  &:active {
    background: #e3f7f3;
  }

  &:disabled {
    opacity: 0.6;
  }
}

.demo-btn__icon {
  display: grid;
  place-items: center;
  width: 22px;
  height: 22px;
  border-radius: 50%;
  color: #0e9e91;
  background: #fff;
}

.demo-hint {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  margin-top: 10px;
  color: #b2c3c9;
  font-size: 9px;

  button {
    padding: 0;
    border: none;
    color: #12b5a5;
    background: transparent;
    font-size: 9px;
    text-decoration: underline;
    text-underline-offset: 2px;
  }
}

.login-agreement {
  margin-top: 14px;
  color: #c0d0d5;
  font-size: 8px;
  text-align: center;
}
</style>

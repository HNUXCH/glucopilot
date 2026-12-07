<template>
  <div class="login-page">
    <section class="hero">
      <div class="hero__grid" aria-hidden="true" />
      <div class="hero__glow hero__glow--one" aria-hidden="true" />
      <div class="hero__glow hero__glow--two" aria-hidden="true" />

      <header class="hero__brand">
        <div class="hero__logo">
          <svg viewBox="0 0 32 32" fill="none" aria-hidden="true">
            <path
              d="M4.5 18.5h4.8l2.6-7.2 4.6 12.3 3.1-8.6 2 3.5h6.9"
              stroke="currentColor"
              stroke-width="2.1"
              stroke-linecap="round"
              stroke-linejoin="round"
            />
          </svg>
        </div>
        <div class="hero__brand-text">
          <b>糖航 <span>GlucoPilot</span></b>
          <small>AI 糖尿病全周期管理平台</small>
        </div>
      </header>

      <div class="hero__content">
        <div class="hero__badge">
          <span class="hero__badge-dot" />
          AI 驱动的糖尿病全周期管理
        </div>
        <h1 class="hero__title">
          让每一次<br />
          <em>血糖波动</em>都被看见
        </h1>
        <p class="hero__description">
          连接设备、解读数据、陪伴患者。GlucoPilot
          用 AI 把院外血糖管理变成一条清晰可循的航线。
        </p>

        <div class="hero__metrics">
          <div class="hero__metric">
            <b>68.4<small>%</small></b>
            <span>平均 TIR</span>
          </div>
          <div class="hero__metric">
            <b>112<small>台</small></b>
            <span>在线设备</span>
          </div>
          <div class="hero__metric">
            <b>2.8<small>s</small></b>
            <span>AI 平均响应</span>
          </div>
        </div>
      </div>

      <svg class="hero__curve" viewBox="0 0 760 250" preserveAspectRatio="none" aria-hidden="true">
        <defs>
          <linearGradient id="login-curve-stroke" x1="0" y1="0" x2="1" y2="0">
            <stop offset="0%" stop-color="#2DE1C2" stop-opacity="0" />
            <stop offset="28%" stop-color="#2DE1C2" stop-opacity="0.9" />
            <stop offset="100%" stop-color="#12B5A5" stop-opacity="0.25" />
          </linearGradient>
          <linearGradient id="login-curve-fill" x1="0" y1="0" x2="0" y2="1">
            <stop offset="0%" stop-color="#12B5A5" stop-opacity="0.28" />
            <stop offset="100%" stop-color="#12B5A5" stop-opacity="0" />
          </linearGradient>
        </defs>
        <path
          class="hero__curve-fill"
          d="M0 176 C 48 176 66 150 112 154 S 172 192 222 174 S 292 120 350 136 S 420 180 468 156 S 536 108 596 126 S 692 166 760 138 L 760 250 L 0 250 Z"
          fill="url(#login-curve-fill)"
        />
        <path
          class="hero__curve-line"
          d="M0 176 C 48 176 66 150 112 154 S 172 192 222 174 S 292 120 350 136 S 420 180 468 156 S 536 108 596 126 S 692 166 760 138"
          fill="none"
          stroke="url(#login-curve-stroke)"
          stroke-width="2.2"
          stroke-linecap="round"
        />
        <circle class="hero__curve-dot" cx="596" cy="126" r="4" fill="#2DE1C2" />
        <circle class="hero__curve-halo" cx="596" cy="126" r="10" fill="#2DE1C2" opacity="0.16" />
      </svg>

      <footer class="hero__footer">
        © 2025 GlucoPilot · 运营管理端 · 数据仅用于医疗辅助决策
      </footer>
    </section>

    <main class="panel">
      <div class="panel__inner">
        <div class="mobile-brand">
          <div class="mobile-brand__logo">
            <svg viewBox="0 0 32 32" fill="none" aria-hidden="true">
              <path
                d="M4.5 18.5h4.8l2.6-7.2 4.6 12.3 3.1-8.6 2 3.5h6.9"
                stroke="currentColor"
                stroke-width="2.1"
                stroke-linecap="round"
                stroke-linejoin="round"
              />
            </svg>
          </div>
          <div>
            <b>糖航 GlucoPilot</b>
            <small>AI 糖尿病全周期管理平台</small>
          </div>
        </div>

        <div class="login-card">
          <div class="login-card__badge">
            <el-icon :size="12"><Lock /></el-icon>
            管理员登录
          </div>
          <h2 class="login-card__title">欢迎回来</h2>
          <p class="login-card__subtitle">登录 GlucoPilot 运营管理后台</p>

          <el-form
            ref="formRef"
            :model="form"
            :rules="rules"
            label-position="top"
            class="login-form"
            @submit.prevent="handleSubmit"
          >
            <el-form-item label="管理员账号" prop="username">
              <el-input
                v-model="form.username"
                size="large"
                placeholder="请输入管理员账号"
                autocomplete="username"
                autofocus
              >
                <template #prefix>
                  <el-icon><User /></el-icon>
                </template>
              </el-input>
            </el-form-item>

            <el-form-item label="登录密码" prop="password">
              <el-input
                v-model="form.password"
                size="large"
                type="password"
                placeholder="请输入登录密码"
                autocomplete="current-password"
                show-password
                @keyup.enter="handleSubmit"
              >
                <template #prefix>
                  <el-icon><Lock /></el-icon>
                </template>
              </el-input>
            </el-form-item>

            <button class="login-submit" type="submit" :disabled="loading">
              <span v-if="loading" class="login-submit__spinner" />
              <el-icon v-if="!loading" class="login-submit__icon"><Right /></el-icon>
              <span>{{ loading ? '正在验证身份…' : '登录管理后台' }}</span>
            </button>
          </el-form>

          <div class="demo-tip">
            <div class="demo-tip__title">
              <el-icon :size="13"><InfoFilled /></el-icon>
              演示账号
            </div>
            <div class="demo-tip__body">
              <span class="demo-tip__account">admin / admin123</span>
              <button type="button" class="demo-tip__fill" @click="fillDemo">一键填入</button>
            </div>
          </div>

          <div class="login-card__footer">
            登录即表示你已获得访问运营数据的授权<br />
            请勿在公共设备上保存凭据
          </div>
        </div>

        <div class="panel__footer">GlucoPilot 运营端 · v1.0.0</div>
      </div>
    </main>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { InfoFilled, Lock, Right, User } from '@element-plus/icons-vue'
import { useAuthStore } from '@/stores/auth'
import type { AdminLoginPayload } from '@/types/auth'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const formRef = ref<FormInstance>()
const loading = ref(false)

const form = reactive<AdminLoginPayload>({
  username: 'admin',
  password: '',
})

const rules: FormRules = {
  username: [
    { required: true, message: '请输入管理员账号', trigger: 'blur' },
    { min: 3, max: 32, message: '账号长度应为 3 - 32 个字符', trigger: 'blur' },
  ],
  password: [
    { required: true, message: '请输入登录密码', trigger: 'blur' },
    { min: 6, message: '密码长度不能少于 6 位', trigger: 'blur' },
  ],
}

onMounted(() => {
  // 浏览器自动填充可能触发一次空值校验，进入页面后清理初始错误态
  window.setTimeout(() => formRef.value?.clearValidate(), 220)
})

function fillDemo(): void {
  form.username = 'admin'
  form.password = 'admin123'
  formRef.value?.clearValidate()
}

async function handleSubmit(): Promise<void> {
  if (loading.value) return
  const formEl = formRef.value
  if (!formEl) return

  try {
    await formEl.validate()
  } catch {
    return
  }

  loading.value = true
  try {
    await auth.login({
      username: form.username.trim(),
      password: form.password,
    })
    ElMessage.success('登录成功，欢迎回来')
    const redirect = route.query.redirect
    const target = typeof redirect === 'string' && redirect.startsWith('/') ? redirect : '/dashboard'
    await router.replace(target)
  } catch {
    // 错误提示由 axios 拦截器统一处理
  } finally {
    loading.value = false
  }
}
</script>

<style scoped lang="scss">
.login-page {
  display: grid;
  grid-template-columns: minmax(0, 1.08fr) minmax(480px, 0.92fr);
  min-height: 100vh;
  background: #f5f7fa;
}

.hero {
  position: relative;
  display: flex;
  flex-direction: column;
  min-height: 100vh;
  padding: 34px 48px 26px;
  overflow: hidden;
  color: #fff;
  background:
    radial-gradient(900px 600px at 18% 18%, rgba(18, 181, 165, 0.22) 0%, transparent 62%),
    linear-gradient(152deg, #082229 0%, #0c3338 48%, #0b3f3d 100%);

  &__grid {
    position: absolute;
    inset: 0;
    pointer-events: none;
    background-image:
      linear-gradient(rgba(255, 255, 255, 0.045) 1px, transparent 1px),
      linear-gradient(90deg, rgba(255, 255, 255, 0.035) 1px, transparent 1px);
    background-size: 52px 52px;
    mask-image: radial-gradient(circle at 32% 30%, rgba(0, 0, 0, 0.9), transparent 72%);
  }

  &__glow {
    position: absolute;
    border-radius: 50%;
    pointer-events: none;
    filter: blur(2px);

    &--one {
      top: -180px;
      right: -120px;
      width: 520px;
      height: 520px;
      background: radial-gradient(circle, rgba(45, 225, 194, 0.16) 0%, transparent 68%);
    }

    &--two {
      bottom: -240px;
      left: -140px;
      width: 560px;
      height: 560px;
      background: radial-gradient(circle, rgba(18, 181, 165, 0.14) 0%, transparent 66%);
    }
  }

  &__brand {
    position: relative;
    z-index: 2;
    display: flex;
    align-items: center;
    gap: 12px;
  }

  &__logo {
    display: grid;
    width: 40px;
    height: 40px;
    color: #08272b;
    background: linear-gradient(145deg, #5ff0d8 0%, #2de1c2 45%, #12b5a5 100%);
    border-radius: 12px;
    box-shadow:
      0 10px 28px rgba(18, 181, 165, 0.32),
      inset 0 1px 0 rgba(255, 255, 255, 0.45);
    place-items: center;

    svg {
      width: 27px;
      height: 27px;
    }
  }

  &__brand-text {
    display: flex;
    flex-direction: column;
    line-height: 1.3;

    b {
      color: #fff;
      font-size: 16px;
      font-weight: 650;
      letter-spacing: 0.02em;

      span {
        color: rgba(255, 255, 255, 0.55);
        font-size: 12px;
        font-weight: 500;
        letter-spacing: 0.04em;
      }
    }

    small {
      color: rgba(255, 255, 255, 0.35);
      font-size: 9.5px;
      letter-spacing: 0.1em;
    }
  }

  &__content {
    position: relative;
    z-index: 2;
    max-width: 620px;
    margin-top: clamp(56px, 12vh, 120px);
    animation: gp-fade-up 0.7s var(--gp-ease) both;
  }

  &__badge {
    display: inline-flex;
    align-items: center;
    gap: 8px;
    padding: 6px 12px;
    color: rgba(255, 255, 255, 0.7);
    font-size: 11px;
    letter-spacing: 0.04em;
    background: rgba(255, 255, 255, 0.055);
    border: 1px solid rgba(255, 255, 255, 0.09);
    border-radius: 999px;
    backdrop-filter: blur(6px);
  }

  &__badge-dot {
    width: 6px;
    height: 6px;
    background: #2de1c2;
    border-radius: 50%;
    box-shadow: 0 0 0 3px rgba(45, 225, 194, 0.15);
  }

  &__title {
    margin-top: 22px;
    color: #fff;
    font-size: clamp(38px, 4.2vw, 56px);
    font-weight: 700;
    line-height: 1.22;
    letter-spacing: -0.035em;

    em {
      color: transparent;
      font-style: normal;
      background: linear-gradient(96deg, #8bffe9 0%, #2de1c2 56%, #12b5a5 100%);
      -webkit-background-clip: text;
      background-clip: text;
      text-shadow: 0 0 46px rgba(45, 225, 194, 0.24);
    }
  }

  &__description {
    max-width: 460px;
    margin-top: 20px;
    color: rgba(255, 255, 255, 0.46);
    font-size: 13.5px;
    line-height: 1.9;
  }

  &__metrics {
    display: flex;
    align-items: center;
    gap: 0;
    margin-top: 34px;
  }

  &__metric {
    display: flex;
    flex-direction: column;
    gap: 2px;
    min-width: 104px;
    padding: 0 26px;

    &:first-child {
      padding-left: 0;
    }

    & + & {
      border-left: 1px solid rgba(255, 255, 255, 0.1);
    }

    b {
      color: #fff;
      font-size: 25px;
      font-weight: 600;
      line-height: 1.2;
      letter-spacing: -0.02em;
      font-variant-numeric: tabular-nums;

      small {
        margin-left: 2px;
        color: rgba(255, 255, 255, 0.38);
        font-size: 10.5px;
        font-weight: 500;
      }
    }

    span {
      color: rgba(255, 255, 255, 0.35);
      font-size: 10.5px;
      letter-spacing: 0.05em;
    }
  }

  &__curve {
    position: absolute;
    right: 0;
    bottom: 52px;
    left: 0;
    width: 100%;
    height: 250px;
    opacity: 0.92;
  }

  &__curve-line {
    stroke-dasharray: 1500;
    stroke-dashoffset: 1500;
    animation: draw-curve 2.6s var(--gp-ease) 0.25s forwards;
    filter: drop-shadow(0 0 8px rgba(45, 225, 194, 0.55));
  }

  &__curve-fill {
    opacity: 0;
    animation: fade-in 1.6s ease 0.8s forwards;
  }

  &__curve-dot {
    filter: drop-shadow(0 0 8px rgba(45, 225, 194, 0.9));
    animation: dot-pulse 2.4s ease-in-out infinite;
  }

  &__curve-halo {
    transform-origin: 596px 126px;
    animation: halo-pulse 2.4s ease-in-out infinite;
  }

  &__footer {
    position: relative;
    z-index: 2;
    margin-top: auto;
    padding-top: 30px;
    color: rgba(255, 255, 255, 0.22);
    font-size: 10px;
    letter-spacing: 0.04em;
  }
}

.panel {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 100vh;
  padding: 40px;
  overflow: hidden;
  background:
    radial-gradient(620px 520px at 78% 12%, rgba(18, 181, 165, 0.08) 0%, transparent 66%),
    radial-gradient(480px 420px at 18% 86%, rgba(59, 130, 246, 0.05) 0%, transparent 64%),
    #f6f9fa;

  &::before {
    position: absolute;
    inset: 0;
    pointer-events: none;
    content: '';
    background-image: radial-gradient(rgba(18, 181, 165, 0.13) 1px, transparent 1px);
    background-size: 22px 22px;
    mask-image: radial-gradient(circle at 80% 20%, rgba(0, 0, 0, 0.5), transparent 60%);
    opacity: 0.5;
  }

  &__inner {
    position: relative;
    z-index: 2;
    display: flex;
    flex-direction: column;
    align-items: center;
    width: 100%;
    max-width: 430px;
  }

  &__footer {
    margin-top: 22px;
    color: #b2bfcd;
    font-size: 10px;
    letter-spacing: 0.08em;
  }
}

.mobile-brand {
  display: none;
  align-items: center;
  gap: 10px;
  align-self: flex-start;
  margin-bottom: 22px;

  &__logo {
    display: grid;
    width: 36px;
    height: 36px;
    color: #fff;
    background: linear-gradient(145deg, #1ed3bf, #0e9487);
    border-radius: 10px;
    place-items: center;

    svg {
      width: 24px;
      height: 24px;
    }
  }

  b {
    display: block;
    color: var(--gp-text);
    font-size: 14px;
    font-weight: 650;
  }

  small {
    display: block;
    color: var(--gp-text-muted);
    font-size: 9.5px;
    letter-spacing: 0.06em;
  }
}

.login-card {
  width: 100%;
  padding: 38px 38px 30px;
  background: rgba(255, 255, 255, 0.94);
  border: 1px solid rgba(232, 237, 242, 0.9);
  border-radius: 20px;
  box-shadow:
    0 28px 70px rgba(16, 40, 60, 0.11),
    0 2px 6px rgba(16, 40, 60, 0.03),
    inset 0 1px 0 rgba(255, 255, 255, 0.9);
  backdrop-filter: blur(16px);
  animation: gp-fade-up 0.55s var(--gp-ease) both;

  &__badge {
    display: inline-flex;
    align-items: center;
    gap: 5px;
    padding: 4px 9px;
    color: var(--gp-primary-dark);
    font-size: 10.5px;
    font-weight: 500;
    letter-spacing: 0.04em;
    background: var(--gp-primary-light);
    border-radius: 6px;
  }

  &__title {
    margin-top: 16px;
    color: var(--gp-text);
    font-size: 26px;
    font-weight: 700;
    line-height: 1.3;
    letter-spacing: -0.03em;
  }

  &__subtitle {
    margin-top: 4px;
    color: var(--gp-text-muted);
    font-size: 12.5px;
  }

  &__footer {
    margin-top: 22px;
    padding-top: 16px;
    color: #aebbc9;
    font-size: 10px;
    line-height: 1.8;
    text-align: center;
    border-top: 1px dashed var(--gp-border);
  }
}

.login-form {
  margin-top: 24px;

  :deep(.el-form-item) {
    margin-bottom: 18px;
  }

  :deep(.el-form-item__label) {
    padding-bottom: 6px;
    color: var(--gp-text-secondary);
    font-size: 12px;
    font-weight: 500;
    line-height: 1.4;
  }

  :deep(.el-input__wrapper) {
    padding: 1px 13px;
    background: #f8fafb;
    border-radius: 10px;
    box-shadow: 0 0 0 1px #e9eef3 inset;
  }

  :deep(.el-input__wrapper.is-focus) {
    background: #fff;
  }

  :deep(.el-input__inner) {
    height: 42px;
    font-size: 13px;
  }

  :deep(.el-input__prefix) {
    color: #a9b6c5;
  }
}

.login-submit {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 7px;
  width: 100%;
  height: 44px;
  margin-top: 6px;
  color: #fff;
  font-size: 13.5px;
  font-weight: 600;
  letter-spacing: 0.02em;
  background: linear-gradient(96deg, #14c5b3 0%, #0e9487 100%);
  border: none;
  border-radius: 10px;
  box-shadow:
    0 10px 24px rgba(18, 181, 165, 0.24),
    inset 0 1px 0 rgba(255, 255, 255, 0.22);
  transition:
    transform 0.2s var(--gp-ease),
    box-shadow 0.2s var(--gp-ease),
    filter 0.2s var(--gp-ease);

  &:hover:not(:disabled) {
    filter: brightness(1.03);
    box-shadow: 0 14px 30px rgba(18, 181, 165, 0.3);
    transform: translateY(-1px);
  }

  &:active:not(:disabled) {
    transform: translateY(0);
  }

  &:disabled {
    cursor: not-allowed;
    opacity: 0.82;
  }

  &__icon {
    font-size: 13px;
    opacity: 0.85;
  }

  &__spinner {
    width: 14px;
    height: 14px;
    border: 2px solid rgba(255, 255, 255, 0.32);
    border-top-color: #fff;
    border-radius: 50%;
    animation: gp-spin 0.7s linear infinite;
  }
}

.demo-tip {
  margin-top: 18px;
  padding: 10px 12px;
  background: #f8fbfa;
  border: 1px dashed #d7ebe7;
  border-radius: 9px;

  &__title {
    display: flex;
    align-items: center;
    gap: 4px;
    color: var(--gp-primary-dark);
    font-size: 10.5px;
    font-weight: 500;
  }

  &__body {
    display: flex;
    align-items: center;
    justify-content: space-between;
    margin-top: 3px;
  }

  &__account {
    color: var(--gp-text-secondary);
    font-family: var(--gp-font-mono);
    font-size: 11.5px;
    letter-spacing: 0.02em;
  }

  &__fill {
    padding: 0;
    color: var(--gp-primary-dark);
    font-size: 11px;
    font-weight: 500;
    background: none;
    border: none;

    &:hover {
      text-decoration: underline;
    }
  }
}

@keyframes draw-curve {
  to {
    stroke-dashoffset: 0;
  }
}

@keyframes fade-in {
  to {
    opacity: 1;
  }
}

@keyframes dot-pulse {
  0%,
  100% {
    opacity: 0.6;
    transform: scale(0.9);
    transform-origin: 596px 126px;
  }
  50% {
    opacity: 1;
    transform: scale(1.15);
    transform-origin: 596px 126px;
  }
}

@keyframes halo-pulse {
  0%,
  100% {
    opacity: 0.1;
    transform: scale(0.8);
  }
  50% {
    opacity: 0.28;
    transform: scale(1.3);
  }
}

@media (max-width: 1120px) {
  .login-page {
    grid-template-columns: minmax(0, 1fr) minmax(440px, 0.9fr);
  }

  .hero {
    padding: 30px 34px 24px;

    &__metrics {
      gap: 0;
    }

    &__metric {
      min-width: 88px;
      padding: 0 18px;
    }
  }
}

@media (max-width: 960px) {
  .login-page {
    display: block;
  }

  .hero {
    display: none;
  }

  .panel {
    min-height: 100vh;
    padding: 28px 20px;
  }

  .mobile-brand {
    display: flex;
  }
}

@media (max-width: 480px) {
  .panel {
    padding: 18px 14px;
    align-items: flex-start;
    padding-top: 44px;
  }

  .login-card {
    padding: 28px 22px 24px;
    border-radius: 16px;

    &__title {
      font-size: 23px;
    }
  }

  .mobile-brand {
    margin-bottom: 18px;
  }
}
</style>

<template>
  <div class="admin-shell" :class="{ 'is-collapsed': isCollapsed }">
    <aside class="sidebar">
      <div class="sidebar__glow" aria-hidden="true" />

      <div class="brand">
        <div class="brand__mark">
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
        <div v-show="!isCollapsed" class="brand__text">
          <div class="brand__name">糖航 <span>GlucoPilot</span></div>
          <div class="brand__slogan">AI 糖尿病管理平台</div>
        </div>
      </div>

      <nav class="nav">
        <div v-for="group in adminMenu" :key="group.title" class="nav__group">
          <div v-if="!isCollapsed" class="nav__group-title">{{ group.title }}</div>
          <div v-else class="nav__group-line" />
          <el-tooltip
            v-for="item in group.items"
            :key="item.path"
            :content="item.title"
            placement="right"
            :disabled="!isCollapsed"
            :show-after="120"
          >
            <router-link
              :to="item.path"
              class="nav__item"
              :class="{ 'is-active': isActive(item.path) }"
            >
              <span class="nav__icon">
                <el-icon :size="17">
                  <component :is="iconMap[item.icon] ?? Odometer" />
                </el-icon>
              </span>
              <span v-show="!isCollapsed" class="nav__label">{{ item.title }}</span>
              <span
                v-if="item.badge === 'pendingPosts' && appStore.pendingPosts > 0"
                class="nav__badge"
                :class="{ 'nav__badge--dot': isCollapsed }"
              >
                {{ isCollapsed ? '' : appStore.pendingPosts > 99 ? '99+' : appStore.pendingPosts }}
              </span>
            </router-link>
          </el-tooltip>
        </div>
      </nav>

      <div class="sidebar__footer">
        <div v-if="!isCollapsed" class="sidebar__status">
          <span class="status-dot" :class="`status-dot--${appStore.aiStatus}`" />
          <div class="sidebar__status-text">
            <b>AI 引擎</b>
            <small>{{ aiStatusText }}</small>
          </div>
        </div>
        <button class="collapse-btn" type="button" :title="isCollapsed ? '展开侧边栏' : '收起侧边栏'" @click="appStore.toggleSidebar()">
          <el-icon :size="16">
            <component :is="isCollapsed ? Expand : Fold" />
          </el-icon>
        </button>
      </div>
    </aside>

    <div class="main">
      <div class="route-progress" :class="{ 'is-active': pendingRequestCount > 0 }">
        <span />
      </div>

      <header class="topbar">
        <div class="topbar__left">
          <button class="icon-btn" type="button" :title="isCollapsed ? '展开侧边栏' : '收起侧边栏'" @click="appStore.toggleSidebar()">
            <el-icon :size="18">
              <component :is="isCollapsed ? Expand : Fold" />
            </el-icon>
          </button>

          <nav class="breadcrumbs" aria-label="面包屑">
            <router-link class="breadcrumbs__home" to="/dashboard">首页</router-link>
            <template v-for="(crumb, index) in breadcrumbs" :key="crumb.path">
              <span class="breadcrumbs__sep">/</span>
              <span v-if="index === breadcrumbs.length - 1" class="breadcrumbs__current">
                {{ crumb.title }}
              </span>
              <router-link v-else class="breadcrumbs__link" :to="crumb.path">
                {{ crumb.title }}
              </router-link>
            </template>
          </nav>
        </div>

        <div class="topbar__right">
          <div class="global-search">
            <el-icon class="global-search__icon" :size="15"><Search /></el-icon>
            <input
              ref="searchInput"
              v-model="searchKeyword"
              class="global-search__input"
              type="text"
              placeholder="搜索页面 / 功能"
              @focus="searchOpen = true"
              @blur="handleSearchBlur"
              @keydown="handleSearchKeydown"
            />
            <span v-if="!searchKeyword" class="global-search__kbd">Ctrl K</span>
            <button v-else class="global-search__clear" type="button" @mousedown.prevent="searchKeyword = ''">×</button>

            <transition name="search-fade">
              <div v-if="searchOpen" class="search-panel">
                <div class="search-panel__title">{{ searchKeyword ? '搜索结果' : '快捷导航' }}</div>
                <button
                  v-for="(item, index) in filteredSearch"
                  :key="item.path"
                  type="button"
                  class="search-result"
                  :class="{ 'is-active': index === activeSearchIndex }"
                  @mousedown.prevent="goTo(item.path)"
                  @mouseenter="activeSearchIndex = index"
                >
                  <span class="search-result__icon">
                    <el-icon :size="15">
                      <component :is="iconMap[item.icon] ?? Odometer" />
                    </el-icon>
                  </span>
                  <span class="search-result__text">
                    <b>{{ item.title }}</b>
                    <small>{{ item.group }}</small>
                  </span>
                  <span class="search-result__enter">↵</span>
                </button>
                <div v-if="filteredSearch.length === 0" class="search-panel__empty">
                  未找到匹配的页面
                </div>
                <div class="search-panel__footer">
                  <span>↑↓ 选择</span>
                  <span>Enter 打开</span>
                  <span>Esc 关闭</span>
                </div>
              </div>
            </transition>
          </div>

          <el-tooltip content="点击重新检测 AI 服务状态" placement="bottom" :show-after="200">
            <button
              type="button"
              class="ai-pill"
              :class="`ai-pill--${appStore.aiStatus}`"
              @click="refreshIndicators(true)"
            >
              <span class="ai-pill__dot" />
              <span class="ai-pill__text">{{ aiStatusText }}</span>
            </button>
          </el-tooltip>

          <span class="topbar__divider" />

          <el-dropdown trigger="click" placement="bottom-end" @command="handleCommand">
            <button class="account" type="button">
              <span class="account__avatar">{{ initialOf(auth.displayName) }}</span>
              <span class="account__meta">
                <b>{{ auth.displayName }}</b>
                <small>{{ auth.roleLabel }}</small>
              </span>
              <el-icon class="account__arrow" :size="12"><ArrowDown /></el-icon>
            </button>
            <template #dropdown>
              <el-dropdown-menu class="account-menu">
                <div class="account-menu__head">
                  <span class="account-menu__avatar">{{ initialOf(auth.displayName) }}</span>
                  <div>
                    <b>{{ auth.displayName }}</b>
                    <small>{{ auth.admin?.username || 'admin' }} · {{ auth.roleLabel }}</small>
                  </div>
                </div>
                <el-dropdown-item command="logout" divided :icon="SwitchButton">
                  退出登录
                </el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </header>

      <main class="content">
        <div class="content__inner">
          <router-view v-slot="{ Component }">
            <transition name="page-fade" mode="out-in">
              <component :is="Component" :key="route.path" />
            </transition>
          </router-view>
          <footer class="content__footer">
            GlucoPilot · 数据仅用于医疗辅助决策，不作为诊疗依据
          </footer>
        </div>
      </main>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch, type Component } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  ArrowDown,
  ChatDotRound,
  ChatDotSquare,
  DataAnalysis,
  Document,
  Expand,
  Fold,
  Goods,
  Monitor,
  Odometer,
  Search,
  Setting,
  SwitchButton,
  Tickets,
  TrendCharts,
  User,
} from '@element-plus/icons-vue'
import { adminMenu } from '@/router'
import { useAppStore } from '@/stores/app'
import { useAuthStore } from '@/stores/auth'
import { fetchAiStats } from '@/api/ai'
import { fetchPendingPostCount } from '@/api/content'
import { pendingRequestCount } from '@/api/http'
import { initialOf } from '@/utils/format'

const route = useRoute()
const router = useRouter()
const appStore = useAppStore()
const auth = useAuthStore()

const iconMap: Record<string, Component> = {
  Odometer,
  User,
  Monitor,
  TrendCharts,
  ChatDotSquare,
  ChatDotRound,
  DataAnalysis,
  Goods,
  Tickets,
  Document,
  Setting,
}

const isCollapsed = computed(() => appStore.sidebarCollapsed)

const aiStatusText = computed(() => {
  if (appStore.aiStatus === 'online') return 'AI 在线'
  if (appStore.aiStatus === 'offline') return 'AI 异常'
  return 'AI 检测中'
})

const breadcrumbs = computed(() =>
  route.matched
    .filter((record) => Boolean(record.meta.title))
    .map((record) => ({
      title: record.meta.title ?? '',
      path: record.path,
    })),
)

function isActive(path: string): boolean {
  return route.path === path
}

const searchInput = ref<HTMLInputElement | null>(null)
const searchKeyword = ref('')
const searchOpen = ref(false)
const activeSearchIndex = ref(0)

const searchItems = adminMenu.flatMap((group) =>
  group.items.map((item) => ({ ...item, group: group.title })),
)

const filteredSearch = computed(() => {
  const keyword = searchKeyword.value.trim().toLowerCase()
  if (!keyword) return searchItems.slice(0, 6)
  return searchItems
    .filter((item) => `${item.title} ${item.group}`.toLowerCase().includes(keyword))
    .slice(0, 6)
})

watch(filteredSearch, () => {
  activeSearchIndex.value = 0
})

watch(
  () => route.path,
  () => {
    searchOpen.value = false
    searchKeyword.value = ''
  },
)

function goTo(path: string): void {
  searchOpen.value = false
  searchKeyword.value = ''
  if (route.path !== path) {
    void router.push(path)
  }
}

function handleSearchBlur(): void {
  window.setTimeout(() => {
    searchOpen.value = false
  }, 120)
}

function handleSearchKeydown(event: KeyboardEvent): void {
  if (event.key === 'ArrowDown') {
    event.preventDefault()
    activeSearchIndex.value = Math.min(
      filteredSearch.value.length - 1,
      activeSearchIndex.value + 1,
    )
  } else if (event.key === 'ArrowUp') {
    event.preventDefault()
    activeSearchIndex.value = Math.max(0, activeSearchIndex.value - 1)
  } else if (event.key === 'Enter') {
    const target = filteredSearch.value[activeSearchIndex.value]
    if (target) goTo(target.path)
  } else if (event.key === 'Escape') {
    searchOpen.value = false
    searchInput.value?.blur()
  }
}

function handleGlobalKeydown(event: KeyboardEvent): void {
  if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 'k') {
    event.preventDefault()
    searchInput.value?.focus()
    searchOpen.value = true
  }
}

async function refreshIndicators(showChecking = false): Promise<void> {
  if (showChecking) appStore.setAiStatus('checking')
  const [aiResult, postResult] = await Promise.allSettled([
    fetchAiStats(7, { silent: true }),
    fetchPendingPostCount(),
  ])
  appStore.setAiStatus(aiResult.status === 'fulfilled' ? 'online' : 'offline')
  if (postResult.status === 'fulfilled') {
    appStore.setPendingPosts(postResult.value)
  }
}

let pollTimer: number | undefined

onMounted(() => {
  window.addEventListener('keydown', handleGlobalKeydown)
  void refreshIndicators()
  pollTimer = window.setInterval(() => {
    void refreshIndicators()
  }, 120000)
})

onBeforeUnmount(() => {
  window.removeEventListener('keydown', handleGlobalKeydown)
  if (pollTimer) window.clearInterval(pollTimer)
})

async function handleCommand(command: string | number | object): Promise<void> {
  if (command !== 'logout') return
  try {
    await ElMessageBox.confirm(
      '退出后需要重新登录才能继续访问运营后台，确认退出吗？',
      '退出登录',
      {
        confirmButtonText: '退出登录',
        cancelButtonText: '取消',
        type: 'warning',
      },
    )
  } catch {
    return
  }
  auth.logout()
  ElMessage.success('已安全退出登录')
  await router.replace({ name: 'login' })
}
</script>

<style scoped lang="scss">
.admin-shell {
  --sidebar-current: var(--gp-sidebar-width);

  min-height: 100vh;

  &.is-collapsed {
    --sidebar-current: var(--gp-sidebar-collapsed);
  }
}

.sidebar {
  position: fixed;
  top: 0;
  bottom: 0;
  left: 0;
  z-index: 40;
  display: flex;
  flex-direction: column;
  width: var(--sidebar-current);
  overflow: hidden;
  color: rgba(255, 255, 255, 0.72);
  background: var(--gp-sidebar-bg);
  transition: width 0.26s var(--gp-ease);
  box-shadow: 8px 0 24px rgba(8, 27, 32, 0.08);

  &::before {
    position: absolute;
    inset: 0;
    pointer-events: none;
    content: '';
    background-image:
      linear-gradient(rgba(255, 255, 255, 0.022) 1px, transparent 1px),
      linear-gradient(90deg, rgba(255, 255, 255, 0.018) 1px, transparent 1px);
    background-size: 26px 26px;
    mask-image: linear-gradient(180deg, rgba(0, 0, 0, 0.9), transparent 78%);
  }

  &__glow {
    position: absolute;
    top: -120px;
    left: -60px;
    width: 280px;
    height: 280px;
    pointer-events: none;
    background: radial-gradient(circle, rgba(18, 181, 165, 0.34) 0%, transparent 68%);
    filter: blur(6px);
  }

  &__footer {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 8px;
    flex-shrink: 0;
    min-height: 58px;
    padding: 10px 14px;
    border-top: 1px solid rgba(255, 255, 255, 0.07);
  }

  &__status {
    display: flex;
    align-items: center;
    gap: 8px;
    min-width: 0;
  }

  &__status-text {
    display: flex;
    flex-direction: column;
    line-height: 1.25;

    b {
      color: rgba(255, 255, 255, 0.82);
      font-size: 11.5px;
      font-weight: 600;
    }

    small {
      color: rgba(255, 255, 255, 0.4);
      font-size: 10px;
    }
  }
}

.status-dot {
  width: 7px;
  height: 7px;
  flex-shrink: 0;
  border-radius: 50%;
  background: #94a3b8;

  &--online {
    background: #34d399;
    box-shadow: 0 0 0 3px rgba(52, 211, 153, 0.16);
    animation: gp-pulse 2.2s ease-out infinite;
  }

  &--offline {
    background: #f87171;
    box-shadow: 0 0 0 3px rgba(248, 113, 113, 0.16);
  }

  &--checking {
    background: #fbbf24;
  }
}

.collapse-btn {
  display: grid;
  flex-shrink: 0;
  width: 30px;
  height: 30px;
  color: rgba(255, 255, 255, 0.5);
  background: rgba(255, 255, 255, 0.05);
  border: 1px solid rgba(255, 255, 255, 0.08);
  border-radius: 8px;
  transition: all 0.2s var(--gp-ease);
  place-items: center;

  &:hover {
    color: #fff;
    background: rgba(255, 255, 255, 0.1);
  }
}

.brand {
  position: relative;
  display: flex;
  align-items: center;
  gap: 11px;
  flex-shrink: 0;
  height: var(--gp-header-height);
  padding: 0 16px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.07);

  &__mark {
    display: grid;
    flex-shrink: 0;
    width: 34px;
    height: 34px;
    color: #fff;
    background: linear-gradient(145deg, #1ed3bf 0%, #0e9487 100%);
    border-radius: 10px;
    box-shadow:
      0 6px 16px rgba(18, 181, 165, 0.32),
      inset 0 1px 0 rgba(255, 255, 255, 0.25);
    place-items: center;

    svg {
      width: 25px;
      height: 25px;
    }
  }

  &__text {
    min-width: 0;
    overflow: hidden;
    white-space: nowrap;
  }

  &__name {
    color: #fff;
    font-size: 14.5px;
    font-weight: 700;
    line-height: 1.25;
    letter-spacing: 0.01em;

    span {
      color: rgba(255, 255, 255, 0.62);
      font-size: 11.5px;
      font-weight: 500;
      letter-spacing: 0.03em;
    }
  }

  &__slogan {
    margin-top: 1px;
    color: rgba(255, 255, 255, 0.38);
    font-size: 9.5px;
    letter-spacing: 0.04em;
  }
}

.nav {
  position: relative;
  flex: 1;
  padding: 6px 10px 14px;
  overflow-x: hidden;
  overflow-y: auto;

  &::-webkit-scrollbar {
    width: 4px;
  }

  &::-webkit-scrollbar-thumb {
    background: rgba(255, 255, 255, 0.12);
  }

  &__group {
    margin-bottom: 4px;
  }

  &__group-title {
    padding: 16px 12px 6px;
    color: rgba(255, 255, 255, 0.3);
    font-size: 10px;
    font-weight: 600;
    letter-spacing: 0.12em;
  }

  &__group-line {
    height: 1px;
    margin: 10px 10px 8px;
    background: rgba(255, 255, 255, 0.07);
  }

  &__item {
    position: relative;
    display: flex;
    align-items: center;
    gap: 10px;
    height: 42px;
    margin: 2px 0;
    padding: 0 12px;
    color: rgba(255, 255, 255, 0.58);
    font-size: 13px;
    border-radius: 9px;
    transition:
      color 0.2s var(--gp-ease),
      background-color 0.2s var(--gp-ease);

    &:hover {
      color: rgba(255, 255, 255, 0.9);
      background: rgba(255, 255, 255, 0.055);
    }

    &.is-active {
      color: #fff;
      background: linear-gradient(90deg, rgba(18, 181, 165, 0.24) 0%, rgba(18, 181, 165, 0.06) 100%);
      box-shadow: inset 0 0 0 1px rgba(45, 225, 194, 0.08);

      &::before {
        position: absolute;
        top: 50%;
        left: 0;
        width: 3px;
        height: 18px;
        content: '';
        background: #2de1c2;
        border-radius: 0 3px 3px 0;
        box-shadow: 0 0 10px rgba(45, 225, 194, 0.7);
        transform: translateY(-50%);
      }

      .nav__icon {
        color: #2de1c2;
      }
    }
  }

  &__icon {
    display: grid;
    flex-shrink: 0;
    width: 20px;
    color: rgba(255, 255, 255, 0.45);
    transition: color 0.2s var(--gp-ease);
    place-items: center;
  }

  &__label {
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  &__badge {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    min-width: 18px;
    height: 18px;
    margin-left: auto;
    padding: 0 5px;
    color: #082d2b;
    font-size: 10px;
    font-weight: 700;
    line-height: 1;
    background: #2de1c2;
    border-radius: 999px;

    &--dot {
      position: absolute;
      top: 9px;
      right: 9px;
      width: 6px;
      min-width: 6px;
      height: 6px;
      padding: 0;
      background: #2de1c2;
      box-shadow: 0 0 0 3px rgba(45, 225, 194, 0.16);
    }
  }
}

.is-collapsed {
  .brand {
    justify-content: center;
    padding: 0;
  }

  .nav {
    padding: 8px 9px 14px;

    &__item {
      justify-content: center;
      padding: 0;
    }
  }

  .sidebar__footer {
    justify-content: center;
  }
}

.main {
  min-height: 100vh;
  margin-left: var(--sidebar-current);
  transition: margin-left 0.26s var(--gp-ease);
}

.route-progress {
  position: fixed;
  top: 0;
  right: 0;
  left: var(--sidebar-current);
  z-index: 80;
  height: 2px;
  overflow: hidden;
  pointer-events: none;
  opacity: 0;
  transition:
    left 0.26s var(--gp-ease),
    opacity 0.2s var(--gp-ease);

  span {
    display: block;
    width: 40%;
    height: 100%;
    background: linear-gradient(90deg, transparent, #2de1c2, #12b5a5);
    border-radius: 0 2px 2px 0;
    transform: translateX(-100%);
  }

  &.is-active {
    opacity: 1;

    span {
      animation: progress-slide 1.1s var(--gp-ease) infinite;
    }
  }
}

@keyframes progress-slide {
  0% {
    transform: translateX(-100%);
  }
  100% {
    transform: translateX(350%);
  }
}

.topbar {
  position: sticky;
  top: 0;
  z-index: 30;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  height: var(--gp-header-height);
  padding: 0 20px;
  background: rgba(255, 255, 255, 0.92);
  border-bottom: 1px solid var(--gp-border);
  backdrop-filter: blur(12px);

  &__left,
  &__right {
    display: flex;
    align-items: center;
    min-width: 0;
  }

  &__left {
    gap: 12px;
  }

  &__right {
    gap: 12px;
  }

  &__divider {
    width: 1px;
    height: 20px;
    background: var(--gp-border);
  }
}

.icon-btn {
  display: grid;
  width: 32px;
  height: 32px;
  color: var(--gp-text-secondary);
  background: transparent;
  border: none;
  border-radius: 8px;
  transition: all 0.2s var(--gp-ease);
  place-items: center;

  &:hover {
    color: var(--gp-primary-dark);
    background: var(--gp-primary-light);
  }
}

.breadcrumbs {
  display: flex;
  align-items: center;
  gap: 7px;
  min-width: 0;
  font-size: 12.5px;
  white-space: nowrap;

  &__home,
  &__link {
    color: var(--gp-text-muted);
    transition: color 0.18s var(--gp-ease);

    &:hover {
      color: var(--gp-primary-dark);
    }
  }

  &__sep {
    color: #cbd5e1;
    font-size: 11px;
  }

  &__current {
    overflow: hidden;
    color: var(--gp-text);
    font-weight: 600;
    text-overflow: ellipsis;
  }
}

.global-search {
  position: relative;
  display: flex;
  align-items: center;
  width: 240px;
  height: 34px;
  padding: 0 9px 0 10px;
  background: #f5f7fa;
  border: 1px solid transparent;
  border-radius: 9px;
  transition:
    background-color 0.2s var(--gp-ease),
    border-color 0.2s var(--gp-ease),
    box-shadow 0.2s var(--gp-ease);

  &:focus-within {
    background: #fff;
    border-color: var(--gp-primary);
    box-shadow: 0 0 0 3px rgba(18, 181, 165, 0.12);
  }

  &__icon {
    flex-shrink: 0;
    color: var(--gp-text-muted);
  }

  &__input {
    width: 100%;
    height: 100%;
    padding: 0 8px;
    color: var(--gp-text);
    font-size: 12.5px;
    background: transparent;
    border: none;
    outline: none;

    &::placeholder {
      color: #a9b6c5;
    }
  }

  &__kbd {
    flex-shrink: 0;
    padding: 2px 5px;
    color: var(--gp-text-muted);
    font-family: var(--gp-font-mono);
    font-size: 9.5px;
    line-height: 1.3;
    background: #fff;
    border: 1px solid var(--gp-border);
    border-radius: 4px;
  }

  &__clear {
    display: grid;
    width: 16px;
    height: 16px;
    padding: 0;
    color: var(--gp-text-muted);
    font-size: 13px;
    line-height: 1;
    background: #e9eef3;
    border: none;
    border-radius: 50%;
    place-items: center;
  }
}

.search-panel {
  position: absolute;
  top: calc(100% + 8px);
  right: 0;
  width: 320px;
  padding: 8px;
  background: #fff;
  border: 1px solid var(--gp-border);
  border-radius: 12px;
  box-shadow: 0 18px 48px rgba(16, 40, 60, 0.16);

  &__title {
    padding: 4px 8px 7px;
    color: var(--gp-text-muted);
    font-size: 10px;
    font-weight: 600;
    letter-spacing: 0.08em;
  }

  &__empty {
    padding: 22px 8px;
    color: var(--gp-text-muted);
    font-size: 12.5px;
    text-align: center;
  }

  &__footer {
    display: flex;
    gap: 12px;
    padding: 8px 8px 4px;
    margin-top: 4px;
    color: #a9b6c5;
    font-size: 10px;
    border-top: 1px solid #f1f5f8;
  }
}

.search-result {
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;
  padding: 8px;
  text-align: left;
  background: transparent;
  border: none;
  border-radius: 8px;
  transition: background-color 0.16s var(--gp-ease);

  &.is-active {
    background: var(--gp-primary-light);
  }

  &__icon {
    display: grid;
    flex-shrink: 0;
    width: 28px;
    height: 28px;
    color: var(--gp-primary-dark);
    background: #f0faf8;
    border-radius: 7px;
    place-items: center;
  }

  &__text {
    display: flex;
    flex-direction: column;
    min-width: 0;
    line-height: 1.3;

    b {
      overflow: hidden;
      color: var(--gp-text);
      font-size: 12.5px;
      font-weight: 500;
      text-overflow: ellipsis;
      white-space: nowrap;
    }

    small {
      color: var(--gp-text-muted);
      font-size: 10px;
    }
  }

  &__enter {
    margin-left: auto;
    color: #cbd5e1;
    font-size: 11px;
  }
}

.ai-pill {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 30px;
  padding: 0 10px;
  font-size: 11.5px;
  font-weight: 500;
  border: 1px solid transparent;
  border-radius: 999px;
  transition: all 0.2s var(--gp-ease);

  &__dot {
    width: 6px;
    height: 6px;
    border-radius: 50%;
  }

  &--online {
    color: #15803d;
    background: #f0fdf4;
    border-color: #dcfce7;

    .ai-pill__dot {
      background: #22c55e;
      animation: gp-pulse 2.2s ease-out infinite;
    }
  }

  &--offline {
    color: #b91c1c;
    background: #fef2f2;
    border-color: #fee2e2;

    .ai-pill__dot {
      background: #ef4444;
    }
  }

  &--checking {
    color: #b45309;
    background: #fffbeb;
    border-color: #fef3c7;

    .ai-pill__dot {
      background: #f59e0b;
    }
  }

  &:hover {
    filter: brightness(0.98);
  }
}

.account {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 3px 5px 3px 3px;
  background: transparent;
  border: none;
  border-radius: 9px;
  transition: background-color 0.2s var(--gp-ease);

  &:hover {
    background: #f5f8fa;
  }

  &__avatar {
    display: grid;
    width: 30px;
    height: 30px;
    color: #fff;
    font-size: 12px;
    font-weight: 600;
    background: linear-gradient(135deg, #23c7b5, #0e9487);
    border-radius: 9px;
    box-shadow: 0 3px 9px rgba(18, 181, 165, 0.22);
    place-items: center;
  }

  &__meta {
    display: flex;
    flex-direction: column;
    align-items: flex-start;
    line-height: 1.25;

    b {
      color: var(--gp-text);
      font-size: 12px;
      font-weight: 600;
    }

    small {
      color: var(--gp-text-muted);
      font-size: 9.5px;
    }
  }

  &__arrow {
    margin-left: 2px;
    color: var(--gp-text-muted);
  }
}

.account-menu {
  min-width: 190px;

  &__head {
    display: flex;
    align-items: center;
    gap: 9px;
    padding: 8px 10px 10px;

    b {
      display: block;
      color: var(--gp-text);
      font-size: 12.5px;
      font-weight: 600;
    }

    small {
      display: block;
      margin-top: 1px;
      color: var(--gp-text-muted);
      font-size: 10px;
    }
  }

  &__avatar {
    display: grid;
    width: 30px;
    height: 30px;
    color: #fff;
    font-size: 12px;
    font-weight: 600;
    background: linear-gradient(135deg, #23c7b5, #0e9487);
    border-radius: 9px;
    place-items: center;
  }
}

.content {
  padding: var(--gp-content-pad);

  &__inner {
    display: flex;
    flex-direction: column;
    gap: 16px;
    width: 100%;
    max-width: 1680px;
    margin: 0 auto;
  }

  &__footer {
    padding: 18px 0 6px;
    color: #b2bfcd;
    font-size: 10.5px;
    text-align: center;
    letter-spacing: 0.02em;
  }
}

.search-fade-enter-active,
.search-fade-leave-active {
  transition:
    opacity 0.16s var(--gp-ease),
    transform 0.16s var(--gp-ease);
}

.search-fade-enter-from,
.search-fade-leave-to {
  opacity: 0;
  transform: translateY(-4px);
}

@media (max-width: 1280px) {
  .global-search {
    width: 200px;
  }

  .account__meta {
    display: none;
  }
}

@media (max-width: 900px) {
  .admin-shell {
    --sidebar-current: var(--gp-sidebar-collapsed);
  }

  .sidebar {
    width: var(--gp-sidebar-collapsed);
  }

  .brand {
    justify-content: center;
    padding: 0;
  }

  .brand__text,
  .nav__label,
  .nav__group-title,
  .nav__badge,
  .sidebar__status {
    display: none !important;
  }

  .nav {
    padding: 8px 9px 14px;

    &__item {
      justify-content: center;
      padding: 0;
    }

    &__badge--dot {
      display: block !important;
    }
  }

  .sidebar__footer {
    justify-content: center;
  }

  .topbar {
    padding: 0 14px;
  }

  .breadcrumbs {
    display: none;
  }

  .ai-pill__text {
    display: none;
  }

  .content {
    padding: 14px;
  }
}
</style>

<template>
  <div class="gp-view config-view">
    <PageHeader
      eyebrow="System Configuration"
      title="系统配置"
      :description="`共 ${configs.length} 项运行参数，修改后实时生效`"
    >
      <el-button :loading="loading" @click="refreshConfigs">
        <el-icon v-if="!loading"><Refresh /></el-icon>
        刷新
      </el-button>
      <el-button
        type="primary"
        :loading="savingAll"
        :disabled="dirtyCount === 0"
        @click="saveAll"
      >
        <el-icon v-if="!savingAll"><Check /></el-icon>
        全部保存<span v-if="dirtyCount > 0">（{{ dirtyCount }}）</span>
      </el-button>
    </PageHeader>

    <div class="config-note">
      <span class="config-note__icon">
        <el-icon :size="16"><WarningFilled /></el-icon>
      </span>
      <div class="config-note__text">
        <b>配置变更将实时影响线上服务</b>
        <span>涉及 AI 服务开关、限流、积分与通知策略，请确认影响范围后再保存。</span>
      </div>
      <span v-if="dirtyCount > 0" class="config-note__state is-dirty">
        {{ dirtyCount }} 项待保存
      </span>
      <span v-else class="config-note__state is-synced">
        <el-icon :size="11"><Check /></el-icon>
        全部已同步
      </span>
    </div>

    <div class="config-toolbar">
      <el-input v-model="keyword" class="search-input" placeholder="搜索配置项 / 说明" clearable>
        <template #prefix>
          <el-icon><Search /></el-icon>
        </template>
      </el-input>
      <span class="config-toolbar__count">
        匹配 <b>{{ filteredCount }}</b> 项
        <template v-if="dirtyCount > 0"> · 已修改 <b>{{ dirtyCount }}</b> 项</template>
      </span>
    </div>

    <div v-if="loading" class="config-skeleton">
      <div v-for="groupIndex in 2" :key="groupIndex" class="config-skeleton__card">
        <div class="config-skeleton__head">
          <span class="config-skeleton__icon" />
          <div><span /><span /></div>
        </div>
        <div v-for="row in 3" :key="row" class="config-skeleton__row">
          <div class="config-skeleton__lines">
            <span />
            <span />
          </div>
          <span class="config-skeleton__field" />
        </div>
      </div>
    </div>

    <EmptyState
      v-else-if="failed"
      tone="error"
      title="配置项加载失败"
      description="请确认后端服务已启动，或检查管理员权限"
    >
      <el-button size="small" @click="load">重新加载</el-button>
    </EmptyState>

    <EmptyState
      v-else-if="groups.length === 0"
      :tone="keyword ? 'search' : 'default'"
      :title="keyword ? '没有匹配的配置项' : '暂无配置项'"
      :description="keyword ? '尝试更换关键词搜索' : '后端配置中心尚未初始化'"
    >
      <el-button v-if="keyword" size="small" plain @click="keyword = ''">清除搜索</el-button>
    </EmptyState>

    <template v-else>
      <section v-for="group in groups" :key="group.key" class="config-group">
      <header class="config-group__head">
        <span class="config-group__icon" :class="`is-${group.key}`">
          <el-icon :size="16"><component :is="group.icon" /></el-icon>
        </span>
        <div class="config-group__title">
          <h3>{{ group.title }}</h3>
          <span>{{ group.items.length }} 项配置</span>
        </div>
      </header>

      <div class="config-group__list">
        <div v-for="item in group.items" :key="item.key" class="config-row">
          <div class="config-row__info">
            <div class="config-row__key-line">
              <span class="config-key gp-mono">{{ item.key }}</span>
              <span v-if="isDirty(item)" class="dirty-dot" title="有未保存的修改" />
            </div>
            <p class="config-row__desc">{{ item.description || '暂无配置说明' }}</p>
            <span v-if="item.updatedAt" class="config-row__time">
              更新于 {{ formatDateTime(item.updatedAt) }}
            </span>
          </div>

          <div class="config-row__control">
            <div class="config-row__field">
              <button
                v-if="isBooleanConfig(item)"
                type="button"
                class="config-switch"
                :class="{ 'is-on': isTrue(item) }"
                @click="toggleBoolean(item)"
              >
                <span class="config-switch__track"><i /></span>
                <span class="config-switch__label">{{ isTrue(item) ? '已开启' : '已关闭' }}</span>
              </button>

              <el-input
                v-else
                v-model="drafts[item.key]"
                :type="isSecret(item.key) ? 'password' : 'text'"
                :show-password="isSecret(item.key)"
                :placeholder="`请输入 ${item.key} 的值`"
                @keyup.enter="saveItem(item)"
              >
                <template #prefix>
                  <span class="config-value-prefix">value</span>
                </template>
              </el-input>
            </div>

            <div class="config-row__actions">
              <template v-if="isDirty(item)">
                <button type="button" class="ghost-action" @click="resetDraft(item)">
                  <el-icon :size="11"><RefreshLeft /></el-icon>
                  撤销
                </button>
                <button
                  type="button"
                  class="save-action"
                  :disabled="savingKey === item.key"
                  @click="saveItem(item)"
                >
                  <span v-if="savingKey === item.key" class="mini-spinner" />
                  <el-icon v-else :size="11"><Check /></el-icon>
                  {{ savingKey === item.key ? '保存中' : '保存' }}
                </button>
              </template>
              <span v-else class="synced-mark">
                <el-icon :size="11"><Check /></el-icon>
                已同步
              </span>
            </div>
          </div>
        </div>
        </div>
      </section>
    </template>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref, type Component } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  Bell,
  Check,
  Cpu,
  Goods,
  Lock,
  Refresh,
  RefreshLeft,
  Search,
  Setting,
  WarningFilled,
} from '@element-plus/icons-vue'
import PageHeader from '@/components/PageHeader.vue'
import EmptyState from '@/components/EmptyState.vue'
import { fetchConfigs, updateConfig } from '@/api/system'
import type { ConfigItem } from '@/types/system'
import { formatDateTime } from '@/utils/format'

type GroupKey = 'ai' | 'mall' | 'security' | 'notify' | 'system' | 'other'

interface GroupMeta {
  title: string
  icon: Component
}

const GROUP_META: Record<GroupKey, GroupMeta> = {
  ai: { title: 'AI 服务', icon: Cpu },
  mall: { title: '积分商城', icon: Goods },
  security: { title: '安全与认证', icon: Lock },
  notify: { title: '通知与预警', icon: Bell },
  system: { title: '平台运行', icon: Setting },
  other: { title: '其他配置', icon: Setting },
}

const GROUP_ORDER: GroupKey[] = ['ai', 'mall', 'security', 'notify', 'system', 'other']

const configs = ref<ConfigItem[]>([])
const drafts = reactive<Record<string, string>>({})
const keyword = ref('')
const loading = ref(false)
const failed = ref(false)
const savingKey = ref<string | null>(null)
const savingAll = ref(false)

async function load(): Promise<void> {
  loading.value = true
  failed.value = false
  try {
    const result = await fetchConfigs()
    configs.value = result ?? []
    Object.keys(drafts).forEach((key) => delete drafts[key])
    configs.value.forEach((item) => {
      drafts[item.key] = item.value ?? ''
    })
  } catch {
    configs.value = []
    failed.value = true
  } finally {
    loading.value = false
  }
}

function groupKeyOf(key: string): GroupKey {
  const prefix = key.includes('.') ? key.split('.')[0].toLowerCase() : ''
  if (prefix === 'ai') return 'ai'
  if (prefix === 'mall' || prefix === 'reward' || prefix === 'shop') return 'mall'
  if (prefix === 'security' || prefix === 'auth' || prefix === 'jwt') return 'security'
  if (prefix === 'notify' || prefix === 'notification' || prefix === 'alert') return 'notify'
  if (prefix === 'system' || prefix === 'platform' || prefix === 'app') return 'system'
  return 'other'
}

const filteredConfigs = computed(() => {
  const value = keyword.value.trim().toLowerCase()
  if (!value) return configs.value
  return configs.value.filter((item) =>
    `${item.key} ${item.description ?? ''} ${drafts[item.key] ?? ''}`.toLowerCase().includes(value),
  )
})

const filteredCount = computed(() => filteredConfigs.value.length)

const groups = computed(() => {
  const buckets = new Map<GroupKey, ConfigItem[]>()
  filteredConfigs.value.forEach((item) => {
    const key = groupKeyOf(item.key)
    const list = buckets.get(key)
    if (list) list.push(item)
    else buckets.set(key, [item])
  })

  return GROUP_ORDER.filter((key) => (buckets.get(key)?.length ?? 0) > 0).map((key) => ({
    key,
    title: GROUP_META[key].title,
    icon: GROUP_META[key].icon,
    items: buckets.get(key) ?? [],
  }))
})

const dirtyCount = computed(
  () => configs.value.filter((item) => isDirty(item)).length,
)

function isDirty(item: ConfigItem): boolean {
  return (drafts[item.key] ?? '') !== (item.value ?? '')
}

function isBooleanConfig(item: ConfigItem): boolean {
  const value = (item.value ?? '').trim().toLowerCase()
  return value === 'true' || value === 'false'
}

function isTrue(item: ConfigItem): boolean {
  return (drafts[item.key] ?? '').trim().toLowerCase() === 'true'
}

function isSecret(key: string): boolean {
  const value = key.toLowerCase()
  return (
    value.includes('secret') ||
    value.includes('password') ||
    value.includes('token') ||
    value.includes('api-key') ||
    value.includes('apikey')
  )
}

function toggleBoolean(item: ConfigItem): void {
  drafts[item.key] = isTrue(item) ? 'false' : 'true'
}

function resetDraft(item: ConfigItem): void {
  drafts[item.key] = item.value ?? ''
}

async function saveItem(item: ConfigItem): Promise<void> {
  if (!isDirty(item) || savingKey.value) return
  const value = drafts[item.key] ?? ''
  savingKey.value = item.key
  try {
    await updateConfig(item.key, value)
    item.value = value
    item.updatedAt = new Date().toISOString()
    ElMessage.success(`配置 ${item.key} 已保存`)
  } catch {
    // 全局错误提示
  } finally {
    savingKey.value = null
  }
}

async function saveAll(): Promise<void> {
  if (savingAll.value) return
  const changed = configs.value.filter((item) => isDirty(item))
  if (changed.length === 0) {
    ElMessage.info('没有需要保存的配置')
    return
  }

  savingAll.value = true
  let saved = 0
  for (const item of changed) {
    try {
      await updateConfig(item.key, drafts[item.key] ?? '')
      item.value = drafts[item.key] ?? ''
      item.updatedAt = new Date().toISOString()
      saved += 1
    } catch {
      // 错误提示由拦截器统一展示
    }
  }
  savingAll.value = false

  if (saved > 0) {
    ElMessage.success(`已保存 ${saved} 项配置`)
  }
}

async function refreshConfigs(): Promise<void> {
  if (dirtyCount.value > 0) {
    try {
      await ElMessageBox.confirm(
        `当前有 ${dirtyCount.value} 项配置尚未保存，刷新后将丢失修改。确认继续吗？`,
        '刷新配置',
        {
          confirmButtonText: '放弃修改并刷新',
          cancelButtonText: '返回',
          type: 'warning',
        },
      )
    } catch {
      return
    }
  }
  await load()
}

onMounted(() => {
  void load()
})
</script>

<style scoped lang="scss">
.config-note {
  display: flex;
  align-items: center;
  gap: 11px;
  padding: 11px 15px;
  background: #fffbf1;
  border: 1px solid #fbe7b4;
  border-radius: 11px;

  &__icon {
    display: grid;
    width: 28px;
    height: 28px;
    flex-shrink: 0;
    color: #b45309;
    background: #fef3c7;
    border-radius: 8px;
    place-items: center;
  }

  &__text {
    display: flex;
    flex-direction: column;
    min-width: 0;
    line-height: 1.5;

    b {
      color: #92400e;
      font-size: 12px;
      font-weight: 600;
    }

    span {
      color: #b45309;
      font-size: 10.5px;
    }
  }

  &__state {
    display: inline-flex;
    align-items: center;
    gap: 4px;
    flex-shrink: 0;
    margin-left: auto;
    padding: 3px 8px;
    font-size: 9.5px;
    font-weight: 500;
    border-radius: 999px;

    &.is-dirty {
      color: #b45309;
      background: #fef3c7;
    }

    &.is-synced {
      color: #15803d;
      background: #f0fdf4;
    }
  }
}

.config-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;

  &__count {
    color: var(--gp-text-muted);
    font-size: 11px;

    b {
      color: var(--gp-text);
      font-weight: 600;
      font-variant-numeric: tabular-nums;
    }
  }
}

.search-input {
  width: 280px;
}

.config-group {
  overflow: hidden;
  background: var(--gp-card);
  border: 1px solid var(--gp-border);
  border-radius: var(--gp-radius-card);
  box-shadow: var(--gp-shadow-card);

  &__head {
    display: flex;
    align-items: center;
    gap: 10px;
    padding: 15px 18px;
    background: linear-gradient(180deg, #fff 0%, #fbfdfd 100%);
    border-bottom: 1px solid var(--gp-border);
  }

  &__icon {
    display: grid;
    width: 31px;
    height: 31px;
    flex-shrink: 0;
    color: var(--gp-primary-dark);
    background: var(--gp-primary-light);
    border-radius: 8px;
    place-items: center;

    &.is-ai {
      color: #6d28d9;
      background: #f5f3ff;
    }

    &.is-mall {
      color: #b45309;
      background: #fffbeb;
    }

    &.is-security {
      color: #1d4ed8;
      background: #eff6ff;
    }

    &.is-notify {
      color: #be185d;
      background: #fdf2f8;
    }
  }

  &__title {
    line-height: 1.4;

    h3 {
      color: var(--gp-text);
      font-size: 13px;
      font-weight: 600;
    }

    span {
      color: var(--gp-text-muted);
      font-size: 9.5px;
    }
  }

  &__list {
    padding: 0 18px;
  }
}

.config-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 24px;
  padding: 14px 0;
  border-bottom: 1px solid #f1f5f8;

  &:last-child {
    border-bottom: none;
  }

  &__info {
    min-width: 0;
    flex: 1;
  }

  &__key-line {
    display: flex;
    align-items: center;
    gap: 6px;
  }

  &__desc {
    margin-top: 3px;
    color: var(--gp-text-muted);
    font-size: 10.5px;
    line-height: 1.55;
  }

  &__time {
    display: block;
    margin-top: 3px;
    color: #b2bfcd;
    font-size: 8.5px;
  }

  &__control {
    display: flex;
    align-items: center;
    gap: 10px;
    width: 440px;
    flex-shrink: 0;
  }

  &__field {
    flex: 1;
    min-width: 0;

    :deep(.el-input__wrapper) {
      padding: 0 10px;
      background: #f8fafb;
    }

    :deep(.el-input__inner) {
      height: 32px;
      font-family: var(--gp-font-mono);
      font-size: 11px;
    }
  }

  &__actions {
    display: flex;
    align-items: center;
    justify-content: flex-end;
    gap: 5px;
    width: 108px;
    flex-shrink: 0;
  }
}

.config-key {
  color: var(--gp-text);
  font-size: 11.5px;
  font-weight: 500;
}

.dirty-dot {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: #f59e0b;
  box-shadow: 0 0 0 2px rgba(245, 158, 11, 0.14);
}

.config-switch {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  height: 32px;
  padding: 0 9px;
  background: #f8fafb;
  border: 1px solid var(--gp-border);
  border-radius: 8px;

  &__track {
    position: relative;
    width: 28px;
    height: 15px;
    background: #dbe3ea;
    border-radius: 999px;
    transition: background-color 0.2s var(--gp-ease);

    i {
      position: absolute;
      top: 2px;
      left: 2px;
      width: 11px;
      height: 11px;
      background: #fff;
      border-radius: 50%;
      box-shadow: 0 1px 3px rgba(16, 40, 60, 0.18);
      transition: left 0.2s var(--gp-ease);
    }
  }

  &__label {
    color: var(--gp-text-muted);
    font-size: 10px;
  }

  &.is-on {
    .config-switch__track {
      background: var(--gp-primary);

      i {
        left: 15px;
      }
    }

    .config-switch__label {
      color: var(--gp-primary-dark);
    }
  }
}

.config-value-prefix {
  margin-right: 4px;
  padding-right: 6px;
  color: #b2bfcd;
  font-family: var(--gp-font-mono);
  font-size: 8.5px;
  border-right: 1px solid var(--gp-border);
}

.ghost-action,
.save-action {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  height: 26px;
  padding: 0 7px;
  font-size: 9.5px;
  font-weight: 500;
  border-radius: 5px;
  transition: all 0.16s var(--gp-ease);
}

.ghost-action {
  color: var(--gp-text-muted);
  background: transparent;
  border: none;

  &:hover {
    color: var(--gp-text-secondary);
    background: #f1f5f9;
  }
}

.save-action {
  color: #fff;
  background: var(--gp-primary);
  border: none;
  box-shadow: 0 3px 8px rgba(18, 181, 165, 0.2);

  &:hover:not(:disabled) {
    background: var(--gp-primary-dark);
  }

  &:disabled {
    cursor: wait;
    opacity: 0.7;
  }
}

.synced-mark {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  color: #a9b6c5;
  font-size: 9px;
}

.mini-spinner {
  width: 10px;
  height: 10px;
  border: 1.5px solid rgba(255, 255, 255, 0.4);
  border-top-color: #fff;
  border-radius: 50%;
  animation: gp-spin 0.7s linear infinite;
}

.config-skeleton {
  display: flex;
  flex-direction: column;
  gap: 16px;

  &__card {
    padding: 18px;
    background: #fff;
    border: 1px solid var(--gp-border);
    border-radius: var(--gp-radius-card);
  }

  &__head {
    display: flex;
    align-items: center;
    gap: 10px;
    padding-bottom: 14px;
    border-bottom: 1px solid #f1f5f8;

    div {
      display: flex;
      flex-direction: column;
      gap: 5px;
    }
  }

  &__icon {
    width: 31px;
    height: 31px;
    border-radius: 8px;
  }

  span {
    display: block;
    background: linear-gradient(90deg, #f2f5f8 25%, #fafcfc 37%, #f2f5f8 63%);
    background-size: 400% 100%;
    border-radius: 4px;
    animation: gp-shimmer 1.4s ease infinite;
  }

  &__head span:not(.config-skeleton__icon) {
    width: 88px;
    height: 9px;

    &:last-child {
      width: 52px;
      height: 8px;
    }
  }

  &__row {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 20px;
    padding: 14px 0;
    border-bottom: 1px solid #f6f9fa;

    &:last-child {
      border-bottom: none;
    }
  }

  &__lines {
    display: flex;
    flex-direction: column;
    gap: 7px;
    flex: 1;

    span:first-child {
      width: 150px;
      height: 10px;
    }

    span:last-child {
      width: 240px;
      height: 8px;
    }
  }

  &__field {
    width: 290px;
    height: 32px;
    border-radius: 8px !important;
  }
}

@media (max-width: 1080px) {
  .config-row {
    align-items: flex-start;
    flex-direction: column;
    gap: 10px;

    &__control {
      width: 100%;
    }
  }
}

@media (max-width: 680px) {
  .config-note {
    align-items: flex-start;
    flex-wrap: wrap;

    &__state {
      margin-left: 39px;
    }
  }

  .search-input {
    width: 100%;
  }

  .config-row__control {
    flex-wrap: wrap;
  }

  .config-row__actions {
    width: 100%;
    justify-content: flex-start;
  }

  .config-skeleton__field {
    display: none;
  }
}
</style>

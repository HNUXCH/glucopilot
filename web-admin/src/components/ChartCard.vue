<template>
  <section class="chart-card">
    <header class="chart-card__header">
      <div class="chart-card__heading">
        <h3 class="chart-card__title">{{ title }}</h3>
        <p v-if="subtitle" class="chart-card__subtitle">{{ subtitle }}</p>
      </div>
      <div v-if="$slots.extra" class="chart-card__extra">
        <slot name="extra" />
      </div>
    </header>

    <div class="chart-card__body" :style="bodyStyle">
      <slot />
      <div v-if="loading" class="chart-card__mask">
        <div class="chart-skeleton" aria-hidden="true">
          <span
            v-for="(height, index) in skeletonBars"
            :key="index"
            :style="{ height: `${height}%`, animationDelay: `${index * 60}ms` }"
          />
        </div>
      </div>
      <div v-else-if="empty" class="chart-card__mask chart-card__mask--empty">
        <EmptyState
          compact
          :title="emptyTitle"
          :description="emptyDescription"
          :tone="emptyTone"
        >
          <slot name="empty-action" />
        </EmptyState>
      </div>
    </div>

    <footer v-if="$slots.footer" class="chart-card__footer">
      <slot name="footer" />
    </footer>
  </section>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import EmptyState from './EmptyState.vue'

interface Props {
  title: string
  subtitle?: string
  height?: number | string
  loading?: boolean
  empty?: boolean
  emptyTitle?: string
  emptyDescription?: string
  emptyTone?: 'default' | 'error' | 'search'
}

const props = withDefaults(defineProps<Props>(), {
  subtitle: '',
  height: 320,
  loading: false,
  empty: false,
  emptyTitle: '暂无图表数据',
  emptyDescription: '数据接入后将在此展示',
  emptyTone: 'default',
})

const bodyStyle = computed(() => ({
  height: typeof props.height === 'number' ? `${props.height}px` : props.height,
}))

const skeletonBars = [38, 62, 48, 74, 56, 82, 64, 90, 70, 54, 76, 44]
</script>

<style scoped lang="scss">
.chart-card {
  display: flex;
  flex-direction: column;
  min-width: 0;
  background: var(--gp-card);
  border: 1px solid var(--gp-border);
  border-radius: var(--gp-radius-card);
  box-shadow: var(--gp-shadow-card);

  &__header {
    display: flex;
    align-items: flex-start;
    justify-content: space-between;
    gap: 12px;
    padding: 18px 20px 6px;
  }

  &__heading {
    min-width: 0;
  }

  &__title {
    color: var(--gp-text);
    font-size: 14.5px;
    font-weight: 600;
    line-height: 1.4;
    letter-spacing: -0.01em;
  }

  &__subtitle {
    margin-top: 3px;
    color: var(--gp-text-muted);
    font-size: 12px;
    line-height: 1.5;
  }

  &__extra {
    display: flex;
    align-items: center;
    gap: 8px;
    flex-shrink: 0;
  }

  &__body {
    position: relative;
    min-width: 0;
    padding: 4px 10px 10px;
  }

  &__mask {
    position: absolute;
    inset: 0;
    z-index: 2;
    display: flex;
    align-items: center;
    justify-content: center;
    background: rgba(255, 255, 255, 0.94);
    border-radius: 0 0 var(--gp-radius-card) var(--gp-radius-card);
    backdrop-filter: blur(2px);

    &--empty {
      background: #fff;
    }
  }

  &__footer {
    padding: 0 20px 16px;
  }
}

.chart-skeleton {
  display: flex;
  align-items: flex-end;
  justify-content: center;
  gap: 10px;
  width: 82%;
  height: 62%;
  padding: 0 10px;

  span {
    flex: 1;
    max-width: 34px;
    background: linear-gradient(180deg, #eef7f5 0%, #f5f9f8 100%);
    border-radius: 5px 5px 2px 2px;
    animation: skeleton-rise 1.6s var(--gp-ease) infinite alternate;
  }
}

@keyframes skeleton-rise {
  from {
    opacity: 0.45;
    transform: scaleY(0.92);
    transform-origin: bottom;
  }
  to {
    opacity: 1;
    transform: scaleY(1);
    transform-origin: bottom;
  }
}
</style>

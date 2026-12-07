<template>
  <div class="empty-state" :class="[`empty-state--${tone}`, { 'empty-state--compact': compact }]">
    <div class="empty-state__art" aria-hidden="true">
      <svg viewBox="0 0 136 96" fill="none">
        <ellipse cx="68" cy="87" rx="42" ry="5" fill="currentColor" opacity="0.08" />
        <rect
          x="31"
          y="14"
          width="74"
          height="59"
          rx="11"
          fill="#fff"
          stroke="currentColor"
          stroke-opacity="0.26"
        />
        <rect x="41" y="26" width="28" height="4" rx="2" fill="currentColor" opacity="0.2" />
        <rect x="41" y="34" width="18" height="4" rx="2" fill="currentColor" opacity="0.1" />
        <path
          d="M41 61h9l4.5-11.5 6 20.5 5.5-13 3.5 4h14"
          stroke="currentColor"
          stroke-width="2.2"
          stroke-linecap="round"
          stroke-linejoin="round"
        />
        <circle cx="106" cy="23" r="10" fill="currentColor" opacity="0.1" />
        <path
          d="M102 23h8M106 19v8"
          stroke="currentColor"
          stroke-width="1.8"
          stroke-linecap="round"
        />
        <circle cx="26" cy="44" r="2.5" fill="currentColor" opacity="0.35" />
        <circle cx="112" cy="62" r="1.8" fill="currentColor" opacity="0.3" />
      </svg>
    </div>
    <h3 class="empty-state__title">{{ title }}</h3>
    <p v-if="description" class="empty-state__description">{{ description }}</p>
    <div v-if="$slots.default" class="empty-state__actions">
      <slot />
    </div>
  </div>
</template>

<script setup lang="ts">
interface Props {
  title?: string
  description?: string
  compact?: boolean
  tone?: 'default' | 'error' | 'search'
}

withDefaults(defineProps<Props>(), {
  title: '暂无数据',
  description: '',
  compact: false,
  tone: 'default',
})
</script>

<style scoped lang="scss">
.empty-state {
  --empty-accent: var(--gp-primary);

  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 36px 20px;
  text-align: center;

  &--error {
    --empty-accent: var(--gp-danger);
  }

  &--search {
    --empty-accent: var(--gp-info);
  }

  &__art {
    position: relative;
    width: 136px;
    height: 96px;
    margin-bottom: 8px;
    color: var(--empty-accent);

    &::before {
      position: absolute;
      inset: 12px 20px 4px;
      content: '';
      background: radial-gradient(circle at 50% 55%, currentColor 0%, transparent 68%);
      opacity: 0.1;
      filter: blur(10px);
    }

    svg {
      position: relative;
      width: 100%;
      height: 100%;
    }
  }

  &__title {
    color: var(--gp-text);
    font-size: 14px;
    font-weight: 600;
    line-height: 1.5;
  }

  &__description {
    max-width: 380px;
    margin-top: 4px;
    color: var(--gp-text-muted);
    font-size: 12.5px;
    line-height: 1.7;
  }

  &__actions {
    display: flex;
    align-items: center;
    gap: 8px;
    margin-top: 14px;
  }

  &--compact {
    padding: 18px 12px;

    .empty-state__art {
      width: 84px;
      height: 60px;
      margin-bottom: 2px;
    }

    .empty-state__title {
      font-size: 13px;
    }

    .empty-state__description {
      font-size: 12px;
    }

    .empty-state__actions {
      margin-top: 10px;
    }
  }
}
</style>

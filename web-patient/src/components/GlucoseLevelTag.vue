<script setup lang="ts">
import { computed } from 'vue'
import type { GlucoseLevel } from '@/types'
import { levelMeta } from '@/utils/glucose'

const props = withDefaults(
  defineProps<{
    level: GlucoseLevel
    size?: 'sm' | 'md' | 'lg'
    dot?: boolean
    label?: string
  }>(),
  {
    size: 'sm',
    dot: true,
    label: ''
  }
)

const meta = computed(() => levelMeta(props.level))
</script>

<template>
  <span
    class="level-tag"
    :class="`level-tag--${size}`"
    :style="{ color: meta.textColor, background: meta.softColor }"
  >
    <i v-if="dot" class="level-tag__dot" :style="{ background: meta.color }" />
    {{ label || meta.label }}
  </span>
</template>

<style scoped lang="scss">
.level-tag {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  flex-shrink: 0;
  border-radius: 999px;
  font-weight: 600;
  line-height: 1.2;
  white-space: nowrap;

  &__dot {
    width: 5px;
    height: 5px;
    border-radius: 50%;
    flex-shrink: 0;
  }

  &--sm {
    padding: 3px 8px;
    font-size: 11px;
  }

  &--md {
    padding: 4px 10px;
    font-size: 12px;
  }

  &--lg {
    padding: 6px 14px;
    font-size: 13px;
  }
}
</style>

<script setup lang="ts">
withDefaults(
  defineProps<{
    label: string
    value: string | number
    unit?: string
    hint?: string
    icon?: string
    tone?: 'primary' | 'green' | 'amber' | 'blue'
  }>(),
  {
    unit: '',
    hint: '',
    icon: '',
    tone: 'primary'
  }
)
</script>

<template>
  <div class="stat-pill" :class="`stat-pill--${tone}`">
    <div class="stat-pill__head">
      <span class="stat-pill__label">{{ label }}</span>
      <span v-if="icon" class="stat-pill__icon">
        <van-icon :name="icon" />
      </span>
    </div>
    <div class="stat-pill__value num">
      {{ value }}
      <span v-if="unit" class="stat-pill__unit">{{ unit }}</span>
    </div>
    <p v-if="hint" class="stat-pill__hint">{{ hint }}</p>
  </div>
</template>

<style scoped lang="scss">
.stat-pill {
  position: relative;
  padding: 13px 12px 12px;
  border-radius: 16px;
  background: #fff;
  box-shadow: 0 4px 14px rgba(12, 74, 74, 0.05);
  overflow: hidden;

  &::after {
    content: '';
    position: absolute;
    right: -14px;
    bottom: -20px;
    width: 52px;
    height: 52px;
    border-radius: 50%;
    background: var(--accent-soft);
    opacity: 0.7;
  }

  &--primary {
    --accent: #12b5a5;
    --accent-soft: #e7f8f5;
  }

  &--green {
    --accent: #22c55e;
    --accent-soft: #e9f9ef;
  }

  &--amber {
    --accent: #f59e0b;
    --accent-soft: #fef4e6;
  }

  &--blue {
    --accent: #3b82f6;
    --accent-soft: #eaf2fe;
  }
}

.stat-pill__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 4px;
}

.stat-pill__label {
  color: #6b8089;
  font-size: 12px;
  white-space: nowrap;
}

.stat-pill__icon {
  display: grid;
  place-items: center;
  width: 20px;
  height: 20px;
  border-radius: 7px;
  color: var(--accent);
  background: var(--accent-soft);
  font-size: 12px;
}

.stat-pill__value {
  position: relative;
  z-index: 1;
  margin-top: 6px;
  color: #16323a;
  font-size: 21px;
  font-weight: 600;
  line-height: 1.15;
  white-space: nowrap;
}

.stat-pill__unit {
  margin-left: 2px;
  color: #9aafb7;
  font-size: 10px;
  font-weight: 500;
}

.stat-pill__hint {
  position: relative;
  z-index: 1;
  margin-top: 3px;
  color: #9aafb7;
  font-size: 10px;
  white-space: nowrap;
}
</style>

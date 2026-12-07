<script setup lang="ts">
withDefaults(
  defineProps<{
    icon?: string
    title: string
    description?: string
    actionText?: string
    tone?: 'primary' | 'neutral'
  }>(),
  {
    icon: 'records-o',
    description: '',
    actionText: '',
    tone: 'primary'
  }
)

defineEmits<{ action: [] }>()
</script>

<template>
  <div class="empty-state" :class="`empty-state--${tone}`">
    <div class="empty-state__art">
      <span class="empty-state__blob" />
      <span class="empty-state__dot empty-state__dot--one" />
      <span class="empty-state__dot empty-state__dot--two" />
      <span class="empty-state__icon">
        <van-icon :name="icon" />
      </span>
    </div>
    <h3 class="empty-state__title">{{ title }}</h3>
    <p v-if="description" class="empty-state__desc">{{ description }}</p>
    <van-button
      v-if="actionText"
      class="empty-state__btn"
      size="small"
      round
      plain
      type="primary"
      @click="$emit('action')"
    >
      {{ actionText }}
    </van-button>
  </div>
</template>

<style scoped lang="scss">
.empty-state {
  display: flex;
  flex-direction: column;
  align-items: center;
  padding: 32px 24px 28px;
  text-align: center;

  &--neutral {
    --empty-accent: #8aa0a8;
    --empty-soft: rgba(107, 128, 137, 0.08);
  }

  &--primary {
    --empty-accent: #12b5a5;
    --empty-soft: rgba(18, 181, 165, 0.1);
  }
}

.empty-state__art {
  position: relative;
  display: grid;
  place-items: center;
  width: 92px;
  height: 92px;
  margin-bottom: 14px;
}

.empty-state__blob {
  position: absolute;
  inset: 8px;
  border-radius: 46% 54% 58% 42% / 52% 44% 56% 48%;
  background: var(--empty-soft);
  animation: gp-float 5s ease-in-out infinite;
}

.empty-state__icon {
  position: relative;
  display: grid;
  place-items: center;
  width: 48px;
  height: 48px;
  border-radius: 50%;
  color: var(--empty-accent);
  background: #fff;
  box-shadow: 0 8px 20px rgba(12, 74, 74, 0.1);
  font-size: 23px;
}

.empty-state__dot {
  position: absolute;
  border-radius: 50%;
  background: var(--empty-accent);
  opacity: 0.35;

  &--one {
    width: 6px;
    height: 6px;
    top: 16px;
    right: 12px;
  }

  &--two {
    width: 4px;
    height: 4px;
    bottom: 20px;
    left: 10px;
    opacity: 0.22;
  }
}

.empty-state__title {
  color: #16323a;
  font-size: 15px;
  font-weight: 600;
}

.empty-state__desc {
  max-width: 260px;
  margin-top: 6px;
  color: #9aafb7;
  font-size: 12px;
  line-height: 1.65;
}

.empty-state__btn {
  margin-top: 16px;
  height: 34px;
  padding: 0 18px;
  font-size: 12px;
}
</style>

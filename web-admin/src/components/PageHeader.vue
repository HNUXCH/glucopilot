<template>
  <header class="page-header">
    <div class="page-header__main">
      <div v-if="eyebrow" class="page-header__eyebrow">
        <span class="page-header__eyebrow-dot" />
        {{ eyebrow }}
      </div>
      <div class="page-header__title-row">
        <h1 class="page-header__title">{{ title }}</h1>
        <slot name="title-extra" />
      </div>
      <p v-if="description || $slots.description" class="page-header__description">
        <slot name="description">{{ description }}</slot>
      </p>
    </div>
    <div v-if="$slots.default" class="page-header__actions">
      <slot />
    </div>
  </header>
</template>

<script setup lang="ts">
interface Props {
  title: string
  description?: string
  eyebrow?: string
}

withDefaults(defineProps<Props>(), {
  description: '',
  eyebrow: '',
})
</script>

<style scoped lang="scss">
.page-header {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 20px;
  padding: 2px 2px 0;

  &__main {
    min-width: 0;
  }

  &__eyebrow {
    display: inline-flex;
    align-items: center;
    gap: 6px;
    margin-bottom: 6px;
    color: var(--gp-primary-dark);
    font-size: 11px;
    font-weight: 600;
    letter-spacing: 0.12em;
    text-transform: uppercase;
  }

  &__eyebrow-dot {
    width: 5px;
    height: 5px;
    border-radius: 50%;
    background: var(--gp-primary);
    box-shadow: 0 0 0 3px rgba(18, 181, 165, 0.12);
  }

  &__title-row {
    display: flex;
    align-items: center;
    gap: 10px;
    flex-wrap: wrap;
  }

  &__title {
    color: var(--gp-text);
    font-size: 22px;
    font-weight: 700;
    line-height: 1.28;
    letter-spacing: -0.02em;
  }

  &__description {
    margin-top: 5px;
    color: var(--gp-text-secondary);
    font-size: 13px;
    line-height: 1.6;
  }

  &__actions {
    display: flex;
    align-items: center;
    gap: 8px;
    flex-shrink: 0;
    flex-wrap: wrap;
  }
}

@media (max-width: 768px) {
  .page-header {
    align-items: flex-start;
    flex-direction: column;
    gap: 12px;

    &__title {
      font-size: 20px;
    }
  }
}
</style>

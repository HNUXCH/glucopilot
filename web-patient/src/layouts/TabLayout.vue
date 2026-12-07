<script setup lang="ts">
import TabBar from '@/components/TabBar.vue'
</script>

<template>
  <div class="tab-layout">
    <router-view v-slot="{ Component }">
      <keep-alive>
        <component :is="Component" />
      </keep-alive>
    </router-view>
    <TabBar />
  </div>
</template>

<style scoped lang="scss">
.tab-layout {
  min-height: 100vh;
}
</style>

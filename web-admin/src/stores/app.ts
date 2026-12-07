import { ref } from 'vue'
import { defineStore } from 'pinia'

export type AiServiceStatus = 'checking' | 'online' | 'offline'

const SIDEBAR_KEY = 'gp_sidebar_collapsed'

export const useAppStore = defineStore('app', () => {
  const sidebarCollapsed = ref(localStorage.getItem(SIDEBAR_KEY) === '1')
  const aiStatus = ref<AiServiceStatus>('checking')
  const pendingPosts = ref(0)

  function toggleSidebar(): void {
    sidebarCollapsed.value = !sidebarCollapsed.value
    localStorage.setItem(SIDEBAR_KEY, sidebarCollapsed.value ? '1' : '0')
  }

  function setSidebarCollapsed(collapsed: boolean): void {
    sidebarCollapsed.value = collapsed
    localStorage.setItem(SIDEBAR_KEY, collapsed ? '1' : '0')
  }

  function setAiStatus(status: AiServiceStatus): void {
    aiStatus.value = status
  }

  function setPendingPosts(count: number): void {
    pendingPosts.value = Math.max(0, count)
  }

  return {
    sidebarCollapsed,
    aiStatus,
    pendingPosts,
    toggleSidebar,
    setSidebarCollapsed,
    setAiStatus,
    setPendingPosts,
  }
})

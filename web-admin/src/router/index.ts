import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router'
import AdminLayout from '@/layouts/AdminLayout.vue'
import { useAuthStore } from '@/stores/auth'

declare module 'vue-router' {
  interface RouteMeta {
    title?: string
    public?: boolean
    icon?: string
  }
}

export interface AdminMenuItem {
  title: string
  path: string
  icon: string
  badge?: 'pendingPosts'
}

export interface AdminMenuGroup {
  title: string
  items: AdminMenuItem[]
}

export const adminMenu: AdminMenuGroup[] = [
  {
    title: '总览',
    items: [{ title: '运营看板', path: '/dashboard', icon: 'Odometer' }],
  },
  {
    title: '用户与设备',
    items: [
      { title: '患者管理', path: '/patients', icon: 'User' },
      { title: '设备管理', path: '/devices', icon: 'Monitor' },
    ],
  },
  {
    title: '健康数据',
    items: [{ title: '血糖分析', path: '/glucose', icon: 'TrendCharts' }],
  },
  {
    title: '内容与 AI',
    items: [
      { title: '内容审核', path: '/content/posts', icon: 'ChatDotSquare', badge: 'pendingPosts' },
      { title: 'AI 会话审计', path: '/ai/conversations', icon: 'ChatDotRound' },
      { title: 'AI 反馈', path: '/ai/feedback', icon: 'ChatLineSquare' },
      { title: 'AI 评测', path: '/ai/eval', icon: 'DataAnalysis' },
    ],
  },
  {
    title: '商城运营',
    items: [
      { title: '商品管理', path: '/mall/items', icon: 'Goods' },
      { title: '兑换订单', path: '/mall/orders', icon: 'Tickets' },
    ],
  },
  {
    title: '系统',
    items: [
      { title: '操作日志', path: '/system/audit-logs', icon: 'Document' },
      { title: '系统配置', path: '/system/config', icon: 'Setting' },
    ],
  },
]

const routes: RouteRecordRaw[] = [
  {
    path: '/login',
    name: 'login',
    component: () => import('@/views/login/LoginView.vue'),
    meta: { title: '登录', public: true },
  },
  {
    path: '/',
    component: AdminLayout,
    redirect: '/dashboard',
    children: [
      {
        path: 'dashboard',
        name: 'dashboard',
        component: () => import('@/views/dashboard/DashboardView.vue'),
        meta: { title: '运营看板', icon: 'Odometer' },
      },
      {
        path: 'patients',
        name: 'patients',
        component: () => import('@/views/patient/PatientListView.vue'),
        meta: { title: '患者管理', icon: 'User' },
      },
      {
        path: 'devices',
        name: 'devices',
        component: () => import('@/views/device/DeviceListView.vue'),
        meta: { title: '设备管理', icon: 'Monitor' },
      },
      {
        path: 'glucose',
        name: 'glucose',
        component: () => import('@/views/glucose/GlucoseAnalyticsView.vue'),
        meta: { title: '血糖分析', icon: 'TrendCharts' },
      },
      {
        path: 'content/posts',
        name: 'posts',
        component: () => import('@/views/content/PostAuditView.vue'),
        meta: { title: '内容审核', icon: 'ChatDotSquare' },
      },
      {
        path: 'ai/conversations',
        name: 'ai-conversations',
        component: () => import('@/views/ai/AiConversationView.vue'),
        meta: { title: 'AI 会话审计', icon: 'ChatDotRound' },
      },
      {
        path: 'ai/eval',
        name: 'ai-eval',
        component: () => import('@/views/ai/AiEvalView.vue'),
        meta: { title: 'AI 评测', icon: 'DataAnalysis' },
      },
      {
        path: 'mall/items',
        name: 'mall-items',
        component: () => import('@/views/mall/MallItemView.vue'),
        meta: { title: '商品管理', icon: 'Goods' },
      },
      {
        path: 'mall/orders',
        name: 'mall-orders',
        component: () => import('@/views/mall/ExchangeOrderView.vue'),
        meta: { title: '兑换订单', icon: 'Tickets' },
      },
      {
        path: 'system/audit-logs',
        name: 'audit-logs',
        component: () => import('@/views/system/AuditLogView.vue'),
        meta: { title: '操作日志', icon: 'Document' },
      },
      {
        path: 'system/config',
        name: 'system-config',
        component: () => import('@/views/system/ConfigView.vue'),
        meta: { title: '系统配置', icon: 'Setting' },
      },
    ],
  },
  {
    path: '/:pathMatch(.*)*',
    redirect: '/dashboard',
  },
]

const router = createRouter({
  history: createWebHistory(),
  routes,
  scrollBehavior: () => ({ top: 0 }),
})

router.beforeEach((to) => {
  const auth = useAuthStore()
  const appTitle = import.meta.env.VITE_APP_TITLE || '糖航 GlucoPilot 运营管理后台'
  document.title = to.meta.title ? `${to.meta.title} · 糖航 GlucoPilot` : appTitle

  if (to.meta.public) {
    if (auth.isLoggedIn && to.name === 'login') {
      return { path: '/dashboard' }
    }
    return true
  }

  if (!auth.isLoggedIn) {
    return { name: 'login', query: { redirect: to.fullPath } }
  }
  return true
})

export default router

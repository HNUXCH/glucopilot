import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router'
import { getToken } from '@/api/http'
import TabLayout from '@/layouts/TabLayout.vue'

const routes: RouteRecordRaw[] = [
  {
    path: '/login',
    name: 'login',
    component: () => import('@/views/login/LoginView.vue'),
    meta: { title: '登录', public: true }
  },
  {
    path: '/',
    component: TabLayout,
    children: [
      {
        path: '',
        name: 'home',
        component: () => import('@/views/home/HomeView.vue'),
        meta: { title: '首页', tab: true }
      },
      {
        path: 'records',
        name: 'records',
        component: () => import('@/views/record/RecordListView.vue'),
        meta: { title: '血糖记录', tab: true }
      },
      {
        path: 'ai',
        name: 'ai',
        component: () => import('@/views/ai/AiChatView.vue'),
        meta: { title: '糖糖 AI', tab: true }
      },
      {
        path: 'community',
        name: 'community',
        component: () => import('@/views/community/CommunityListView.vue'),
        meta: { title: '糖友社区', tab: true }
      },
      {
        path: 'me',
        name: 'profile',
        component: () => import('@/views/me/ProfileView.vue'),
        meta: { title: '我的', tab: true }
      }
    ]
  },
  {
    path: '/records/create',
    name: 'record-create',
    component: () => import('@/views/record/RecordCreateView.vue'),
    meta: { title: '记录血糖' }
  },
  {
    path: '/trend',
    name: 'trend',
    component: () => import('@/views/trend/TrendView.vue'),
    meta: { title: '趋势分析' }
  },
  {
    path: '/report',
    name: 'report',
    component: () => import('@/views/report/ReportView.vue'),
    meta: { title: '健康报告' }
  },
  {
    path: '/community/create',
    name: 'post-create',
    component: () => import('@/views/community/PostCreateView.vue'),
    meta: { title: '发布动态' }
  },
  {
    path: '/community/:id',
    name: 'post-detail',
    component: () => import('@/views/community/PostDetailView.vue'),
    props: true,
    meta: { title: '帖子详情' }
  },
  {
    path: '/reward/mall',
    name: 'mall',
    component: () => import('@/views/reward/MallView.vue'),
    meta: { title: '积分商城' }
  },
  {
    path: '/reward/orders',
    name: 'orders',
    component: () => import('@/views/reward/OrderListView.vue'),
    meta: { title: '我的订单' }
  },
  {
    path: '/me/device',
    name: 'device',
    component: () => import('@/views/me/DeviceView.vue'),
    meta: { title: '设备管理' }
  },
  {
    path: '/me/reminder',
    name: 'reminder',
    component: () => import('@/views/me/ReminderView.vue'),
    meta: { title: '测糖提醒' }
  },
  {
    path: '/:pathMatch(.*)*',
    redirect: '/'
  }
]

const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes,
  scrollBehavior(to, _from, savedPosition) {
    if (savedPosition) return savedPosition
    if (to.hash) return { el: to.hash, top: 16 }
    return { top: 0 }
  }
})

router.beforeEach((to) => {
  const token = getToken()
  if (!to.meta.public && !token) {
    return {
      name: 'login',
      query: to.fullPath && to.fullPath !== '/' ? { redirect: to.fullPath } : undefined
    }
  }
  if (to.name === 'login' && token) {
    return { name: 'home' }
  }
  return true
})

router.afterEach((to) => {
  const title = typeof to.meta.title === 'string' ? to.meta.title : ''
  document.title = title ? `${title} · 糖航 GlucoPilot` : '糖航 GlucoPilot'
})

export default router

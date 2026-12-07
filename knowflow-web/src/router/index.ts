import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import AppLayout from '@/layouts/AppLayout.vue'

const routes: RouteRecordRaw[] = [
  {
    path: '/login',
    name: 'login',
    component: () => import('@/views/auth/LoginView.vue'),
    meta: { title: '登录', guestOnly: true },
  },
  {
    path: '/register',
    name: 'register',
    component: () => import('@/views/auth/RegisterView.vue'),
    meta: { title: '初始化企业租户', guestOnly: true },
  },
  {
    path: '/',
    component: AppLayout,
    meta: { requiresAuth: true },
    children: [
      {
        path: '',
        redirect: '/dashboard',
      },
      {
        path: 'dashboard',
        name: 'dashboard',
        component: () => import('@/views/dashboard/DashboardView.vue'),
        meta: { title: '工作台 Dashboard', requiresAuth: true },
      },
      {
        path: 'knowledge',
        name: 'knowledge-list',
        component: () => import('@/views/knowledge/KnowledgeListView.vue'),
        meta: { title: '知识库管理', requiresAuth: true },
      },
      {
        path: 'knowledge/:id',
        name: 'knowledge-detail',
        component: () => import('@/views/knowledge/KnowledgeDetailView.vue'),
        meta: { title: '知识库详情', requiresAuth: true },
      },
      {
        path: 'documents',
        name: 'documents',
        component: () => import('@/views/document/DocumentListView.vue'),
        meta: { title: '文档管理', requiresAuth: true },
      },
      {
        path: 'chat/:conversationId?',
        name: 'chat',
        component: () => import('@/views/chat/ChatView.vue'),
        meta: { title: 'AI 智能问答', requiresAuth: true },
      },
      {
        path: 'applications',
        name: 'applications',
        component: () => import('@/views/application/ApplicationListView.vue'),
        meta: { title: 'AI 应用管理', requiresAuth: true },
      },
      {
        path: 'usage',
        name: 'usage',
        component: () => import('@/views/usage/UsageView.vue'),
        meta: { title: '使用量统计', requiresAuth: true },
      },
      {
        path: 'members',
        name: 'members',
        component: () => import('@/views/member/MemberView.vue'),
        meta: { title: '成员与权限', requiresAuth: true },
      },
      {
        path: 'settings/:section?',
        name: 'settings',
        component: () => import('@/views/settings/SettingsView.vue'),
        meta: { title: '系统设置', requiresAuth: true },
      },
    ],
  },
  {
    path: '/:pathMatch(.*)*',
    name: 'not-found',
    component: () => import('@/views/NotFoundView.vue'),
    meta: { title: '页面不存在' },
  },
]

const router = createRouter({
  history: createWebHistory(),
  routes,
  scrollBehavior: () => ({ top: 0 }),
})

router.beforeEach((to) => {
  const auth = useAuthStore()
  document.title = to.meta.title
    ? `${String(to.meta.title)} · KnowFlow AI`
    : 'KnowFlow AI — 企业级 AI 智能知识库'

  if (to.meta.requiresAuth && !auth.isAuthenticated) {
    return {
      name: 'login',
      query: { redirect: to.fullPath === '/' ? '/dashboard' : to.fullPath },
    }
  }

  if (to.meta.guestOnly && auth.isAuthenticated) {
    return { name: 'dashboard' }
  }

  return true
})

export default router

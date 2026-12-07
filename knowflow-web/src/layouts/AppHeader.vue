<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { storeToRefs } from 'pinia'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  Bell,
  Check,
  ChevronDown,
  ChevronsUpDown,
  KeyRound,
  LogOut,
  Menu,
  PanelLeftClose,
  PanelLeftOpen,
  Search,
  Settings,
  ShieldCheck,
  Users,
} from 'lucide-vue-next'
import { USE_MOCK } from '@/config'
import { useAppStore } from '@/stores/app'
import { useAuthStore } from '@/stores/auth'
import { getErrorMessage } from '@/api/errors'
import { initials } from '@/utils/format'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const appStore = useAppStore()
const { sidebarCollapsed, mobileSidebarOpen, notifications, unreadCount } = storeToRefs(appStore)

const openMenu = ref<'tenant' | 'notifications' | 'user' | null>(null)
const searchKeyword = ref('')
const switchingTenant = ref('')

const avatarStyle = computed(() => ({
  background: auth.currentTenant?.avatarColor || '#0f172a',
}))
const userInitial = computed(() => auth.user?.avatar || initials(auth.user?.name || ''))

function toggleMenu(menu: 'tenant' | 'notifications' | 'user'): void {
  openMenu.value = openMenu.value === menu ? null : menu
}

function closeMenus(): void {
  openMenu.value = null
}

function handleDocumentClick(event: MouseEvent): void {
  const target = event.target as HTMLElement
  if (!target.closest('.popover-anchor')) closeMenus()
}

function handleEscape(event: KeyboardEvent): void {
  if (event.key === 'Escape') closeMenus()
}

function toggleSidebar(): void {
  if (window.innerWidth <= 960) {
    appStore.setMobileSidebar(!mobileSidebarOpen.value)
  } else {
    appStore.toggleSidebar()
  }
}

async function switchTenant(tenantId: string): Promise<void> {
  if (tenantId === auth.currentTenantId) {
    closeMenus()
    return
  }
  switchingTenant.value = tenantId
  try {
    const tenant = await auth.switchTenant(tenantId)
    await appStore.loadCounts()
    closeMenus()
    ElMessage.success(`已切换租户上下文：${tenant.name}`)
    if (route.name === 'knowledge-detail') {
      await router.push({ name: 'knowledge-list' })
    }
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '切换租户失败'))
  } finally {
    switchingTenant.value = ''
  }
}

function submitSearch(): void {
  const keyword = searchKeyword.value.trim()
  if (!keyword) return
  void router.push({ name: 'documents', query: { keyword, ts: Date.now() } })
  searchKeyword.value = ''
}

function markAllRead(): void {
  appStore.markAllRead()
  ElMessage.success('已将全部通知标记为已读')
}

function openNotification(to?: string): void {
  if (to) void router.push(to)
  closeMenus()
}

function goTo(name: string): void {
  closeMenus()
  void router.push({ name })
}

async function handleLogout(): Promise<void> {
  closeMenus()
  try {
    await ElMessageBox.confirm(
      '退出后当前登录态将被清除，需要重新验证企业身份。',
      '确认退出登录？',
      {
        confirmButtonText: '退出登录',
        cancelButtonText: '取消',
        type: 'warning',
      },
    )
  } catch {
    return
  }
  await auth.logout()
  ElMessage.success('已安全退出')
  await router.replace({ name: 'login' })
}

watch(
  () => route.fullPath,
  () => closeMenus(),
)

onMounted(() => {
  document.addEventListener('click', handleDocumentClick)
  document.addEventListener('keydown', handleEscape)
})

onBeforeUnmount(() => {
  document.removeEventListener('click', handleDocumentClick)
  document.removeEventListener('keydown', handleEscape)
})
</script>

<template>
  <header class="app-header">
    <div class="header-left">
      <button
        class="icon-btn"
        :title="mobileSidebarOpen ? '关闭菜单' : sidebarCollapsed ? '展开侧边栏' : '收起侧边栏'"
        @click="toggleSidebar"
      >
        <Menu v-if="mobileSidebarOpen" :size="17" />
        <PanelLeftOpen v-else-if="sidebarCollapsed" :size="17" />
        <PanelLeftClose v-else :size="17" />
      </button>

      <div class="popover-anchor" style="position: relative">
        <button class="tenant-switcher" @click.stop="toggleMenu('tenant')">
          <span class="tenant-avatar" :style="avatarStyle">
            {{ auth.currentTenant?.shortName || '星' }}
          </span>
          <span class="tenant-meta">
            <span class="tenant-name-line">
              <strong>{{ auth.currentTenant?.name || '当前租户' }}</strong>
              <span class="tenant-pill">tenant_id: {{ auth.currentTenantId }}</span>
            </span>
          </span>
          <ChevronsUpDown :size="13" style="color: var(--ink-400); flex: 0 0 auto" />
        </button>

        <transition name="fade">
          <div v-if="openMenu === 'tenant'" class="popover-panel wide" @click.stop>
            <div class="popover-head">
              <strong>切换企业租户</strong>
              <span class="mono" style="font-size: 9px; color: var(--brand-600)">JWT Context</span>
            </div>
            <button
              v-for="tenant in auth.tenants"
              :key="tenant.id"
              class="tenant-option"
              :class="{ active: tenant.id === auth.currentTenantId }"
              :disabled="Boolean(switchingTenant)"
              @click="switchTenant(tenant.id)"
            >
              <span class="tenant-option-main">
                <span class="tenant-avatar" :style="{ background: tenant.avatarColor }">
                  {{ tenant.shortName }}
                </span>
                <span style="min-width: 0">
                  <span class="tenant-option-name" style="display: block">{{ tenant.name }}</span>
                  <span class="tenant-option-id">{{ tenant.id }}</span>
                </span>
              </span>
              <Check
                v-if="tenant.id === auth.currentTenantId"
                :size="14"
                style="color: var(--brand-600); flex: 0 0 auto"
              />
            </button>
            <div class="tenant-list-note">
              切换租户后，知识库、文档、会话与统计均按新的 tenant_id 重新加载。前端声明仅用于展示，
              后端必须校验成员关系并强制隔离数据。
            </div>
          </div>
        </transition>
      </div>

      <div class="header-search">
        <Search :size="13" />
        <input
          v-model="searchKeyword"
          type="text"
          placeholder="在当前租户下搜索文档..."
          @keyup.enter="submitSearch"
        />
        <kbd>Enter</kbd>
      </div>
    </div>

    <div class="header-right">
      <span v-if="USE_MOCK" class="mock-pill" title="当前使用本地 Mock API，不调用真实模型或后端">
        <span class="dot" />
        Mock 演示数据
      </span>

      <button class="role-pill" title="前往成员与权限切换角色视角" @click="goTo('members')">
        <ShieldCheck :size="12" />
        视角：<strong>{{ auth.roleLabel }}</strong>
      </button>

      <div class="popover-anchor" style="position: relative">
        <button
          class="icon-btn"
          title="通知"
          @click.stop="toggleMenu('notifications')"
        >
          <Bell :size="17" />
          <span v-if="unreadCount" class="notification-dot" />
        </button>

        <transition name="fade">
          <div v-if="openMenu === 'notifications'" class="popover-panel wide" @click.stop>
            <div class="popover-head">
              <strong>流水线与系统通知 ({{ unreadCount }})</strong>
              <button @click="markAllRead">全部已读</button>
            </div>
            <button
              v-for="item in notifications"
              :key="item.id"
              class="notification-item"
              :class="{ unread: !item.read }"
              @click="openNotification(item.to)"
            >
              <div class="notification-title">{{ item.title }}</div>
              <div class="notification-desc">{{ item.description }}</div>
              <div class="notification-time">{{ item.time }}</div>
            </button>
            <div v-if="!notifications.length" class="empty-state" style="padding: 24px 10px">
              <div class="empty-title">暂无通知</div>
            </div>
          </div>
        </transition>
      </div>

      <div class="popover-anchor" style="position: relative">
        <button class="user-trigger" @click.stop="toggleMenu('user')">
          <span class="user-avatar">{{ userInitial }}</span>
          <span class="user-meta">
            <strong>{{ auth.user?.name || '企业用户' }}</strong>
            <span>{{ auth.roleLabel }} · {{ auth.currentTenantId }}</span>
          </span>
          <ChevronDown :size="13" style="color: var(--ink-400)" />
        </button>

        <transition name="fade">
          <div v-if="openMenu === 'user'" class="popover-panel" style="width: 230px" @click.stop>
            <div style="padding: 8px 9px; border-bottom: 1px solid var(--line-soft); margin-bottom: 5px">
              <div style="font-size: 11px; font-weight: 600; color: var(--ink-800)">
                {{ auth.user?.name }} ({{ auth.user?.id }})
              </div>
              <div style="font-size: 9px; color: var(--ink-400); margin-top: 3px; overflow: hidden; text-overflow: ellipsis">
                {{ auth.user?.email }}
              </div>
            </div>
            <button class="menu-item" @click="goTo('settings')">
              <Settings :size="13" style="color: var(--ink-400)" /> 模型与系统设置
            </button>
            <button class="menu-item" @click="goTo('members')">
              <Users :size="13" style="color: var(--ink-400)" /> 成员与权限视角
            </button>
            <button class="menu-item" @click="goTo('settings')">
              <KeyRound :size="13" style="color: var(--ink-400)" /> API Keys 与接入
            </button>
            <div class="menu-divider" />
            <button class="menu-item danger" @click="handleLogout">
              <LogOut :size="13" /> 退出登录
            </button>
          </div>
        </transition>
      </div>
    </div>
  </header>
</template>

<style scoped>
@media (max-width: 720px) {
  .header-search {
    display: none;
  }
}
</style>

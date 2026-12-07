<script setup lang="ts">
import { computed, type Component } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { storeToRefs } from 'pinia'
import {
  BarChart3,
  Bot,
  Database,
  FileText,
  LayoutDashboard,
  MessageSquareText,
  Settings,
  Shield,
  Sparkles,
  Users,
  X,
} from 'lucide-vue-next'
import { useAppStore } from '@/stores/app'
import { useAuthStore } from '@/stores/auth'

const route = useRoute()
const router = useRouter()
const appStore = useAppStore()
const auth = useAuthStore()
const { kbCount, docCount } = storeToRefs(appStore)

interface NavItem {
  name: string
  label: string
  icon: Component
  tag?: string
  count?: 'kb' | 'doc'
}

interface NavGroup {
  label: string
  items: NavItem[]
}

const groups: NavGroup[] = [
  {
    label: '核心工作台',
    items: [
      { name: 'dashboard', label: '工作台 Dashboard', icon: LayoutDashboard },
      { name: 'chat', label: 'AI 智能问答', icon: MessageSquareText, tag: 'RAG' },
    ],
  },
  {
    label: '知识与 AI 资产',
    items: [
      { name: 'knowledge-list', label: '知识库管理', icon: Database, count: 'kb' },
      { name: 'documents', label: '文档管理', icon: FileText, count: 'doc' },
      { name: 'applications', label: 'AI 应用管理', icon: Bot },
    ],
  },
  {
    label: '运营与系统治理',
    items: [
      { name: 'usage', label: '使用量统计', icon: BarChart3 },
      { name: 'members', label: '成员与权限', icon: Users },
      { name: 'settings', label: '系统设置', icon: Settings },
    ],
  },
]

const activeName = computed(() => {
  if (route.name === 'knowledge-detail') return 'knowledge-list'
  if (route.name === 'chat') return 'chat'
  return String(route.name || '')
})

function getCount(item: NavItem): number | null {
  if (item.count === 'kb') return kbCount.value
  if (item.count === 'doc') return docCount.value
  return null
}

function navigate(name: string): void {
  appStore.setMobileSidebar(false)
  if (name === 'chat') {
    void router.push({ name: 'chat' })
    return
  }
  void router.push({ name })
}
</script>

<template>
  <aside class="app-sidebar">
    <div class="sidebar-inner">
      <div class="brand-block">
        <div class="brand-link" @click="navigate('dashboard')">
          <div class="brand-mark">
            <Sparkles :size="16" />
          </div>
          <div class="brand-text-block">
            <div class="brand-name-row">
              <span class="brand-name">KnowFlow AI</span>
              <span class="brand-version">v1.0</span>
            </div>
            <div class="brand-sub">企业知识库 RAG 平台</div>
          </div>
        </div>
        <button class="icon-btn sidebar-close" title="关闭菜单" @click="appStore.setMobileSidebar(false)">
          <X :size="16" />
        </button>
      </div>

      <div class="sidebar-scroll">
        <div v-for="group in groups" :key="group.label" class="nav-group">
          <div class="nav-group-label">{{ group.label }}</div>
          <nav>
            <button
              v-for="item in group.items"
              :key="item.name"
              class="nav-item"
              :class="{ active: activeName === item.name }"
              :title="item.label"
              @click="navigate(item.name)"
            >
              <span class="nav-item-inner">
                <component :is="item.icon" :size="16" :stroke-width="1.8" />
                <span>{{ item.label }}</span>
              </span>
              <span v-if="item.tag" class="nav-tail tag">{{ item.tag }}</span>
              <span v-else-if="item.count" class="nav-tail">{{ getCount(item) }}</span>
            </button>
          </nav>
        </div>
      </div>

      <div class="sidebar-footer">
        <div class="tenant-isolation-card">
          <div class="tenant-isolation-head">
            <span>
              <Shield :size="11" style="color: var(--brand-600)" />
              租户数据隔离
            </span>
            <span class="badge badge-green" style="font-size: 8px; padding: 1px 4px">pgvector</span>
          </div>
          <div class="tenant-id-line" :title="auth.currentTenantId">
            tenant_id: {{ auth.currentTenantId }}
          </div>
          <div class="tenant-footer-row">
            <span>v1.0 研发预览版</span>
            <button @click="navigate('settings')">版本说明</button>
          </div>
        </div>
      </div>
    </div>
  </aside>
</template>

<style scoped>
.sidebar-close {
  display: none;
}

@media (max-width: 960px) {
  .sidebar-close {
    display: inline-flex;
  }
}
</style>

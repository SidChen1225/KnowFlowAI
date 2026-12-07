import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import { knowledgeApi } from '@/api/modules/knowledge'
import { documentApi } from '@/api/modules/document'

export interface AppNotification {
  id: string
  title: string
  description: string
  time: string
  tone: 'success' | 'danger' | 'info'
  read: boolean
  to?: string
}

const seedNotifications: AppNotification[] = [
  {
    id: 'n-1',
    title: '7 阶段向量入库流水线完成',
    description: '《产品质量异常管理规范.pdf》已完成第 7 步，置为 searchable=true',
    time: '6 分钟前',
    tone: 'success',
    read: false,
    to: '/documents',
  },
  {
    id: 'n-2',
    title: '文档解析阶段失败告警',
    description: '《2025供应链加密合同扫描件.pdf》在第 3 步解析失败（ERR_PDF_ENCRYPTED）',
    time: '25 分钟前',
    tone: 'danger',
    read: false,
    to: '/documents',
  },
  {
    id: 'n-3',
    title: 'Embedding 调用超时告警',
    description: '《产线设备点检规程V2.docx》在第 5 步超时，支持断点重试',
    time: '1 小时前',
    tone: 'info',
    read: false,
    to: '/documents',
  },
]

export const useAppStore = defineStore('app', () => {
  const sidebarCollapsed = ref(false)
  const mobileSidebarOpen = ref(false)
  const notifications = ref<AppNotification[]>([...seedNotifications])
  const kbCount = ref(0)
  const docCount = ref(0)
  const countsLoading = ref(false)

  const unreadCount = computed(() => notifications.value.filter((item) => !item.read).length)

  function toggleSidebar(): void {
    sidebarCollapsed.value = !sidebarCollapsed.value
  }

  function setMobileSidebar(open: boolean): void {
    mobileSidebarOpen.value = open
  }

  function markAllRead(): void {
    notifications.value = notifications.value.map((item) => ({ ...item, read: true }))
  }

  function markRead(id: string): void {
    notifications.value = notifications.value.map((item) =>
      item.id === id ? { ...item, read: true } : item,
    )
  }

  async function loadCounts(): Promise<void> {
    countsLoading.value = true
    try {
      const [kbs, docs] = await Promise.all([
        knowledgeApi.list({ pageSize: 200 }),
        documentApi.list({ pageSize: 200 }),
      ])
      kbCount.value = kbs.total
      docCount.value = docs.total
    } catch {
      // 侧边栏计数失败不阻断主内容，保留上一次数据
    } finally {
      countsLoading.value = false
    }
  }

  return {
    sidebarCollapsed,
    mobileSidebarOpen,
    notifications,
    unreadCount,
    kbCount,
    docCount,
    countsLoading,
    toggleSidebar,
    setMobileSidebar,
    markAllRead,
    markRead,
    loadCounts,
  }
})

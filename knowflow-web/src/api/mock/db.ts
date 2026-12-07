import type {
  AiApplication,
  ApiKey,
  Conversation,
  DocumentFile,
  KnowledgeBase,
  ModelSettings,
  NotificationSettings,
  Tenant,
  TenantMember,
  User,
} from '@/types'
import {
  seedApiKeys,
  seedApplications,
  seedConversations,
  seedDocuments,
  seedKnowledgeBases,
  seedMembers,
  seedModelSettings,
  seedTenants,
  seedUsers,
} from './data'

export interface MockDatabase {
  tenants: Tenant[]
  users: User[]
  credentials: Record<string, string>
  knowledgeBases: KnowledgeBase[]
  documents: DocumentFile[]
  conversations: Conversation[]
  applications: AiApplication[]
  members: TenantMember[]
  modelSettings: ModelSettings
  apiKeys: ApiKey[]
  notificationSettings: NotificationSettings
  pipelineTimers: Map<string, ReturnType<typeof setInterval>>
}

function clone<T>(value: T): T {
  return JSON.parse(JSON.stringify(value)) as T
}

function createDatabase(): MockDatabase {
  return {
    tenants: clone(seedTenants),
    users: clone(seedUsers),
    credentials: {
      'lin.chen@starlight-tech.cn': 'Knowflow2026',
      'mingyuan.gu@yunfan-data.com': 'Knowflow2026',
    },
    knowledgeBases: clone(seedKnowledgeBases),
    documents: clone(seedDocuments),
    conversations: clone(seedConversations),
    applications: clone(seedApplications),
    members: clone(seedMembers),
    modelSettings: clone(seedModelSettings),
    apiKeys: clone(seedApiKeys),
    notificationSettings: {
      pipelineFailure: true,
      securityAlert: true,
      weeklyDigest: false,
      productUpdate: true,
    },
    pipelineTimers: new Map(),
  }
}

const MOCK_DB_KEY = 'knowflow_mock_db_v1'

export const db: MockDatabase = createDatabase()

interface PersistedMockDatabase {
  version: number
  tenants: Tenant[]
  users: User[]
  credentials: Record<string, string>
  knowledgeBases: KnowledgeBase[]
  documents: DocumentFile[]
  conversations: Conversation[]
  applications: AiApplication[]
  members: TenantMember[]
  modelSettings: ModelSettings
  apiKeys: ApiKey[]
  notificationSettings: NotificationSettings
}

function hydrateMockDatabase(): void {
  try {
    const raw = localStorage.getItem(MOCK_DB_KEY)
    if (!raw) return
    const saved = JSON.parse(raw) as Partial<PersistedMockDatabase>
    if (saved.version !== 1) return
    if (Array.isArray(saved.tenants) && saved.tenants.length) {
      db.tenants.splice(0, db.tenants.length, ...saved.tenants)
    }
    if (Array.isArray(saved.users) && saved.users.length) {
      db.users.splice(0, db.users.length, ...saved.users)
    }
    if (saved.credentials && typeof saved.credentials === 'object') {
      db.credentials = saved.credentials
    }
    if (Array.isArray(saved.knowledgeBases)) {
      db.knowledgeBases.splice(0, db.knowledgeBases.length, ...saved.knowledgeBases)
    }
    if (Array.isArray(saved.documents)) {
      db.documents.splice(0, db.documents.length, ...saved.documents)
    }
    if (Array.isArray(saved.conversations)) {
      db.conversations.splice(0, db.conversations.length, ...saved.conversations)
    }
    if (Array.isArray(saved.applications)) {
      db.applications.splice(0, db.applications.length, ...saved.applications)
    }
    if (Array.isArray(saved.members)) {
      db.members.splice(0, db.members.length, ...saved.members)
    }
    if (saved.modelSettings) db.modelSettings = saved.modelSettings
    if (Array.isArray(saved.apiKeys)) {
      db.apiKeys.splice(0, db.apiKeys.length, ...saved.apiKeys)
    }
    if (saved.notificationSettings) {
      db.notificationSettings = saved.notificationSettings
    }
  } catch {
    // 本地 Mock 快照损坏时回退到种子数据
  }
}

export function persistMockDatabase(): void {
  try {
    const snapshot: PersistedMockDatabase = {
      version: 1,
      tenants: db.tenants,
      users: db.users,
      credentials: db.credentials,
      knowledgeBases: db.knowledgeBases,
      documents: db.documents,
      conversations: db.conversations,
      applications: db.applications,
      members: db.members,
      modelSettings: db.modelSettings,
      apiKeys: db.apiKeys,
      notificationSettings: db.notificationSettings,
    }
    localStorage.setItem(MOCK_DB_KEY, JSON.stringify(snapshot))
  } catch {
    // 存储空间不足时继续当前会话，仅失去刷新后的 Mock 状态
  }
}

hydrateMockDatabase()

export function resetMockDatabase(): void {
  db.pipelineTimers.forEach((timer) => clearInterval(timer))
  localStorage.removeItem(MOCK_DB_KEY)
  const fresh = createDatabase()
  db.tenants.splice(0, db.tenants.length, ...fresh.tenants)
  db.users.splice(0, db.users.length, ...fresh.users)
  db.knowledgeBases.splice(0, db.knowledgeBases.length, ...fresh.knowledgeBases)
  db.documents.splice(0, db.documents.length, ...fresh.documents)
  db.conversations.splice(0, db.conversations.length, ...fresh.conversations)
  db.applications.splice(0, db.applications.length, ...fresh.applications)
  db.members.splice(0, db.members.length, ...fresh.members)
  db.apiKeys.splice(0, db.apiKeys.length, ...fresh.apiKeys)
  db.credentials = fresh.credentials
  db.modelSettings = fresh.modelSettings
  db.notificationSettings = fresh.notificationSettings
  db.pipelineTimers.clear()
}

export function uid(prefix: string): string {
  return `${prefix}-${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 6)}`
}

export function nowString(date = new Date()): string {
  const pad = (value: number) => String(value).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}`
}

export function todayString(date = new Date()): string {
  return nowString(date).split(' ')[0]
}

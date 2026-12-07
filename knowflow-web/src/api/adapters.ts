import { ROLE_MAP } from '@/constants'
import type {
  AiApplication,
  ApiKey,
  AuthSession,
  Citation,
  Conversation,
  ConversationSummary,
  CreatedApiKey,
  DashboardStats,
  DocumentFile,
  EmbeddingModelOption,
  KnowledgeBase,
  KnowledgePermission,
  KnowledgeStatus,
  ModelSettings,
  PageResult,
  PipelineState,
  RoleCode,
  Tenant,
  TenantMember,
  UsageStats,
  User,
} from '@/types'

type Raw = Record<string, any>

function date(value: unknown): string {
  return value ? String(value) : ''
}

function num(value: unknown, fallback = 0): number {
  return typeof value === 'number' && Number.isFinite(value) ? value : fallback
}

function bool(value: unknown): boolean {
  return value === true
}

function str(value: unknown, fallback = ''): string {
  return value === null || value === undefined ? fallback : String(value)
}

export function roleCode(value: unknown): RoleCode {
  const role = String(value || '').toUpperCase()
  if (role === 'OWNER') return 'OWNER'
  if (role === 'KNOWLEDGE_MANAGER') return 'KNOWLEDGE_MANAGER'
  if (role === 'MEMBER') return 'MEMBER'
  return 'ADMIN'
}

function roleName(code: RoleCode): string {
  return ROLE_MAP[code]?.nameZh || code
}

export function tenantFromWorkspace(raw: Raw): Tenant {
  const plan = String(raw.plan || 'TEAM')
  const shortName = str(raw.name).slice(0, 2) || 'KF'
  return {
    id: str(raw.id),
    name: str(raw.name),
    roleCode: roleCode(raw.role),
    shortName,
    avatarColor: '#4f46e5',
    industry: '',
    domain: str(raw.slug),
    plan: plan === 'ENTERPRISE' || plan === 'PRIVATE' ? plan : 'TEAM',
    planName:
      plan === 'ENTERPRISE' ? 'Enterprise' : plan === 'PRIVATE' ? 'Private' : 'Team',
    memberCount: 0,
    createdAt: '',
  }
}

export function userFromMe(raw: Raw, currentTenantId: string): User {
  const info = (raw.userInfo || raw) as Raw
  const role = roleCode(raw.currentRole || (raw.currentWorkspace as Raw)?.role)
  return {
    id: str(info.id),
    name: str(info.displayName || info.username),
    email: str(info.email),
    avatar: str(info.displayName || info.username || '?').slice(0, 1).toUpperCase(),
    department: '',
    roleCode: role,
    roleName: roleName(role),
    tenantId: currentTenantId,
    status: String(info.status || 'ACTIVE') === 'ACTIVE' ? 'active' : 'disabled',
  }
}

export function authSession(raw: Raw): AuthSession {
  const workspaces = Array.isArray(raw.workspaces) ? raw.workspaces : []
  const tenants = workspaces.map((item: Raw) => tenantFromWorkspace(item))
  const current = workspaces[0] as Raw | undefined
  const currentTenantId = str(current?.id)
  const role = roleCode(current?.role)
  const info = (raw.userInfo || {}) as Raw
  const user: User = {
    id: str(info.id),
    name: str(info.displayName || info.username),
    email: str(info.email),
    avatar: str(info.displayName || info.username || '?').slice(0, 1).toUpperCase(),
    department: '',
    roleCode: role,
    roleName: roleName(role),
    tenantId: currentTenantId,
    status: String(info.status || 'ACTIVE') === 'ACTIVE' ? 'active' : 'disabled',
  }
  return {
    accessToken: str(raw.accessToken),
    refreshToken: str(raw.refreshToken),
    expiresIn: num(raw.expiresIn),
    user,
    tenants,
    currentTenantId,
    tokenType: 'Bearer',
  }
}

export function memberFromRaw(raw: Raw): TenantMember {
  const code = roleCode(raw.role)
  return {
    id: str(raw.id),
    tenantId: '',
    userId: str(raw.userId),
    name: str(raw.displayName || raw.username),
    email: str(raw.email),
    avatar: str(raw.displayName || raw.username || '?').slice(0, 1).toUpperCase(),
    department: '',
    departmentId: str(raw.departmentId),
    roleCode: code,
    roleName: roleName(code),
    joinedAt: date(raw.joinedAt),
    lastActiveAt: date(raw.joinedAt),
    status: String(raw.status || 'ACTIVE') === 'ACTIVE' ? 'active' : 'disabled',
  }
}

export function pageResult<T, R>(
  raw: Raw,
  mapper: (item: Raw) => R,
  fallbackPage = 1,
  fallbackSize = 10,
): PageResult<R> {
  const records = Array.isArray(raw?.records) ? raw.records : []
  return {
    list: records.map((item: Raw) => mapper(item)),
    total: num(raw?.total, records.length),
    page: num(raw?.page, fallbackPage),
    pageSize: num(raw?.size, fallbackSize),
  }
}

export function knowledgeFromRaw(raw: Raw): KnowledgeBase {
  const permission = (String(raw.visibility || 'ALL') as KnowledgePermission)
  const status: KnowledgeStatus = String(raw.status || 'READY') === 'READY'
    ? 'READY'
    : 'BUILDING'
  return {
    id: str(raw.id),
    tenantId: '',
    name: str(raw.name),
    description: str(raw.description),
    docCount: num(raw.documentCount),
    searchableDocCount: num(raw.documentCount),
    chunkCount: num(raw.chunkCount),
    updatedAt: date(raw.updatedAt),
    createdAt: date(raw.createdAt),
    creator: '',
    status,
    permission,
    permissionLabel:
      permission === 'ALL' ? '全员可见' : permission === 'DEPARTMENT' ? '部门可见' : '仅管理员',
    embeddingModel: str(raw.embeddingModel),
    vectorDim: num(raw.embeddingDimension, 768),
    pgVectorColumn: 'embedding',
    chunkSize: num(raw.chunkSize, 512),
    chunkOverlap: num(raw.chunkOverlap, 64),
    departmentIds: Array.isArray(raw.departmentIds)
      ? raw.departmentIds.map((id) => String(id))
      : [],
    logs: [],
  }
}

export function embeddingFromRaw(raw: Raw): EmbeddingModelOption {
  return {
    id: str(raw.id),
    name: str(raw.name),
    provider: str(raw.provider),
    dimension: num(raw.dimension),
    description: '',
    recommended: bool(raw.recommended),
  }
}

function documentState(status: string): PipelineState {
  if (status === 'COMPLETED') return 'completed'
  if (status === 'FAILED') return 'failed'
  if (status === 'PENDING') return 'queued'
  return 'running'
}

export function documentFromRaw(raw: Raw): DocumentFile {
  const status = String(raw.status || 'PENDING')
  const stageStep = num(raw.stageStep, 1)
  const size = num(raw.fileSize)
  return {
    id: str(raw.id),
    tenantId: '',
    kbId: str(raw.knowledgeBaseId),
    kbName: str(raw.knowledgeBaseName),
    name: str(raw.fileName),
    type: (String(raw.fileExt || 'TXT').toUpperCase() as DocumentFile['type']),
    size: formatBytes(size),
    sizeBytes: size,
    chunks: num(raw.chunkCount),
    uploader: '',
    uploadedAt: date(raw.createdAt),
    stageStep,
    stageState: documentState(status),
    searchable: status === 'COMPLETED',
    errorInfo:
      status === 'FAILED'
        ? {
            failedStep: stageStep,
            failedStageName: String(raw.currentStage || '处理失败'),
            code: str(raw.errorCode, 'PIPELINE_FAILED'),
            message: str(raw.errorMessage, '文档处理失败'),
            timestamp: date(raw.updatedAt),
            retryable: true,
          }
        : null,
    samplePage: 1,
    keywords: [],
    sampleExcerpt: '',
    progress: num(raw.progress),
  }
}

export function documentStatus(raw: Raw) {
  const status = String(raw.status || 'PENDING')
  const stageStep = num(raw.stageStep, 1)
  return {
    id: str(raw.id),
    stageStep,
    stageState: documentState(status),
    searchable: status === 'COMPLETED',
    chunks: num(raw.chunkCount),
    errorInfo:
      status === 'FAILED'
        ? {
            failedStep: stageStep,
            failedStageName: String(raw.currentStage || '处理失败'),
            code: str(raw.errorCode, 'PIPELINE_FAILED'),
            message: str(raw.errorMessage, '文档处理失败'),
            timestamp: '',
            retryable: true,
          }
        : null,
  }
}

function formatBytes(value: number): string {
  if (!value) return '0 B'
  if (value < 1024) return `${value} B`
  if (value < 1024 * 1024) return `${(value / 1024).toFixed(1)} KB`
  return `${(value / 1024 / 1024).toFixed(1)} MB`
}

function citationFromRaw(raw: Raw, index: number): Citation {
  return {
    id: `${str(raw.docId, 'doc')}-${index}`,
    index: num(raw.index, index),
    knowledgeBaseId:
      raw.knowledgeBaseId === undefined || raw.knowledgeBaseId === null
        ? undefined
        : str(raw.knowledgeBaseId),
    docId: str(raw.docId),
    docName: str(raw.docName),
    kbName: str(raw.kbName),
    page: str(raw.page),
    vectorScore: str(raw.vectorScore),
    rerankScore: str(raw.rerankScore),
    snippet: str(raw.snippet),
  }
}

export function conversationFromRaw(raw: Raw): ConversationSummary {
  return {
    id: str(raw.id),
    tenantId: '',
    title: str(raw.title, '新会话'),
    messageCount: num(raw.messageCount),
    updatedAt: date(raw.updatedAt || raw.lastMessageAt || raw.createdAt),
    group: '最近',
  }
}

export function conversationDetailFromRaw(raw: Raw): Conversation {
  const summary = conversationFromRaw(raw)
  const messages = Array.isArray(raw.messages) ? raw.messages : []
  return {
    ...summary,
    messages: messages.map((item: Raw) => ({
      id: str(item.id),
      role: String(item.role).toLowerCase() === 'user' ? 'user' : 'assistant',
      content: str(item.content),
      time: date(item.createdAt).slice(11, 16),
      createdAt: date(item.createdAt),
      citations: Array.isArray(item.citations)
        ? item.citations.map((c: Raw, i: number) => citationFromRaw(c, i + 1))
        : undefined,
      error: String(item.status) === 'FAILED',
    })),
  }
}

export function applicationFromRaw(raw: Raw): AiApplication {
  return {
    id: str(raw.id),
    tenantId: '',
    name: str(raw.name),
    type: String(raw.type || 'KNOWLEDGE_QA') as AiApplication['type'],
    typeLabel: applicationTypeLabel(String(raw.type || 'KNOWLEDGE_QA')),
    description: str(raw.description),
    boundKbIds: Array.isArray(raw.knowledgeBaseIds)
      ? raw.knowledgeBaseIds.map((id: unknown) => str(id))
      : [],
    boundKbNames: Array.isArray(raw.knowledgeBaseNames)
      ? raw.knowledgeBaseNames.map((name: unknown) => str(name))
      : [],
    createdAt: date(raw.createdAt),
    updatedAt: date(raw.updatedAt),
    published: bool(raw.published),
    llm: str(raw.llmModel, 'default'),
    rerank: str(raw.rerankModel, 'default'),
    calls: 0,
    monthlyCalls: 0,
    iconColor: '#4f46e5',
  }
}

function applicationTypeLabel(type: string): string {
  return {
    KNOWLEDGE_QA: '企业知识库问答',
    POLICY_ASSISTANT: '企业制度助手',
    CUSTOMER_SUPPORT: '内部客服助手',
    CUSTOM: '自定义应用',
  }[type] || type
}

export function usageFromRaw(raw: Raw): UsageStats {
  return {
    range: String(raw.range || '7d') as UsageStats['range'],
    periodLabel: str(raw.periodLabel),
    kpis: Array.isArray(raw.kpis) ? raw.kpis : [],
    trend: Array.isArray(raw.trend) ? raw.trend : [],
    modelDistribution: Array.isArray(raw.modelDistribution)
      ? raw.modelDistribution
      : [],
    kbRanking: Array.isArray(raw.kbRanking) ? raw.kbRanking : [],
    memberRanking: Array.isArray(raw.memberRanking) ? raw.memberRanking : [],
    quota: raw.quota || {
      tokensUsed: 0,
      tokensLimit: 0,
      storageUsed: '—',
      storageLimit: '—',
      resetAt: '',
    },
  }
}

export function modelSettingsFromRaw(raw: Raw): ModelSettings {
  return {
    llmModel: str(raw.llmModel),
    llmEndpoint: str(raw.llmEndpoint),
    llmTemperature: num(raw.llmTemperature, 0.2),
    llmMaxTokens: num(raw.llmMaxTokens, 1024),
    llmOptions: Array.isArray(raw.llmOptions)
      ? raw.llmOptions.map((item: Raw) => ({
          id: str(item.id),
          name: str(item.name),
          provider: str(item.provider),
          contextWindow: str(item.contextWindow, '—'),
          description: str(item.description),
        }))
      : [],
    rerankEnabled: bool(raw.rerankEnabled),
    rerankModel: str(raw.rerankModel),
    rerankScoreThreshold: num(raw.rerankScoreThreshold),
    rerankOptions: Array.isArray(raw.rerankOptions)
      ? raw.rerankOptions.map((item: Raw) => ({
          id: str(item.id),
          name: str(item.name),
          provider: str(item.provider),
          description: str(item.description),
        }))
      : [],
    embeddingOptions: Array.isArray(raw.embeddingOptions)
      ? raw.embeddingOptions.map((item: Raw) => ({
          id: str(item.id),
          name: str(item.name),
          provider: str(item.provider),
          dimension: num(item.dimension, 768),
          description: str(item.description),
          recommended: bool(item.recommended),
        }))
      : [],
    topK: num(raw.topK, 5),
    chunkSize: num(raw.chunkSize, 512),
    chunkOverlap: num(raw.chunkOverlap, 64),
    updatedAt: str(raw.updatedAt),
  }
}

export function apiKeyFromRaw(raw: Raw): ApiKey {
  return {
    id: str(raw.id),
    tenantId: '',
    name: str(raw.name),
    prefix: str(raw.prefix),
    maskedSecret: str(raw.maskedSecret),
    scopes: Array.isArray(raw.scopes)
      ? raw.scopes.map((scope: unknown) => str(scope))
      : [],
    callCount: num(raw.callCount),
    createdAt: date(raw.createdAt),
    lastUsedAt: date(raw.lastUsedAt),
    expiresAt: date(raw.expiresAt),
    status:
      String(raw.status) === 'REVOKED'
        ? 'REVOKED'
        : String(raw.status) === 'EXPIRED'
          ? 'EXPIRED'
          : 'ACTIVE',
  }
}

export function createdApiKeyFromRaw(raw: Raw): CreatedApiKey {
  return {
    ...apiKeyFromRaw(raw),
    tenantId: '',
    maskedSecret: str(raw.prefix) + '••••••••',
    scopes: Array.isArray(raw.scopes)
      ? raw.scopes.map((scope: unknown) => str(scope))
      : [],
    callCount: 0,
    lastUsedAt: '',
    expiresAt: date(raw.expiresAt),
    status: 'ACTIVE',
    secret: str(raw.secret),
  }
}

export function dashboardFromRaw(raw: Raw): DashboardStats {
  return {
    knowledgeBaseCount: num(raw.knowledgeBaseCount),
    tenantKnowledgeBaseCount: num(raw.tenantKnowledgeBaseCount),
    documentCount: num(raw.documentCount),
    searchableDocumentCount: num(raw.searchableDocumentCount),
    runningDocumentCount: num(raw.runningDocumentCount),
    failedDocumentCount: num(raw.failedDocumentCount),
    conversationCount: num(raw.conversationCount),
    queryCount: num(raw.queryCount),
    chunkCount: num(raw.chunkCount),
    activeLlmModel: str(raw.activeLlmModel),
    rerankEnabled: bool(raw.rerankEnabled),
    activeRerankModel: str(raw.activeRerankModel),
    trend: Array.isArray(raw.trend) ? raw.trend : [],
    recentKnowledgeBases: Array.isArray(raw.recentKnowledgeBases)
      ? raw.recentKnowledgeBases.map((item: Raw) => ({
          ...knowledgeFromRaw(item),
          docCount: num(item.documentCount),
          searchableDocCount: num(item.documentCount),
          chunkCount: num(item.chunkCount),
        }))
      : [],
    recentDocuments: Array.isArray(raw.recentDocuments)
      ? raw.recentDocuments.map((item: Raw) =>
          documentFromRaw({
            ...item,
            knowledgeBaseId: item.knowledgeBaseId,
            fileName: item.name,
            fileExt: item.type,
            fileSize: 0,
            chunkCount: item.chunks,
            createdAt: item.uploadedAt,
            status: item.status,
          }),
        )
      : [],
    recentConversations: Array.isArray(raw.recentConversations)
      ? raw.recentConversations.map((item: Raw) => conversationFromRaw(item))
      : [],
  }
}

/**
 * KnowFlow AI 领域模型
 * 所有接口 DTO 集中在此，页面与 API 层共享，避免在组件内重复声明。
 */

export type ID = string

/* -------------------------------------------------------------------------- */
/* 通用                                                                        */
/* -------------------------------------------------------------------------- */

export interface PageQuery {
  page?: number
  pageSize?: number
}

export interface PageResult<T> {
  list: T[]
  total: number
  page: number
  pageSize: number
}

/** Spring Boot 统一响应体；Axios 响应拦截器会解包 data */
export interface ApiEnvelope<T> {
  code: number
  message: string
  data: T
  requestId?: string
}

/* -------------------------------------------------------------------------- */
/* 租户 / 认证 / 成员                                                          */
/* -------------------------------------------------------------------------- */

export type RoleCode = 'OWNER' | 'ADMIN' | 'KNOWLEDGE_MANAGER' | 'MEMBER'

export interface Role {
  code: RoleCode
  name: string
  nameZh: string
  shortName: string
  description: string
  permissions: string[]
  color: 'brand' | 'indigo' | 'slate'
}

export interface Tenant {
  id: ID
  name: string
  roleCode?: RoleCode
  shortName: string
  avatarColor: string
  industry: string
  domain: string
  plan: 'TEAM' | 'ENTERPRISE' | 'PRIVATE'
  planName: string
  memberCount: number
  createdAt: string
}

export interface User {
  id: ID
  name: string
  email: string
  avatar: string
  department: string
  roleCode: RoleCode
  roleName: string
  tenantId: ID
  status: 'active' | 'disabled'
}

export interface LoginPayload {
  email: string
  password: string
  remember: boolean
}

export interface RegisterPayload {
  companyName: string
  adminName: string
  email: string
  password: string
  industry?: string
}

export interface AuthSession {
  accessToken: string
  refreshToken: string
  expiresIn: number
  user: User
  tenants: Tenant[]
  currentTenantId: ID
  tokenType: 'Bearer'
}

export interface TenantMember {
  id: ID
  tenantId: ID
  userId: string
  name: string
  email: string
  avatar: string
  department: string
  departmentId: string
  roleCode: RoleCode
  roleName: string
  joinedAt: string
  lastActiveAt: string
  status: 'active' | 'disabled'
}

export interface InviteMemberPayload {
  name: string
  email: string
  department: string
  roleCode: RoleCode
}

/* -------------------------------------------------------------------------- */
/* 知识库                                                                      */
/* -------------------------------------------------------------------------- */

export type KnowledgePermission = 'ALL' | 'DEPARTMENT' | 'ADMIN'
export type KnowledgeStatus = 'READY' | 'BUILDING'

export interface KbLog {
  id: string
  time: string
  text: string
  type: 'success' | 'processing' | 'info' | 'warning'
}

export interface KnowledgeBase {
  id: ID
  tenantId: ID
  name: string
  description: string
  docCount: number
  searchableDocCount: number
  chunkCount: number
  updatedAt: string
  createdAt: string
  creator: string
  status: KnowledgeStatus
  permission: KnowledgePermission
  permissionLabel: string
  embeddingModel: string
  vectorDim: number
  pgVectorColumn: string
  chunkSize: number
  chunkOverlap: number
  departmentIds: string[]
  departmentScope?: string
  logs: KbLog[]
}

export interface Department {
  id: string
  parentId: string
  name: string
  sortOrder: number
  status: 'ACTIVE' | 'DISABLED'
}

export interface KnowledgeListQuery extends PageQuery {
  keyword?: string
  sortBy?: 'updatedAt' | 'createdAt'
}

export interface KnowledgePayload {
  name: string
  description: string
  permission: KnowledgePermission
  embeddingModel?: string
  vectorDim?: number
  chunkSize?: number
  chunkOverlap?: number
  departmentIds?: string[]
}

export interface EmbeddingModelOption {
  id: string
  name: string
  provider: string
  dimension: number
  description: string
  recommended?: boolean
}

export interface DashboardStats {
  knowledgeBaseCount: number
  tenantKnowledgeBaseCount: number
  documentCount: number
  searchableDocumentCount: number
  runningDocumentCount: number
  failedDocumentCount: number
  conversationCount: number
  queryCount: number
  chunkCount: number
  activeLlmModel: string
  rerankEnabled: boolean
  activeRerankModel: string
  trend: UsageTrendPoint[]
  recentKnowledgeBases: KnowledgeBase[]
  recentDocuments: DocumentFile[]
  recentConversations: ConversationSummary[]
}

/* -------------------------------------------------------------------------- */
/* 文档 / 七阶段流水线                                                         */
/* -------------------------------------------------------------------------- */

export type DocumentType = 'PDF' | 'DOCX' | 'DOC' | 'TXT'
export type PipelineState = 'completed' | 'running' | 'failed' | 'queued'
export type PipelineStageKey =
  | 'uploaded'
  | 'saved'
  | 'parsed'
  | 'chunked'
  | 'embedded'
  | 'indexed'
  | 'completed'

export interface PipelineStage {
  step: number
  key: PipelineStageKey
  label: string
  description: string
}

export interface DocumentErrorInfo {
  failedStep: number
  failedStageName: string
  code: string
  message: string
  timestamp: string
  retryable: boolean
}

export interface DocumentFile {
  id: ID
  tenantId: ID
  kbId: ID
  kbName: string
  name: string
  type: DocumentType
  size: string
  sizeBytes: number
  chunks: number
  uploader: string
  uploadedAt: string
  stageStep: number
  stageState: PipelineState
  searchable: boolean
  errorInfo: DocumentErrorInfo | null
  samplePage: number
  keywords: string[]
  sampleExcerpt: string
  progress?: number
}

export interface DocumentListQuery extends PageQuery {
  keyword?: string
  kbId?: string
  stageState?: PipelineState | 'ALL'
  type?: DocumentType | 'ALL'
}

export interface UploadDocumentPayload {
  kbId: string
  file: File
  simulateFailure?: boolean
  onProgress?: (percent: number) => void
}

export interface UploadDocumentResult {
  document: DocumentFile
  message: string
}

/* -------------------------------------------------------------------------- */
/* AI 问答 / SSE                                                              */
/* -------------------------------------------------------------------------- */

export interface Citation {
  id: string
  index: number
  knowledgeBaseId?: string
  docId: string
  docName: string
  kbName: string
  page: string
  vectorScore: string
  rerankScore: string
  snippet: string
}

export interface PipelineTrace {
  tenantId: string
  queryCleaned: string
  embeddingModel: string
  embeddingLatency: string
  sqlFilter: string
  recalledRawCount: number
  aclFilteredCount: number
  rerankEnabled: boolean
  rerankModel: string
  rerankScoreShift: string
  llmModel: string
  totalLatency: string
  assembledPrompt: string
}

export interface ChatMessage {
  id: string
  role: 'user' | 'assistant'
  content: string
  time: string
  createdAt: string
  citations?: Citation[]
  pipelineTrace?: PipelineTrace
  traceExpanded?: boolean
  feedback?: 'up' | 'down' | null
  streaming?: boolean
  isMock?: boolean
  error?: boolean
}

export interface ConversationSummary {
  id: ID
  tenantId: ID
  title: string
  messageCount: number
  updatedAt: string
  group: string
}

export interface Conversation extends ConversationSummary {
  messages: ChatMessage[]
}

export interface ChatRequest {
  conversationId?: string
  applicationId?: string
  question: string
  kbIds: string[]
  rerankEnabled: boolean
}

export type ChatStreamEvent =
  | { type: 'meta'; data: { conversationId: string; messageId: string; pipelineTrace: PipelineTrace } }
  | { type: 'token'; data: { content: string } }
  | { type: 'citations'; data: Citation[] }
  | { type: 'done'; data: { messageId: string; isMock?: boolean } }
  | { type: 'error'; data: { code: string; message: string } }

export interface ChatStreamHandlers {
  onEvent: (event: ChatStreamEvent) => void
  signal?: AbortSignal
}

/* -------------------------------------------------------------------------- */
/* AI 应用                                                                     */
/* -------------------------------------------------------------------------- */

export type ApplicationType = 'KNOWLEDGE_QA' | 'POLICY_ASSISTANT' | 'CUSTOMER_SUPPORT' | 'CUSTOM'

export interface AiApplication {
  id: ID
  tenantId: ID
  name: string
  type: ApplicationType
  typeLabel: string
  description: string
  boundKbIds: string[]
  boundKbNames: string[]
  createdAt: string
  updatedAt: string
  published: boolean
  llm: string
  rerank: string
  calls: number
  monthlyCalls: number
  iconColor: string
}

export interface ApplicationPayload {
  name: string
  type: ApplicationType
  description: string
  boundKbIds: string[]
  llm: string
  rerank: string
  published: boolean
}

/* -------------------------------------------------------------------------- */
/* 用量统计                                                                    */
/* -------------------------------------------------------------------------- */

export type UsageRange = '7d' | '30d' | 'month' | 'quarter'

export interface UsageTrendPoint {
  date: string
  label: string
  calls: number
  inputTokens: number
  outputTokens: number
}

export interface UsageKpi {
  key: string
  label: string
  value: string
  suffix?: string
  hint: string
  tone: 'brand' | 'emerald' | 'amber' | 'indigo'
}

export interface ModelUsage {
  model: string
  provider: string
  calls: number
  tokens: number
  percentage: number
  color: string
}

export interface KbUsage {
  kbId: string
  name: string
  calls: number
  percentage: number
}

export interface MemberUsage {
  memberId: string
  name: string
  department: string
  avatar: string
  calls: number
  tokens: string
}

export interface UsageStats {
  range: UsageRange
  periodLabel: string
  kpis: UsageKpi[]
  trend: UsageTrendPoint[]
  modelDistribution: ModelUsage[]
  kbRanking: KbUsage[]
  memberRanking: MemberUsage[]
  quota: {
    tokensUsed: number
    tokensLimit: number
    storageUsed: string
    storageLimit: string
    resetAt: string
  }
}

/* -------------------------------------------------------------------------- */
/* 系统设置                                                                    */
/* -------------------------------------------------------------------------- */

export interface LlmModelOption {
  id: string
  name: string
  provider: string
  contextWindow: string
  description: string
}

export interface RerankModelOption {
  id: string
  name: string
  provider: string
  description: string
}

export interface ModelSettings {
  llmModel: string
  llmEndpoint: string
  llmTemperature: number
  llmMaxTokens: number
  llmOptions: LlmModelOption[]
  rerankEnabled: boolean
  rerankModel: string
  rerankScoreThreshold: number
  rerankOptions: RerankModelOption[]
  embeddingOptions: EmbeddingModelOption[]
  topK: number
  chunkSize: number
  chunkOverlap: number
  updatedAt: string
}

export interface ModelSettingsPayload {
  llmModel: string
  llmEndpoint: string
  llmTemperature: number
  llmMaxTokens: number
  rerankEnabled: boolean
  rerankModel: string
  rerankScoreThreshold: number
  topK: number
  chunkSize: number
  chunkOverlap: number
}

export interface ApiKey {
  id: ID
  tenantId: ID
  name: string
  prefix: string
  maskedSecret: string
  scopes: string[]
  callCount: number
  createdAt: string
  lastUsedAt: string
  expiresAt: string
  status: 'ACTIVE' | 'EXPIRED' | 'REVOKED'
}

export interface CreatedApiKey extends ApiKey {
  /** 仅在创建时返回一次完整密钥，由用户自行保存 */
  secret: string
}

export interface TenantSettingsPayload {
  name: string
  industry: string
  domain: string
}

export interface NotificationSettings {
  pipelineFailure: boolean
  securityAlert: boolean
  weeklyDigest: boolean
  productUpdate: boolean
}

/* -------------------------------------------------------------------------- */
/* 其他                                                                        */
/* -------------------------------------------------------------------------- */

export interface ApiErrorPayload {
  code: number
  message: string
  status?: number
}

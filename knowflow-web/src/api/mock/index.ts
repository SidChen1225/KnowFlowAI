import { ApiError } from '@/api/errors'
import {
  ACCEPTED_FILE_EXTENSIONS,
  APP_TYPES,
  CHAT_SUGGESTIONS,
  EMBEDDING_MODELS,
  MAX_FILE_SIZE,
  PIPELINE_STAGES,
  ROLES,
  ROLE_MAP,
} from '@/constants'
import { MOCK_DELAY } from '@/config'
import type {
  AiApplication,
  ApiKey,
  ApplicationPayload,
  AuthSession,
  ChatRequest,
  ChatStreamHandlers,
  Citation,
  Conversation,
  ConversationSummary,
  CreatedApiKey,
  DashboardStats,
  DocumentFile,
  DocumentListQuery,
  DocumentType,
  EmbeddingModelOption,
  InviteMemberPayload,
  KnowledgeBase,
  KnowledgeListQuery,
  KnowledgePayload,
  LoginPayload,
  ModelSettings,
  ModelSettingsPayload,
  NotificationSettings,
  PageResult,
  PipelineTrace,
  RegisterPayload,
  Role,
  RoleCode,
  Tenant,
  TenantMember,
  TenantSettingsPayload,
  UsageRange,
  UsageStats,
  UsageTrendPoint,
  User,
} from '@/types'
import { detectDocumentType } from '@/utils/validation'
import { formatBytes } from '@/utils/format'
import { getMockContext, setMockContext } from './context'
import { db, nowString, persistMockDatabase, todayString, uid } from './db'
import { seedKnowledgeBases } from './data'

/* -------------------------------------------------------------------------- */
/* 基础工具                                                                    */
/* -------------------------------------------------------------------------- */

const wait = (ms = MOCK_DELAY) => new Promise((resolve) => setTimeout(resolve, ms))

async function mock<T>(factory: () => T | Promise<T>, delay = MOCK_DELAY): Promise<T> {
  await wait(delay)
  const result = await factory()
  persistMockDatabase()
  return result
}

function clone<T>(value: T): T {
  return JSON.parse(JSON.stringify(value)) as T
}

function tenantScoped<T extends { tenantId: string }>(items: T[]): T[] {
  return items.filter((item) => item.tenantId === getMockContext().tenantId)
}

function isAdminLike(): boolean {
  return getMockContext().roleCode !== 'MEMBER'
}

function authorizedKbs(): KnowledgeBase[] {
  return tenantScoped(db.knowledgeBases).filter((kb) => {
    if (!isAdminLike() && kb.permission === 'ADMIN') return false
    return true
  })
}

function getKbOrThrow(id: string): KnowledgeBase {
  const kb = db.knowledgeBases.find(
    (item) => item.id === id && item.tenantId === getMockContext().tenantId,
  )
  if (!kb) throw new ApiError('知识库不存在或无权访问', 404, 404)
  return kb
}

function permissionLabel(permission: KnowledgePayload['permission']): string {
  if (permission === 'ADMIN') return '仅管理员'
  if (permission === 'DEPARTMENT') return '仅指定部门'
  return '全员可见'
}

function currentTenant(): Tenant {
  const tenant = db.tenants.find((item) => item.id === getMockContext().tenantId)
  if (!tenant) throw new ApiError('租户上下文无效，请重新登录', 401, 401)
  return tenant
}

function currentUser(): User {
  const user =
    db.users.find((item) => item.email === getMockContext().currentUserEmail) || db.users[0]
  return user
}

function buildSession(user: User, tenantId = user.tenantId): AuthSession {
  const tenants = db.tenants.slice(0, 6)
  return {
    accessToken: `mock.${btoa(unescape(encodeURIComponent(user.email)))}.${Date.now()}`,
    refreshToken: `mock-refresh-${uid('rt')}`,
    expiresIn: 7200,
    user,
    tenants,
    currentTenantId: tenantId,
    tokenType: 'Bearer',
  }
}

/* -------------------------------------------------------------------------- */
/* 用量趋势                                                                    */
/* -------------------------------------------------------------------------- */

const ANCHOR_DATE = new Date('2026-12-04T00:00:00')

function formatMonthDay(date: Date): string {
  return `${date.getMonth() + 1}-${String(date.getDate()).padStart(2, '0')}`
}

function formatIsoDate(date: Date): string {
  return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(
    date.getDate(),
  ).padStart(2, '0')}`
}

function tenantScale(): number {
  if (getMockContext().tenantId === 'tnt_xingchen_01') return 1
  if (getMockContext().tenantId === 'tnt_yunfan_02') return 0.35
  return 0
}

function buildTrend(days: number, scale = 1): UsageTrendPoint[] {
  const points: UsageTrendPoint[] = []
  for (let i = days - 1; i >= 0; i -= 1) {
    const date = new Date(ANCHOR_DATE)
    date.setDate(ANCHOR_DATE.getDate() - i)
    const seed = Math.sin((i + 2) * 1.31) * 0.18 + Math.cos((i + 1) * 0.68) * 0.09
    const calls =
      scale === 0
        ? 0
        : Math.max(8, Math.round((58 + seed * 54 + (days - i) * 1.8) * scale))
    const inputTokens = Math.round(calls * 2680 * (0.92 + seed * 0.1))
    const outputTokens = Math.round(calls * 1040 * (0.9 + seed * 0.15))
    points.push({
      date: formatIsoDate(date),
      label: formatMonthDay(date),
      calls,
      inputTokens,
      outputTokens,
    })
  }
  return points
}

/* -------------------------------------------------------------------------- */
/* 文档流水线模拟                                                              */
/* -------------------------------------------------------------------------- */

function stopTimer(docId: string): void {
  const timer = db.pipelineTimers.get(docId)
  if (timer) {
    clearInterval(timer)
    db.pipelineTimers.delete(docId)
  }
}

function finishDocument(doc: DocumentFile): void {
  const kb = db.knowledgeBases.find((item) => item.id === doc.kbId)
  if (!kb) return
  doc.stageState = 'completed'
  doc.stageStep = 7
  doc.searchable = true
  doc.progress = 100
  doc.errorInfo = null
  doc.chunks = doc.chunks || Math.max(12, Math.round(doc.sizeBytes / 65536))
  kb.searchableDocCount = db.documents.filter(
    (item) => item.kbId === kb.id && item.searchable,
  ).length
  kb.chunkCount += doc.chunks
  kb.updatedAt = nowString()
  kb.logs.unshift({
    id: uid('log'),
    time: '刚刚',
    text: `《${doc.name}》完成第 7 步「处理完成」，置为 searchable=true (+${doc.chunks} 切片)`,
    type: 'success',
  })
  persistMockDatabase()
}

function runPipeline(docId: string, startStep: number, failAtStep?: number): void {
  const doc = db.documents.find((item) => item.id === docId)
  if (!doc) return
  stopTimer(docId)
  let step = startStep
  doc.stageState = 'running'
  doc.searchable = false
  doc.errorInfo = null

  const timer = setInterval(() => {
    const current = db.documents.find((item) => item.id === docId)
    if (!current) {
      stopTimer(docId)
      return
    }

    if (failAtStep && step === failAtStep) {
      current.stageStep = failAtStep
      current.stageState = 'failed'
      current.searchable = false
      current.progress = Math.min(88, failAtStep * 13)
      current.chunks = current.chunks || 42
      const stage = PIPELINE_STAGES[failAtStep - 1]
      current.errorInfo = {
        failedStep: failAtStep,
        failedStageName: stage.label,
        code: 'ERR_EMBEDDING_GATEWAY_TIMEOUT (504)',
        message:
          '调用 BAAI/bge-m3 生成向量时上游推理节点响应超时。前 4 步切片结果已持久化，可点击「重试」从当前阶段恢复。',
        timestamp: nowString(),
        retryable: true,
      }
      persistMockDatabase()
      stopTimer(docId)
      return
    }

    current.stageStep = step
    current.progress = Math.min(99, Math.round((step / 7) * 100))
    if (step === 4) {
      current.chunks = Math.max(12, Math.round(current.sizeBytes / 65536))
    }
    if (step >= 7) {
      finishDocument(current)
      stopTimer(docId)
      return
    }
    step += 1
  }, 650)

  db.pipelineTimers.set(docId, timer)
}

/* -------------------------------------------------------------------------- */
/* 问答                                                                        */
/* -------------------------------------------------------------------------- */

const ANSWER_LIBRARY: Array<{
  keywords: string[]
  content: string
  docIds: string[]
}> = [
  {
    keywords: ['质量异常', '质量', '异常处理', 'CAPA'],
    docIds: ['doc-101', 'doc-102'],
    content:
      '根据知识库中的 **《产品质量异常管理规范》** [1]，质量异常发生后需要完成 **问题登记、原因分析、责任部门确认、整改措施制定和效果验证** 五个核心闭环步骤：\n\n1. **问题登记与批次隔离** [1]：异常发现人须在 2 小时内录入质量异常单，并对涉事批次执行物理隔离标识。\n2. **5Why 根本原因分析** [1]：由质量工程师牵头组织研发、工艺及生产人员定位根因。\n3. **责任部门确认** [1]：明确主导责任部门与协同部门，完成线上定责会签。\n4. **CAPA 整改措施** [1]：制定临时围堵与长期纠正预防措施的行动计划。\n5. **效果验证与结案** [1]：连续跟踪三个生产批次，抽检合格后归档。\n\n若为产线首件异常，须立即停线并触发质量异常登记 [2]。\n\n> **Mock 演示回答**：以上内容由前端 Mock 数据生成，仅用于验证引用与流式交互，**不是真实 AI 模型输出**。',
  },
  {
    keywords: ['SMT', '首件', '停线', 'AOI'],
    docIds: ['doc-102', 'doc-101'],
    content:
      '依据 **《SMT贴片首件检验作业指导书》** [1]，出现以下情况必须停线：\n\n- 连续焊接偏移、虚焊或 AOI 连续判异；\n- 更换物料批次、程序变更、设备维修重启后的首件不合格；\n- 白夜班交接首件确认未通过。\n\n停线后应立即隔离可疑批次，并按《产品质量异常管理规范》完成异常登记与原因分析 [2]。\n\n> **Mock 演示回答**：内容为前端模拟数据，非真实模型输出。',
  },
  {
    keywords: ['差旅', '住宿', '报销', '上海', '北京'],
    docIds: ['doc-107'],
    content:
      '根据 **《2026年度差旅与招待费用报销管理办法》** [1]：\n\n- 一线城市（北京、上海、深圳、广州）普通员工住宿标准上限为 **550 元/晚**；\n- 部门负责人住宿上限为 **750 元/晚**；\n- 必须通过企业商旅平台统一预订，方可免票核销。\n\n> **Mock 演示回答**：内容来自 Mock 知识库切片，仅用于界面演示，不是真实 AI 生成结果。',
  },
  {
    keywords: ['发票', '全电', '流水号', '回调'],
    docIds: ['doc-yf-201'],
    content:
      '根据 **《全电发票接口对接规范_2026》** [1]，企业 ERP 调用开票接口后，云帆税控网关将在 **3 秒内** 返回异步流水号，并通过 HTTPS 双向认证回调推送版式文件下载地址。\n\n> **Mock 演示回答**：内容为前端模拟，非真实模型输出。',
  },
  {
    keywords: ['固件', '灰度', '发布', '老化'],
    docIds: ['doc-103'],
    content:
      '依据 **《嵌入式固件发布与灰度验证规范》** [1]，正式发布前必须满足：\n\n- 完成 72 小时高低温老化测试；\n- 5% 种子设备灰度观察不少于 7 天；\n- 关键崩溃率低于 0.01%；\n- 保留上一稳定版本回滚包并安排值班。\n\n> **Mock 演示回答**：内容为前端模拟，非真实模型输出。',
  },
  {
    keywords: ['考勤', '年假', '弹性', '迟到'],
    docIds: ['doc-108'],
    content:
      '根据 **《员工考勤、年假与弹性工时管理规定》** [1]：研发中心实行 **09:30–10:30** 弹性打卡，每日满 8 小时；司龄满 1 年不满 10 年享有 **10 天** 带薪年假。\n\n> **Mock 演示回答**：内容为前端模拟，非真实模型输出。',
  },
  {
    keywords: ['租户', '隔离', '密钥', 'KMS'],
    docIds: ['doc-110'],
    content:
      '根据 **《多租户向量隔离与KMS密钥管理白皮书》** [1]，所有业务表均带非空 `tenant_id` 索引，pgvector 检索使用预编译参数绑定，密钥由 KMS 托管，前端不得保存模型 API Key。\n\n> **Mock 演示回答**：内容为前端模拟，非真实模型输出。',
  },
]

function scoreDocuments(question: string, docs: DocumentFile[]) {
  const lower = question.toLowerCase()
  return docs
    .map((doc) => {
      let hits = 0
      doc.keywords.forEach((keyword) => {
        if (lower.includes(keyword.toLowerCase())) hits += 2
      })
      for (let i = 0; i < question.length - 1; i += 1) {
        const bigram = question.slice(i, i + 2)
        if (doc.sampleExcerpt.includes(bigram) || doc.name.includes(bigram)) hits += 0.6
      }
      return {
        doc,
        hits,
        vectorScore: Math.min(0.91, 0.56 + hits * 0.043),
        rerankScore: Math.min(0.97, 0.56 + hits * 0.043 + 0.11),
      }
    })
    .sort((a, b) => b.rerankScore - a.rerankScore)
}

function makeCitation(
  index: number,
  doc: DocumentFile,
  scores: { vectorScore: number; rerankScore: number },
): Citation {
  return {
    id: uid('cit'),
    index,
    docId: doc.id,
    docName: `《${doc.name.replace(/\.[^.]+$/, '')}》`,
    kbName: doc.kbName,
    page: `第 ${doc.samplePage} 页`,
    vectorScore: scores.vectorScore.toFixed(2),
    rerankScore: `${(scores.rerankScore * 100).toFixed(0)}%`,
    snippet: doc.sampleExcerpt,
  }
}

interface BuiltAnswer {
  content: string
  citations: Citation[]
  trace: PipelineTrace
}

function buildAnswer(question: string, kbIds: string[]): BuiltAnswer {
  const allowedIds = authorizedKbs().map((kb) => kb.id)
  const targetKbIds = kbIds.filter((id) => allowedIds.includes(id))
  const selectedDocs = tenantScoped(db.documents).filter((doc) =>
    targetKbIds.includes(doc.kbId),
  )
  const searchableDocs = selectedDocs.filter((doc) => doc.searchable)
  const primaryKb = db.knowledgeBases.find((kb) => kb.id === targetKbIds[0])
  const scored = scoreDocuments(question, searchableDocs)
  const best = scored.filter((item) => item.hits >= 2).slice(0, 2)
  const kbIdList =
    targetKbIds.length > 0 ? targetKbIds.map((id) => `'${id}'`).join(',') : "'NONE'"
  const sqlFilter = `WHERE tenant_id = '${getMockContext().tenantId}' AND kb_id IN (${kbIdList}) AND searchable = true`

  if (targetKbIds.length === 0 || best.length === 0) {
    const unindexed = selectedDocs.filter((doc) => !doc.searchable)
    return {
      content: `抱歉，在当前租户已选授权知识库中，**未检索到与您问题高度相关的已入库知识片段**（相似度低于阈值 0.65）。为避免大模型幻觉，系统已拒绝编造答案。${
        unindexed.length
          ? `\n\n> **流水线提示**：当前范围有 ${unindexed.length} 份文档尚未完成第 7 步向量入库（如《${unindexed[0].name}》，当前处于第 ${unindexed[0].stageStep} 步），已被检索过滤器自动排除。`
          : ''
      }\n\n建议勾选更多授权知识库，或前往「文档管理」确认目标文档已完成全部 7 个阶段。\n\n> **Mock 演示回答**：本次为模拟检索结果，非真实模型输出。`,
      citations: [],
      trace: {
        tenantId: getMockContext().tenantId,
        queryCleaned: question,
        embeddingModel: `${primaryKb?.embeddingModel || 'BAAI/bge-m3'} (${
          primaryKb?.vectorDim || 1024
        }维)`,
        embeddingLatency: '15ms',
        sqlFilter,
        recalledRawCount: searchableDocs.length,
        aclFilteredCount: 0,
        rerankEnabled: db.modelSettings.rerankEnabled,
        rerankModel: db.modelSettings.rerankModel,
        rerankScoreShift: '最高分 < 0.65（未达阈值）',
        llmModel: db.modelSettings.llmModel,
        totalLatency: '0.62s',
        assembledPrompt: `[System Prompt]\n严格基于知识库切片回答。当前检索命中 0 条高相关切片，触发防幻觉拒答策略。\n\n[User Query]\n${question}`,
      },
    }
  }

  const library = ANSWER_LIBRARY.find((item) =>
    item.keywords.some((keyword) => question.includes(keyword)),
  )
  const top = best[0]
  let content: string
  let citationDocs = best.map((item) => item)

  if (library) {
    const matchedDocs = library.docIds
      .map((id) => best.find((item) => item.doc.id === id) || scored.find((item) => item.doc.id === id))
      .filter((item): item is (typeof scored)[number] => Boolean(item))
    if (matchedDocs.length) citationDocs = matchedDocs.slice(0, 2)
    content = library.content
  } else {
    content = `根据已检索到的知识片段 [1]，**《${top.doc.name}》** 中与您问题最相关的内容如下：\n\n> ${top.doc.sampleExcerpt}\n\n当前检索到的上下文有限。如需更准确的结论，可指定更具体的业务关键词，或确认相关文档是否已完成 7 阶段入库。\n\n> **Mock 演示回答**：以上内容由前端 Mock 数据拼接生成，**不是真实 AI 模型输出**，仅用于展示 RAG 引用与流式交互。`
  }

  const citations = citationDocs.map((item, index) => makeCitation(index + 1, item.doc, item))

  return {
    content,
    citations,
    trace: {
      tenantId: getMockContext().tenantId,
      queryCleaned: question,
      embeddingModel: `${primaryKb?.embeddingModel || 'BAAI/bge-m3'} (${
        primaryKb?.vectorDim || 1024
      }维)`,
      embeddingLatency: `${14 + Math.floor(Math.random() * 8)}ms`,
      sqlFilter,
      recalledRawCount: searchableDocs.length,
      aclFilteredCount: citations.length,
      rerankEnabled: db.modelSettings.rerankEnabled,
      rerankModel: db.modelSettings.rerankModel,
      rerankScoreShift: `${top.vectorScore.toFixed(2)} → ${top.rerankScore.toFixed(2)}`,
      llmModel: db.modelSettings.llmModel,
      totalLatency: '1.18s',
      assembledPrompt: `[System Prompt]\n你是企业内部知识库问答助手。请严格基于以下经过 tenant_id='${getMockContext().tenantId}' 权限校验的知识库切片回答，使用 [1][2] 标注引用来源。
 
[Context Chunk 1 | 来源: ${citations[0]?.docName || top.doc.name} | ${
        citations[0]?.page || ''
      } | Rerank得分: ${citations[0]?.rerankScore || ''}]
${citations[0]?.snippet || top.doc.sampleExcerpt}
 
[User Query]
${question}`,
    },
  }
}

function streamSse(content: string): string[] {
  // 拆成语义友好的小块，模拟真实 LLM token 流
  return content.match(/.{1,6}/gs) || []
}

async function abortableSleep(ms: number, signal?: AbortSignal): Promise<void> {
  if (!signal) {
    await wait(ms)
    return
  }
  if (signal.aborted) throw new DOMException('Aborted', 'AbortError')
  await new Promise<void>((resolve, reject) => {
    const timer = setTimeout(() => {
      signal.removeEventListener('abort', onAbort)
      resolve()
    }, ms)
    const onAbort = () => {
      clearTimeout(timer)
      reject(new DOMException('Aborted', 'AbortError'))
    }
    signal.addEventListener('abort', onAbort, { once: true })
  })
}

/* -------------------------------------------------------------------------- */
/* Mock API                                                                   */
/* -------------------------------------------------------------------------- */

export const mockApi = {
  auth: {
    async login(payload: LoginPayload): Promise<AuthSession> {
      return mock(() => {
        if (!payload.email || !payload.password) {
          throw new ApiError('请输入邮箱与密码', 400, 400)
        }
        if (payload.password.length < 6) {
          throw new ApiError('邮箱或密码错误', 401, 401)
        }
        const known = db.users.find(
          (item) => item.email.toLowerCase() === payload.email.toLowerCase(),
        )
        const isYunfan = payload.email.includes('yunfan-data.com')
        const user = known || (isYunfan ? db.users[1] : db.users[0])
        const tenantId = isYunfan ? 'tnt_yunfan_02' : 'tnt_xingchen_01'
        setMockContext({
          tenantId,
          roleCode: 'ADMIN',
          currentUserEmail: user.email,
        })
        return buildSession({ ...user, email: payload.email }, tenantId)
      }, 520)
    },

    async register(payload: RegisterPayload): Promise<AuthSession> {
      return mock(() => {
        if (!payload.companyName || !payload.adminName || !payload.email) {
          throw new ApiError('请完整填写租户初始化信息', 400, 400)
        }
        if (db.users.some((user) => user.email === payload.email)) {
          throw new ApiError('该邮箱已绑定其他企业租户', 409, 409)
        }
        const tenantId = uid('tnt')
        const now = todayString()
        const tenant: Tenant = {
          id: tenantId,
          name: payload.companyName,
          shortName: payload.companyName.match(/[\u4e00-\u9fa5]/)?.[0] || payload.companyName.slice(0, 1),
          avatarColor: '#2563eb',
          industry: payload.industry || '企业服务',
          domain: `@${payload.email.split('@')[1] || 'company.com'}`,
          plan: 'TEAM',
          planName: '团队版',
          memberCount: 1,
          createdAt: now,
        }
        const user: User = {
          id: uid('usr'),
          name: payload.adminName,
          email: payload.email,
          avatar: payload.adminName.slice(0, 1),
          department: '企业管理部门',
          roleCode: 'ADMIN',
          roleName: '企业管理员 Admin',
          tenantId,
          status: 'active',
        }
        db.tenants.push(tenant)
        db.users.push(user)
        db.credentials[user.email] = payload.password
        db.members.push({
          id: uid('u'),
          tenantId,
          userId: user.id,
          name: user.name,
          email: user.email,
          avatar: user.avatar,
          department: user.department,
          departmentId: '',
          roleCode: 'ADMIN',
          roleName: '企业管理员 Admin',
          joinedAt: now,
          lastActiveAt: '刚刚',
          status: 'active',
        })
        db.knowledgeBases.push({
          ...clone(seedKnowledgeBases[0]),
          id: uid('kb'),
          tenantId,
          name: '企业默认知识库',
          description: '租户初始化时自动创建，可重命名或删除。',
          docCount: 0,
          searchableDocCount: 0,
          chunkCount: 0,
          creator: user.name,
          createdAt: now,
          updatedAt: now,
          logs: [],
        })
        setMockContext({ tenantId, roleCode: 'ADMIN', currentUserEmail: user.email })
        return buildSession(user, tenantId)
      }, 700)
    },

    async logout(): Promise<void> {
      await wait(220)
    },

    async getProfile(): Promise<User> {
      return mock(() => {
        const user = currentUser()
        const role = ROLE_MAP[getMockContext().roleCode]
        return {
          ...user,
          roleCode: role.code,
          roleName: `${role.nameZh} ${role.name}`,
        }
      }, 220)
    },
  },

  tenant: {
    async list(): Promise<Tenant[]> {
      return mock(() => clone(db.tenants))
    },

    async getCurrent(): Promise<Tenant> {
      return mock(() => clone(currentTenant()), 180)
    },

    async switchTenant(tenantId: string): Promise<Tenant> {
      return mock(() => {
        const tenant = db.tenants.find((item) => item.id === tenantId)
        if (!tenant) throw new ApiError('目标租户不存在', 404, 404)
        setMockContext({ tenantId })
        return clone(tenant)
      }, 360)
    },

    async update(payload: TenantSettingsPayload): Promise<Tenant> {
      return mock(() => {
        const tenant = currentTenant()
        tenant.name = payload.name
        tenant.industry = payload.industry
        tenant.domain = payload.domain
        return clone(tenant)
      })
    },
  },

  knowledge: {
    async list(query: KnowledgeListQuery = {}): Promise<PageResult<KnowledgeBase>> {
      return mock(() => {
        let list = authorizedKbs()
        if (query.keyword?.trim()) {
          const keyword = query.keyword.toLowerCase()
          list = list.filter(
            (kb) =>
              kb.name.toLowerCase().includes(keyword) ||
              kb.description.toLowerCase().includes(keyword) ||
              kb.embeddingModel.toLowerCase().includes(keyword) ||
              kb.creator.toLowerCase().includes(keyword),
          )
        }
        list = [...list].sort((a, b) =>
          query.sortBy === 'createdAt'
            ? b.createdAt.localeCompare(a.createdAt)
            : b.updatedAt.localeCompare(a.updatedAt),
        )
        const page = query.page || 1
        const pageSize = query.pageSize || 50
        return {
          list: clone(list.slice((page - 1) * pageSize, page * pageSize)),
          total: list.length,
          page,
          pageSize,
        }
      })
    },

    async detail(id: string): Promise<KnowledgeBase> {
      return mock(() => clone(getKbOrThrow(id)), 320)
    },

    async create(payload: KnowledgePayload): Promise<KnowledgeBase> {
      return mock(() => {
        if (!payload.name.trim()) throw new ApiError('知识库名称不能为空', 400, 400)
        if (db.knowledgeBases.some((kb) => kb.id !== '' && kb.name === payload.name && kb.tenantId === getMockContext().tenantId)) {
          throw new ApiError('当前租户已存在同名知识库', 409, 409)
        }
        const now = nowString()
        const embedding =
          EMBEDDING_MODELS.find((item) => item.id === payload.embeddingModel) ||
          EMBEDDING_MODELS[0]
        const kb: KnowledgeBase = {
          id: uid('kb'),
          tenantId: getMockContext().tenantId,
          name: payload.name.trim(),
          description: payload.description || '企业内部标准化知识库空间',
          docCount: 0,
          searchableDocCount: 0,
          chunkCount: 0,
          updatedAt: now,
          createdAt: todayString(),
          creator: currentUser().name,
          status: 'READY',
          permission: payload.permission,
          permissionLabel: permissionLabel(payload.permission),
          embeddingModel: embedding.name,
          vectorDim: payload.vectorDim || embedding.dimension,
          pgVectorColumn: `vector(${payload.vectorDim || embedding.dimension})`,
          chunkSize: payload.chunkSize || 512,
          chunkOverlap: payload.chunkOverlap ?? 64,
          departmentIds: payload.departmentIds || [],
          logs: [
            {
              id: uid('log'),
              time: '刚刚',
              text: `知识库初始化完成，已锁定向量列 vector(${
                payload.vectorDim || embedding.dimension
              }) (${embedding.name})`,
              type: 'info',
            },
          ],
        }
        db.knowledgeBases.unshift(kb)
        return clone(kb)
      }, 620)
    },

    async update(id: string, payload: KnowledgePayload): Promise<KnowledgeBase> {
      return mock(() => {
        const kb = getKbOrThrow(id)
        kb.name = payload.name.trim()
        kb.description = payload.description
        kb.permission = payload.permission
        kb.permissionLabel = permissionLabel(payload.permission)
        kb.updatedAt = nowString()
        kb.logs.unshift({
          id: uid('log'),
          time: '刚刚',
          text: '知识库基础信息已更新，Embedding 维度与 pgvector 索引保持锁定',
          type: 'info',
        })
        return clone(kb)
      }, 520)
    },

    async remove(id: string): Promise<void> {
      return mock(() => {
        const kb = getKbOrThrow(id)
        const docs = db.documents.filter((doc) => doc.kbId === kb.id)
        if (docs.some((doc) => doc.stageState === 'running')) {
          throw new ApiError('知识库存在正在处理的文档，请等待流水线结束或稍后重试', 409, 409)
        }
        db.documents = db.documents.filter((doc) => doc.kbId !== kb.id)
        db.knowledgeBases = db.knowledgeBases.filter((item) => item.id !== kb.id)
      }, 480)
    },

    async reindex(id: string): Promise<{ taskId: string; message: string }> {
      return mock(() => {
        const kb = getKbOrThrow(id)
        kb.logs.unshift({
          id: uid('log'),
          time: '刚刚',
          text: '已创建受控重建任务：将新建影子表并重新执行第 5~6 步向量化',
          type: 'processing',
        })
        return {
          taskId: uid('task'),
          message: `知识库「${kb.name}」向量索引重建任务已进入队列，本次将重建全部切片`,
        }
      }, 450)
    },

    async embeddingModels(): Promise<EmbeddingModelOption[]> {
      return mock(() => clone(EMBEDDING_MODELS), 150)
    },
  },

  document: {
    async list(query: DocumentListQuery = {}): Promise<PageResult<DocumentFile>> {
      return mock(() => {
        const allowed = new Set(authorizedKbs().map((kb) => kb.id))
        let list = tenantScoped(db.documents).filter((doc) => allowed.has(doc.kbId))
        if (query.kbId && query.kbId !== 'ALL') {
          list = list.filter((doc) => doc.kbId === query.kbId)
        }
        if (query.stageState && query.stageState !== 'ALL') {
          list = list.filter((doc) => doc.stageState === query.stageState)
        }
        if (query.type && query.type !== 'ALL') {
          list = list.filter((doc) => doc.type === query.type)
        }
        if (query.keyword?.trim()) {
          const keyword = query.keyword.toLowerCase()
          list = list.filter(
            (doc) =>
              doc.name.toLowerCase().includes(keyword) ||
              doc.uploader.toLowerCase().includes(keyword) ||
              doc.kbName.toLowerCase().includes(keyword),
          )
        }
        longTaskProgress(list)
        list = [...list].sort((a, b) => b.uploadedAt.localeCompare(a.uploadedAt))
        const page = query.page || 1
        const pageSize = query.pageSize || 100
        return {
          list: clone(list.slice((page - 1) * pageSize, page * pageSize)),
          total: list.length,
          page,
          pageSize,
        }
      }, 360)
    },

    async detail(id: string): Promise<DocumentFile> {
      return mock(() => {
        const doc = db.documents.find(
          (item) => item.id === id && item.tenantId === getMockContext().tenantId,
        )
        if (!doc) throw new ApiError('文档不存在或无权访问', 404, 404)
        return clone(doc)
      }, 220)
    },

    async upload(payload: {
      kbId: string
      file: File
      simulateFailure?: boolean
      onProgress?: (percent: number) => void
    }): Promise<{ document: DocumentFile; message: string }> {
      const ext = `.${payload.file.name.split('.').pop()?.toLowerCase() || ''}`
      if (!ACCEPTED_FILE_EXTENSIONS.includes(ext)) {
        throw new ApiError('仅支持 PDF、DOC、DOCX、TXT 格式', 415, 415)
      }
      if (payload.file.size > MAX_FILE_SIZE) {
        throw new ApiError('单个文件不能超过 50MB', 413, 413)
      }
      const kb = getKbOrThrow(payload.kbId)
      for (let percent = 18; percent <= 100; percent += 18) {
        await wait(70)
        payload.onProgress?.(Math.min(percent, 100))
      }
      await wait(120)
      return mock(() => {
        const name = payload.file.name
        const type = detectDocumentType(name) as DocumentType
        const sizeBytes = payload.file.size || 1024 * 1024
        const doc: DocumentFile = {
          id: uid('doc'),
          tenantId: getMockContext().tenantId,
          kbId: kb.id,
          kbName: kb.name,
          name,
          type,
          size: formatBytes(sizeBytes),
          sizeBytes,
          chunks: 0,
          uploader: currentUser().name,
          uploadedAt: nowString(),
          stageStep: 1,
          stageState: 'running',
          searchable: false,
          errorInfo: null,
          samplePage: 1,
          keywords: name.replace(/\.[^.]+$/, '').split(/[_\-\s]/).filter(Boolean),
          sampleExcerpt: `《${name}》已通过 ${kb.embeddingModel} (${kb.pgVectorColumn}) 启动语义切片与向量入库流程。Mock 模式下该流水线为前端模拟。`,
          progress: 8,
        }
        db.documents.unshift(doc)
        kb.docCount += 1
        kb.updatedAt = nowString()
        kb.logs.unshift({
          id: uid('log'),
          time: '刚刚',
          text: `《${name}》进入 7 阶段流水线（第 1 步：上传成功）`,
          type: 'processing',
        })
        runPipeline(doc.id, 2, payload.simulateFailure ? 5 : undefined)
        return {
          document: clone(doc),
          message: '文件已进入 7 阶段异步向量化流水线，完成前暂不可被 AI 检索',
        }
      }, 180)
    },

    async retry(id: string): Promise<DocumentFile> {
      return mock(() => {
        const doc = db.documents.find(
          (item) => item.id === id && item.tenantId === getMockContext().tenantId,
        )
        if (!doc) throw new ApiError('文档不存在', 404, 404)
        if (doc.stageState !== 'failed') {
          throw new ApiError('仅失败的流水线支持断点重试', 409, 409)
        }
        if (doc.errorInfo?.retryable === false) {
          throw new ApiError('该错误不可自动重试，请处理源文件后重新上传', 422, 422)
        }
        const resumeStep = doc.errorInfo?.failedStep || doc.stageStep || 3
        runPipeline(doc.id, resumeStep)
        return clone(doc)
      }, 300)
    },

    async remove(id: string): Promise<void> {
      return mock(() => {
        const doc = db.documents.find(
          (item) => item.id === id && item.tenantId === getMockContext().tenantId,
        )
        if (!doc) throw new ApiError('文档不存在', 404, 404)
        stopTimer(id)
        const kb = db.knowledgeBases.find((item) => item.id === doc.kbId)
        if (kb) {
          kb.docCount = Math.max(0, kb.docCount - 1)
          if (doc.searchable) {
            kb.searchableDocCount = Math.max(0, kb.searchableDocCount - 1)
            kb.chunkCount = Math.max(0, kb.chunkCount - doc.chunks)
          }
          kb.logs.unshift({
            id: uid('log'),
            time: '刚刚',
            text: `《${doc.name}》及其 ${doc.chunks} 个向量切片已删除`,
            type: 'warning',
          })
        }
        db.documents = db.documents.filter((item) => item.id !== id)
      }, 420)
    },
  },

  chat: {
    async listConversations(): Promise<ConversationSummary[]> {
      return mock(() =>
        tenantScoped(db.conversations)
          .map((conv) => ({
            id: conv.id,
            tenantId: conv.tenantId,
            title: conv.title,
            messageCount: conv.messages.length,
            updatedAt: conv.updatedAt,
            group: conv.group,
          }))
          .sort((a, b) => (b.updatedAt || '').localeCompare(a.updatedAt || '')),
      )
    },

    async getConversation(id: string): Promise<Conversation> {
      return mock(() => {
        const conversation = db.conversations.find(
          (item) => item.id === id && item.tenantId === getMockContext().tenantId,
        )
        if (!conversation) throw new ApiError('会话不存在或已被删除', 404, 404)
        return clone(conversation)
      }, 260)
    },

    async createConversation(): Promise<Conversation> {
      return mock(() => {
        const conversation: Conversation = {
          id: uid('conv'),
          tenantId: getMockContext().tenantId,
          title: '新对话',
          messageCount: 0,
          updatedAt: '刚刚',
          group: '今天',
          messages: [],
        }
        db.conversations.unshift(conversation)
        return clone(conversation)
      }, 220)
    },

    async deleteConversation(id: string): Promise<void> {
      return mock(() => {
        db.conversations = db.conversations.filter(
          (item) => !(item.id === id && item.tenantId === getMockContext().tenantId),
        )
      }, 240)
    },

    async clearConversation(id: string): Promise<void> {
      return mock(() => {
        const conversation = db.conversations.find(
          (item) => item.id === id && item.tenantId === getMockContext().tenantId,
        )
        if (!conversation) throw new ApiError('会话不存在', 404, 404)
        conversation.messages = []
        conversation.messageCount = 0
        conversation.updatedAt = '刚刚'
      }, 240)
    },

    async suggestions(): Promise<{ title: string; hint: string }[]> {
      return mock(() => clone(CHAT_SUGGESTIONS[getMockContext().tenantId] || []), 120)
    },

    /** 模拟 SSE：meta → token → citations → done */
    async streamChat(payload: ChatRequest, handlers: ChatStreamHandlers): Promise<void> {
      const { onEvent, signal } = handlers
      if (!payload.question.trim()) throw new ApiError('问题不能为空', 400, 400)
      if (!payload.kbIds.length) {
        throw new ApiError('请至少选择一个授权知识库', 400, 400)
      }

      await abortableSleep(260, signal)
      let conversation = payload.conversationId
        ? db.conversations.find(
            (item) =>
              item.id === payload.conversationId &&
              item.tenantId === getMockContext().tenantId,
          )
        : undefined

      if (!conversation) {
        conversation = {
          id: uid('conv'),
          tenantId: getMockContext().tenantId,
          title: payload.question.slice(0, 26),
          messageCount: 0,
          updatedAt: '刚刚',
          group: '今天',
          messages: [],
        }
        db.conversations.unshift(conversation)
      }

      const userMessage = {
        id: uid('m'),
        role: 'user' as const,
        content: payload.question,
        time: new Date().toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit' }),
        createdAt: new Date().toISOString(),
      }
      conversation.messages.push(userMessage)
      if (conversation.title === '新对话') {
        conversation.title = payload.question.slice(0, 26)
      }
      conversation.updatedAt = '刚刚'

      const built = buildAnswer(payload.question, payload.kbIds)
      const assistantId = uid('m')
      const assistantMessage = {
        id: assistantId,
        role: 'assistant' as const,
        content: '',
        time: userMessage.time,
        createdAt: new Date().toISOString(),
        citations: [] as Citation[],
        pipelineTrace: built.trace,
        traceExpanded: false,
        feedback: null,
        streaming: true,
        isMock: true,
      }

      onEvent({
        type: 'meta',
        data: {
          conversationId: conversation.id,
          messageId: assistantId,
          pipelineTrace: built.trace,
        },
      })

      let content = ''
      try {
        for (const chunk of streamSse(built.content)) {
          await abortableSleep(16 + Math.random() * 18, signal)
          content += chunk
          onEvent({ type: 'token', data: { content: chunk } })
        }
        assistantMessage.content = content
        assistantMessage.citations = built.citations
        assistantMessage.streaming = false
        conversation.messages.push(assistantMessage)
        conversation.messageCount = conversation.messages.length
        conversation.updatedAt = '刚刚'
        onEvent({ type: 'citations', data: built.citations })
        onEvent({
          type: 'done',
          data: { messageId: assistantId, isMock: true },
        })
        persistMockDatabase()
      } catch (error) {
        assistantMessage.content = content
        assistantMessage.streaming = false
        assistantMessage.citations = built.citations
        if (content) conversation.messages.push(assistantMessage)
        persistMockDatabase()
        if (error instanceof DOMException && error.name === 'AbortError') return
        throw error
      }
    },
  },

  application: {
    async list(): Promise<AiApplication[]> {
      return mock(
        () =>
          clone(
            tenantScoped(db.applications).sort((a, b) =>
              b.updatedAt.localeCompare(a.updatedAt),
            ),
          ),
        300,
      )
    },

    async create(payload: ApplicationPayload): Promise<AiApplication> {
      return mock(() => {
        if (!payload.name.trim()) throw new ApiError('应用名称不能为空', 400, 400)
        const now = nowString()
        const app: AiApplication = {
          id: uid('app'),
          tenantId: getMockContext().tenantId,
          name: payload.name.trim(),
          type: payload.type,
          typeLabel: APP_TYPES.find((item) => item.value === payload.type)?.label || '自定义应用',
          description: payload.description,
          boundKbIds: payload.boundKbIds,
          boundKbNames: payload.boundKbIds
            .map((id) => db.knowledgeBases.find((kb) => kb.id === id)?.name || '')
            .filter(Boolean),
          createdAt: todayString(),
          updatedAt: now,
          published: payload.published,
          llm: payload.llm,
          rerank: payload.rerank,
          calls: 0,
          monthlyCalls: 0,
          iconColor: '#2563eb',
        }
        db.applications.unshift(app)
        return clone(app)
      }, 520)
    },

    async update(id: string, payload: ApplicationPayload): Promise<AiApplication> {
      return mock(() => {
        const app = db.applications.find(
          (item) => item.id === id && item.tenantId === getMockContext().tenantId,
        )
        if (!app) throw new ApiError('AI 应用不存在', 404, 404)
        app.name = payload.name.trim()
        app.type = payload.type
        app.typeLabel = APP_TYPES.find((item) => item.value === payload.type)?.label || '自定义应用'
        app.description = payload.description
        app.boundKbIds = payload.boundKbIds
        app.boundKbNames = payload.boundKbIds
          .map((kbId) => db.knowledgeBases.find((kb) => kb.id === kbId)?.name || '')
          .filter(Boolean)
        app.llm = payload.llm
        app.rerank = payload.rerank
        app.published = payload.published
        app.updatedAt = nowString()
        return clone(app)
      }, 500)
    },

    async togglePublish(id: string): Promise<AiApplication> {
      return mock(() => {
        const app = db.applications.find(
          (item) => item.id === id && item.tenantId === getMockContext().tenantId,
        )
        if (!app) throw new ApiError('AI 应用不存在', 404, 404)
        app.published = !app.published
        app.updatedAt = nowString()
        return clone(app)
      }, 300)
    },

    async remove(id: string): Promise<void> {
      return mock(() => {
        db.applications = db.applications.filter(
          (item) => !(item.id === id && item.tenantId === getMockContext().tenantId),
        )
      }, 380)
    },
  },

  member: {
    async list(): Promise<TenantMember[]> {
      return mock(() => clone(tenantScoped(db.members)), 300)
    },

    async roles(): Promise<Role[]> {
      return mock(() => clone(ROLES), 100)
    },

    async invite(payload: InviteMemberPayload): Promise<TenantMember> {
      return mock(() => {
        if (tenantScoped(db.members).some((member) => member.email === payload.email)) {
          throw new ApiError('该邮箱已存在于当前租户', 409, 409)
        }
        const role = ROLE_MAP[payload.roleCode]
        const member: TenantMember = {
          id: uid('u'),
          tenantId: getMockContext().tenantId,
          userId: uid('usr'),
          name: payload.name,
          email: payload.email,
          avatar: payload.name.slice(0, 1),
          department: payload.department,
          departmentId: '',
          roleCode: payload.roleCode,
          roleName: `${role.nameZh} ${role.name}`,
          joinedAt: todayString(),
          lastActiveAt: '未登录',
          status: 'active',
        }
        db.members.push(member)
        const tenant = currentTenant()
        tenant.memberCount = tenantScoped(db.members).length
        return clone(member)
      }, 480)
    },

    async updateRole(id: string, roleCode: RoleCode): Promise<TenantMember> {
      return mock(() => {
        const member = db.members.find(
          (item) => item.id === id && item.tenantId === getMockContext().tenantId,
        )
        if (!member) throw new ApiError('成员不存在', 404, 404)
        const admins = tenantScoped(db.members).filter((item) => item.roleCode === 'ADMIN')
        if (member.roleCode === 'ADMIN' && roleCode !== 'ADMIN' && admins.length <= 1) {
          throw new ApiError('租户至少需要保留一名企业管理员', 409, 409)
        }
        const role = ROLE_MAP[roleCode]
        member.roleCode = roleCode
        member.roleName = `${role.nameZh} ${role.name}`
        return clone(member)
      }, 360)
    },

    async toggleStatus(id: string): Promise<TenantMember> {
      return mock(() => {
        const member = db.members.find(
          (item) => item.id === id && item.tenantId === getMockContext().tenantId,
        )
        if (!member) throw new ApiError('成员不存在', 404, 404)
        if (member.email === getMockContext().currentUserEmail) {
          throw new ApiError('不能禁用当前登录账号', 409, 409)
        }
        member.status = member.status === 'active' ? 'disabled' : 'active'
        return clone(member)
      }, 320)
    },

    async remove(id: string): Promise<void> {
      return mock(() => {
        const member = db.members.find(
          (item) => item.id === id && item.tenantId === getMockContext().tenantId,
        )
        if (!member) throw new ApiError('成员不存在', 404, 404)
        if (member.email === getMockContext().currentUserEmail) {
          throw new ApiError('不能移除当前登录账号', 409, 409)
        }
        const admins = tenantScoped(db.members).filter((item) => item.roleCode === 'ADMIN')
        if (member.roleCode === 'ADMIN' && admins.length <= 1) {
          throw new ApiError('租户至少需要保留一名企业管理员', 409, 409)
        }
        db.members = db.members.filter((item) => item.id !== id)
        currentTenant().memberCount = tenantScoped(db.members).length
      }, 420)
    },
  },

  usage: {
    async stats(range: UsageRange): Promise<UsageStats> {
      return mock(() => {
        const multiplierMap: Record<UsageRange, number> = {
          '7d': 0.28,
          '30d': 1,
          month: 1.12,
          quarter: 2.85,
        }
        const daysMap: Record<UsageRange, number> = {
          '7d': 7,
          '30d': 30,
          month: 30,
          quarter: 90,
        }
        const labelMap: Record<UsageRange, string> = {
          '7d': '近 7 天',
          '30d': '近 30 天',
          month: '本月',
          quarter: '上季度',
        }
        const scale = tenantScale()
        const multiplier = multiplierMap[range]
        const periodCalls = Math.round(1286 * multiplier * scale)
        const input = 3.46 * multiplier * scale
        const output = 1.36 * multiplier * scale
        const cost = 142.8 * multiplier * scale
        const trendDays = range === 'quarter' ? 30 : daysMap[range]
        const trend = buildTrend(trendDays, scale)
        const kbs = authorizedKbs()
        const members = tenantScoped(db.members).slice(0, 5)

        return {
          range,
          periodLabel: labelMap[range],
          kpis: [
            {
              key: 'today',
              label: '今日问答次数',
              value: String(Math.round(64 * scale)),
              hint: '较昨日同期 +12.3%',
              tone: 'brand',
            },
            {
              key: 'period',
              label: '周期问答总次数',
              value: periodCalls.toLocaleString(),
              hint: '平均端到端延迟 1.18s',
              tone: 'emerald',
            },
            {
              key: 'input',
              label: 'Token 输入量 (Prompt)',
              value: `${input.toFixed(2)}M`,
              hint: '含 Rerank 精排上下文',
              tone: 'indigo',
            },
            {
              key: 'output',
              label: 'Token 输出量 (Completion)',
              value: `${output.toFixed(2)}M`,
              hint: 'SSE 流式输出统计',
              tone: 'amber',
            },
            {
              key: 'cost',
              label: '上游模型调用成本估算',
              value: `¥${cost.toFixed(2)}`,
              hint: '按实际 API 账单计费',
              tone: 'brand',
            },
          ],
          trend,
          modelDistribution:
            scale === 0
              ? []
              : [
                  {
                    model: 'DeepSeek-V3',
                    provider: 'DeepSeek',
                    calls: Math.round(periodCalls * 0.62),
                    tokens: Number((input * 0.62 + output * 0.62).toFixed(2)),
                    percentage: 62,
                    color: '#2563eb',
                  },
                  {
                    model: 'Qwen-Max',
                    provider: 'Alibaba Cloud',
                    calls: Math.round(periodCalls * 0.24),
                    tokens: Number((input * 0.24 + output * 0.24).toFixed(2)),
                    percentage: 24,
                    color: '#4f46e5',
                  },
                  {
                    model: 'GPT-4o',
                    provider: 'OpenAI',
                    calls: Math.round(periodCalls * 0.14),
                    tokens: Number((input * 0.14 + output * 0.14).toFixed(2)),
                    percentage: 14,
                    color: '#0d9488',
                  },
                ],
          kbRanking: kbs.map((kb, index) => ({
            kbId: kb.id,
            name: kb.name,
            calls:
              scale === 0
                ? 0
                : Math.max(18, Math.round((512 - index * 110) * multiplier * scale)),
            percentage: scale === 0 ? 0 : Math.max(20, 88 - index * 18),
          })),
          memberRanking: members.map((member, index) => ({
            memberId: member.id,
            name: member.name,
            department: member.department,
            avatar: member.avatar,
            calls:
              scale === 0
                ? 0
                : Math.max(12, Math.round((342 - index * 48) * multiplier * scale)),
            tokens:
              scale === 0
                ? '0.00M'
                : `${Math.max(0.05, (1.28 - index * 0.18) * multiplier * scale).toFixed(2)}M`,
          })),
          quota: {
            tokensUsed: Number((input + output).toFixed(2)) * 1_000_000,
            tokensLimit: 10_000_000,
            storageUsed: getMockContext().tenantId === 'tnt_xingchen_01' ? '4.8 GB' : '1.2 GB',
            storageLimit: '50 GB',
            resetAt: '2027-01-01',
          },
        }
      }, 520)
    },
  },

  settings: {
    async getModels(): Promise<ModelSettings> {
      return mock(() => clone(db.modelSettings), 300)
    },

    async updateModels(payload: ModelSettingsPayload): Promise<ModelSettings> {
      return mock(() => {
        db.modelSettings = {
          ...db.modelSettings,
          ...payload,
          updatedAt: nowString(),
        }
        return clone(db.modelSettings)
      }, 520)
    },

    async listApiKeys(): Promise<ApiKey[]> {
      return mock(
        () =>
          clone(
            db.apiKeys.filter(
              (key) =>
                key.tenantId === getMockContext().tenantId && key.status === 'ACTIVE',
            ),
          ),
        260,
      )
    },

    async createApiKey(
      name: string,
      expiresAt?: string,
      scopes: string[] = ['chat:use', 'knowledge:read'],
    ): Promise<CreatedApiKey> {
      return mock(() => {
        if (!name.trim()) throw new ApiError('密钥名称不能为空', 400, 400)
        if (!scopes.length) throw new ApiError('API Key 至少需要一个 scope', 400, 400)
        const secret = `${Array.from({ length: 24 }, () =>
          'abcdef0123456789'[Math.floor(Math.random() * 16)],
        ).join('')}`
        const full = `kf-${getMockContext().tenantId.replace('tnt_', '')}-${secret}`
        const key: ApiKey = {
          id: uid('key'),
          tenantId: getMockContext().tenantId,
          name: name.trim(),
          prefix: `kf-${getMockContext().tenantId.replace('tnt_', '')}-`,
          maskedSecret: `${full.slice(0, 10)}••••••••••••${full.slice(-4)}`,
          scopes: [...scopes],
          callCount: 0,
          createdAt: todayString(),
          lastUsedAt: '尚未调用',
          expiresAt: expiresAt || '',
          status: 'ACTIVE',
        }
        db.apiKeys.unshift(key)
        return { ...clone(key), secret: full }
      }, 500)
    },

    async revokeApiKey(id: string): Promise<void> {
      return mock(() => {
        const key = db.apiKeys.find(
          (item) => item.id === id && item.tenantId === getMockContext().tenantId,
        )
        if (!key) throw new ApiError('API Key 不存在', 404, 404)
        key.status = 'REVOKED'
      }, 380)
    },

    async getNotifications(): Promise<NotificationSettings> {
      return mock(() => clone(db.notificationSettings), 200)
    },

    async updateNotifications(payload: NotificationSettings): Promise<NotificationSettings> {
      return mock(() => {
        db.notificationSettings = { ...payload }
        return clone(db.notificationSettings)
      }, 320)
    },
  },

  dashboard: {
    async stats(): Promise<DashboardStats> {
      return mock(() => {
        const kbs = authorizedKbs()
        const allowed = new Set(kbs.map((kb) => kb.id))
        const docs = tenantScoped(db.documents).filter((doc) => allowed.has(doc.kbId))
        const conversations = tenantScoped(db.conversations)
        const completed = docs.filter((doc) => doc.stageState === 'completed').length
        const failed = docs.filter((doc) => doc.stageState === 'failed').length
        const running = docs.filter((doc) => doc.stageState === 'running').length
        const scale = tenantScale()
        return {
          knowledgeBaseCount: kbs.length,
          tenantKnowledgeBaseCount: tenantScoped(db.knowledgeBases).length,
          documentCount: docs.length,
          searchableDocumentCount: completed,
          runningDocumentCount: running,
          failedDocumentCount: failed,
          conversationCount: conversations.length,
          queryCount: Math.round(1286 * scale),
          chunkCount: kbs.reduce((acc, kb) => acc + kb.chunkCount, 0),
          activeLlmModel: db.modelSettings.llmModel,
          rerankEnabled: db.modelSettings.rerankEnabled,
          activeRerankModel: db.modelSettings.rerankModel,
          trend: buildTrend(14, scale),
          recentKnowledgeBases: clone(kbs.slice(0, 4)),
          recentDocuments: clone(
            docs
              .sort((a, b) => b.uploadedAt.localeCompare(a.uploadedAt))
              .slice(0, 4),
          ),
          recentConversations: conversations.slice(0, 3).map((conv) => ({
            id: conv.id,
            tenantId: conv.tenantId,
            title: conv.title,
            messageCount: conv.messages.length,
            updatedAt: conv.updatedAt,
            group: conv.group,
          })),
        }
      }, 480)
    },
  },

  reset(): void {
    const reset = async () => {
      const { resetMockDatabase } = await import('./db')
      resetMockDatabase()
      return true
    }
    void reset
  },
}

/** 针对种子状态下 running 文档做一次轻量的进度动画（不改变 7 步状态语义） */
function longTaskProgress(docs: DocumentFile[]): void {
  docs.forEach((doc) => {
    if (doc.stageState === 'running' && doc.stageStep === 5 && doc.progress) {
      doc.progress = Math.min(94, doc.progress + 1)
    }
  })
}



import type {
  ApplicationType,
  EmbeddingModelOption,
  LlmModelOption,
  PipelineStage,
  Role,
  RoleCode,
} from '@/types'

export const PIPELINE_STAGES: PipelineStage[] = [
  { step: 1, key: 'uploaded', label: '上传成功', description: '接收文件并校验格式与大小' },
  { step: 2, key: 'saved', label: '文件保存', description: '持久化至租户隔离对象存储桶' },
  { step: 3, key: 'parsed', label: '文档解析', description: '提取 PDF / DOCX / TXT 文本与表格' },
  { step: 4, key: 'chunked', label: '文本切片', description: '按语义边界执行 Chunking 分块' },
  { step: 5, key: 'embedded', label: 'Embedding', description: '调用知识库绑定模型生成向量' },
  { step: 6, key: 'indexed', label: '向量入库', description: '写入 pgvector 并更新 HNSW 索引' },
  { step: 7, key: 'completed', label: '处理完成', description: '置为 searchable=true，允许 AI 检索' },
]

export const ROLES: Role[] = [
  {
    code: 'OWNER',
    name: 'Owner',
    nameZh: '所有者',
    shortName: 'Owner',
    description: '企业所有者，拥有租户全部权限，包含最后一个 OWNER 保护',
    permissions: ['租户所有权', '成员管理', '全部知识库', '模型配置', '用量账单'],
    color: 'brand',
  },
  {
    code: 'ADMIN',
    name: 'Admin',
    nameZh: '企业管理员',
    shortName: 'Admin',
    description: '管理租户、成员、全部知识库与系统配置',
    permissions: ['租户设置', '成员管理', '全部知识库', '模型配置', '用量账单'],
    color: 'brand',
  },
  {
    code: 'KNOWLEDGE_MANAGER',
    name: 'Knowledge Manager',
    nameZh: '知识库管理员',
    shortName: 'KB Manager',
    description: '管理被授权的知识库、文档与 AI 应用',
    permissions: ['知识库管理', '文档上传', 'AI 应用', '成员只读'],
    color: 'indigo',
  },
  {
    code: 'MEMBER',
    name: 'Member',
    nameZh: '普通成员',
    shortName: 'Member',
    description: '使用已授权的知识库进行 AI 问答',
    permissions: ['知识库问答', '文档只读', '个人记录'],
    color: 'slate',
  },
]

export const ROLE_MAP: Record<RoleCode, Role> = ROLES.reduce(
  (acc, role) => ({ ...acc, [role.code]: role }),
  {} as Record<RoleCode, Role>,
)

export const APP_TYPES: { value: ApplicationType; label: string }[] = [
  { value: 'KNOWLEDGE_QA', label: '企业知识库问答' },
  { value: 'POLICY_ASSISTANT', label: '企业制度助手' },
  { value: 'CUSTOMER_SUPPORT', label: '内部客服助手' },
  { value: 'CUSTOM', label: '自定义应用' },
]

export const EMBEDDING_MODELS: EmbeddingModelOption[] = [
  {
    id: 'BAAI/bge-m3',
    name: 'BAAI/bge-m3',
    provider: 'BAAI',
    dimension: 1024,
    description: '中英文混合与多语言企业文档首选',
    recommended: true,
  },
  {
    id: 'BAAI/bge-large-zh-v1.5',
    name: 'BAAI/bge-large-zh-v1.5',
    provider: 'BAAI',
    dimension: 1024,
    description: '纯中文制度、规范与合同检索专精',
  },
  {
    id: 'text-embedding-3-small',
    name: 'text-embedding-3-small',
    provider: 'OpenAI',
    dimension: 1536,
    description: '轻量高速向量模型',
  },
  {
    id: 'text-embedding-3-large',
    name: 'text-embedding-3-large',
    provider: 'OpenAI',
    dimension: 3072,
    description: '高维度长文本细粒度语义匹配',
  },
]

export const LLM_MODELS: LlmModelOption[] = [
  {
    id: 'DeepSeek-V3',
    name: 'DeepSeek-V3',
    provider: 'DeepSeek',
    contextWindow: '64K',
    description: '推理性价比首选',
  },
  {
    id: 'Qwen-Max',
    name: 'Qwen-Max',
    provider: 'Alibaba Cloud',
    contextWindow: '32K',
    description: '通义千问旗舰版',
  },
  {
    id: 'GPT-4o',
    name: 'GPT-4o',
    provider: 'OpenAI',
    contextWindow: '128K',
    description: '多模态旗舰模型',
  },
]

export const RERANK_MODELS = [
  {
    id: 'BAAI/bge-reranker-v2-m3',
    name: 'BAAI/bge-reranker-v2-m3',
    provider: 'BAAI',
    description: '开源本地 / API 部署首选',
  },
  {
    id: 'Cohere-rerank-v3.5',
    name: 'Cohere rerank-v3.5',
    provider: 'Cohere',
    description: '托管式多语言重排服务',
  },
]

export const ACCEPTED_FILE_EXTENSIONS = ['.pdf', '.doc', '.docx', '.txt']
export const MAX_FILE_SIZE = 50 * 1024 * 1024

export const CHAT_SUGGESTIONS: Record<string, { title: string; hint: string }[]> = {
  'tnt_xingchen_01': [
    {
      title: '公司的产品质量异常处理流程是什么？',
      hint: '检索《产品质量异常管理规范.pdf》切片',
    },
    {
      title: 'SMT 首件检验什么情况下需要停线？',
      hint: '检索《SMT贴片首件检验作业指导书.docx》切片',
    },
    {
      title: '一线城市差旅住宿报销标准是多少？',
      hint: '检索《差旅与招待费用报销管理办法.pdf》切片',
    },
    {
      title: '嵌入式固件灰度发布需要满足哪些条件？',
      hint: '检索《嵌入式固件发布与灰度验证规范.pdf》切片',
    },
  ],
  'tnt_yunfan_02': [
    {
      title: '全电发票接口调用后多久返回异步流水号？',
      hint: '检索《全电发票接口对接规范_2026.pdf》切片',
    },
  ],
}

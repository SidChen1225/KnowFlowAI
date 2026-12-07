<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  AlertTriangle,
  Bell,
  Building2,
  CheckCircle2,
  Clock,
  Copy,
  Cpu,
  Database,
  KeyRound,
  Layers3,
  Lock,
  Plus,
  RefreshCw,
  Save,
  Server,
  ShieldAlert,
  ShieldCheck,
  Sparkles,
  Trash2,
} from 'lucide-vue-next'
import PageHeader from '@/components/base/PageHeader.vue'
import EmptyState from '@/components/base/EmptyState.vue'
import { settingsApi } from '@/api/modules/settings'
import { tenantApi } from '@/api/modules/tenant'
import { getErrorMessage } from '@/api/errors'
import { useAuthStore } from '@/stores/auth'
import { USE_MOCK } from '@/config'
import { copyText } from '@/utils/clipboard'
import type {
  ApiKey,
  ModelSettings,
  ModelSettingsPayload,
  NotificationSettings,
} from '@/types'

type SettingsTab =
  | 'models'
  | 'apikeys'
  | 'enterprise'
  | 'notifications'
  | 'security'
  | 'billing'

const router = useRouter()
const route = useRoute()
const auth = useAuthStore()
const apiBaseUrl = import.meta.env.VITE_API_BASE_URL
const mockMode = USE_MOCK

const tabs: { id: SettingsTab; label: string; icon: typeof Cpu }[] = [
  { id: 'models', label: '模型配置 (LLM / Rerank)', icon: Cpu },
  { id: 'apikeys', label: 'API Keys 与接入鉴权', icon: KeyRound },
  { id: 'enterprise', label: '租户信息', icon: Building2 },
  { id: 'notifications', label: '通知偏好', icon: Bell },
  { id: 'security', label: '安全与合规边界', icon: ShieldCheck },
  { id: 'billing', label: '版本与商业化规划', icon: Layers3 },
]

function normalizeTab(value: unknown): SettingsTab {
  const candidate = String(value || 'models') as SettingsTab
  return tabs.some((tab) => tab.id === candidate) ? candidate : 'models'
}

const activeTab = ref<SettingsTab>(normalizeTab(route.params.section))
const loading = ref(true)
const errorText = ref('')
const savingModels = ref(false)
const savingTenant = ref(false)
const savingNotifications = ref(false)
const modelSettings = ref<ModelSettings | null>(null)
const apiKeys = ref<ApiKey[]>([])
const notifications = reactive<NotificationSettings>({
  pipelineFailure: true,
  securityAlert: true,
  weeklyDigest: false,
  productUpdate: true,
})

const tenantForm = reactive({
  name: '',
  industry: '',
  domain: '',
})

const modelForm = reactive<ModelSettingsPayload>({
  llmModel: 'DeepSeek-V3',
  llmEndpoint: 'https://api.deepseek.com/v1',
  llmTemperature: 0.3,
  llmMaxTokens: 4096,
  rerankEnabled: true,
  rerankModel: 'BAAI/bge-reranker-v2-m3',
  rerankScoreThreshold: 0.65,
  topK: 6,
  chunkSize: 512,
  chunkOverlap: 64,
})

const showKeyDialog = ref(false)
const keyName = ref('')
const keyExpiresAt = ref('')
const keyScopes = ref<string[]>(['chat:use', 'knowledge:read'])
const creatingKey = ref(false)
const createdSecret = ref('')
const createdKeyName = ref('')
const revokingId = ref('')

const currentTabLabel = computed(
  () => tabs.find((tab) => tab.id === activeTab.value)?.label || '系统设置',
)

function syncModelForm(settings: ModelSettings): void {
  modelForm.llmModel = settings.llmModel
  modelForm.llmEndpoint = settings.llmEndpoint
  modelForm.llmTemperature = settings.llmTemperature
  modelForm.llmMaxTokens = settings.llmMaxTokens
  modelForm.rerankEnabled = settings.rerankEnabled
  modelForm.rerankModel = settings.rerankModel
  modelForm.rerankScoreThreshold = settings.rerankScoreThreshold
  modelForm.topK = settings.topK
  modelForm.chunkSize = settings.chunkSize
  modelForm.chunkOverlap = settings.chunkOverlap
}

function syncTenantForm(): void {
  tenantForm.name = auth.currentTenant?.name || ''
  tenantForm.industry = auth.currentTenant?.industry || ''
  tenantForm.domain = auth.currentTenant?.domain || ''
}

async function loadData(): Promise<void> {
  loading.value = true
  errorText.value = ''
  try {
    const [settings, keys, notification] = await Promise.all([
      settingsApi.getModels(),
      settingsApi.listApiKeys(),
      settingsApi.getNotifications(),
    ])
    modelSettings.value = settings
    apiKeys.value = keys
    Object.assign(notifications, notification)
    syncModelForm(settings)
    syncTenantForm()
  } catch (error) {
    errorText.value = getErrorMessage(error, '系统设置加载失败')
  } finally {
    loading.value = false
  }
}

function switchTab(tab: SettingsTab): void {
  activeTab.value = tab
  void router.replace({ name: 'settings', params: { section: tab } })
}

async function saveModels(): Promise<void> {
  if (modelForm.chunkOverlap >= modelForm.chunkSize) {
    ElMessage.warning('切片 Overlap 必须小于 Chunk Size')
    return
  }
  savingModels.value = true
  try {
    const updated = await settingsApi.updateModels({ ...modelForm })
    modelSettings.value = updated
    syncModelForm(updated)
    ElMessage.success('模型与检索配置已保存')
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '保存模型配置失败'))
  } finally {
    savingModels.value = false
  }
}

async function saveTenant(): Promise<void> {
  if (!tenantForm.name.trim()) {
    ElMessage.warning('企业名称不能为空')
    return
  }
  savingTenant.value = true
  try {
    const tenant = await tenantApi.update({
      name: tenantForm.name.trim(),
      industry: tenantForm.industry.trim(),
      domain: tenantForm.domain.trim(),
    })
    auth.tenants = auth.tenants.map((item) => (item.id === tenant.id ? tenant : item))
    ElMessage.success('租户基础信息已保存')
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '保存租户信息失败'))
  } finally {
    savingTenant.value = false
  }
}

async function saveNotifications(): Promise<void> {
  savingNotifications.value = true
  try {
    const updated = await settingsApi.updateNotifications({ ...notifications })
    Object.assign(notifications, updated)
    ElMessage.success('通知偏好已保存')
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '保存通知偏好失败'))
  } finally {
    savingNotifications.value = false
  }
}

function openCreateKey(): void {
  keyName.value = ''
  keyExpiresAt.value = ''
  keyScopes.value = ['chat:use', 'knowledge:read']
  createdSecret.value = ''
  createdKeyName.value = ''
  showKeyDialog.value = true
}

function keyStatusLabel(status: ApiKey['status']): string {
  if (status === 'REVOKED') return '已吊销'
  if (status === 'EXPIRED') return '已过期'
  return '有效'
}

function formatKeyDate(value: string): string {
  if (!value) return '永不过期'
  return value.replace('T', ' ').slice(0, 19)
}

async function createKey(): Promise<void> {
  if (!keyName.value.trim()) {
    ElMessage.warning('请输入密钥用途名称')
    return
  }
  if (!keyScopes.value.length) {
    ElMessage.warning('请至少选择一项 API Key 权限')
    return
  }
  creatingKey.value = true
  try {
    const key = await settingsApi.createApiKey(
      keyName.value.trim(),
      keyExpiresAt.value || undefined,
      [...keyScopes.value],
    )
    apiKeys.value.unshift(key)
    createdSecret.value = key.secret
    createdKeyName.value = key.name
    ElMessage.success('API Key 已生成，请立即复制保存')
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '生成 API Key 失败'))
  } finally {
    creatingKey.value = false
  }
}

async function revokeKey(key: ApiKey): Promise<void> {
  try {
    await ElMessageBox.confirm(
      `吊销「${key.name}」后，使用该密钥的外部系统将立即失去访问权限，且无法恢复。`,
      '确认吊销 API Key？',
      { confirmButtonText: '确认吊销', cancelButtonText: '取消', type: 'warning' },
    )
  } catch {
    return
  }
  revokingId.value = key.id
  try {
    await settingsApi.revokeApiKey(key.id)
    apiKeys.value = apiKeys.value.filter((item) => item.id !== key.id)
    ElMessage.warning('API Key 已吊销')
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '吊销 API Key 失败'))
  } finally {
    revokingId.value = ''
  }
}

function closeKeyDialog(): void {
  showKeyDialog.value = false
  createdSecret.value = ''
}

watch(
  () => route.params.section,
  (section) => {
    activeTab.value = normalizeTab(section)
  },
)

onMounted(loadData)
</script>

<template>
  <div class="page-container">
    <PageHeader
      title="系统设置"
      subtitle="配置解耦的 LLM / Embedding / Rerank 模型、租户 API Keys、企业信息与安全合规边界。AI 模型密钥由服务端托管。"
    >
      <template #actions>
        <button class="btn btn-secondary" @click="loadData()">
          <RefreshCw :size="13" /> 刷新配置
        </button>
        <span v-if="USE_MOCK" class="badge badge-amber"><AlertTriangle :size="9" /> Mock 配置</span>
      </template>
    </PageHeader>

    <div v-if="loading" class="settings-layout">
      <div class="card skeleton" style="height: 260px" />
      <div class="card skeleton" style="height: 520px" />
    </div>

    <div v-else-if="errorText" class="card">
      <EmptyState title="设置加载失败" :description="errorText">
        <template #icon><ShieldAlert :size="22" /></template>
        <template #action>
          <button class="btn btn-primary" @click="loadData()">
            <RefreshCw :size="13" /> 重新加载
          </button>
        </template>
      </EmptyState>
    </div>

    <div v-else class="settings-layout">
      <aside class="card settings-nav">
        <div class="settings-nav-title">系统配置</div>
        <button
          v-for="tab in tabs"
          :key="tab.id"
          class="settings-nav-item"
          :class="{ active: activeTab === tab.id }"
          @click="switchTab(tab.id)"
        >
          <component :is="tab.icon" :size="14" />
          <span>{{ tab.label }}</span>
        </button>
        <div class="settings-nav-foot">
          <span class="mono">tenant_id</span>
          <strong>{{ auth.currentTenantId }}</strong>
          <span>版本 v1.0 研发预览</span>
        </div>
      </aside>

      <main class="settings-content">
        <div class="settings-content-head">
          <div>
            <h2>{{ currentTabLabel }}</h2>
            <p>
              {{
                activeTab === 'models'
                  ? '配置生成模型与重排模型，Embedding 模型由每个知识库独立锁定。'
                  : activeTab === 'apikeys'
                    ? '平台访问密钥按租户强绑定，服务端加密存储，前端仅展示掩码。'
                    : activeTab === 'enterprise'
                      ? '租户基础信息变更将影响当前组织的工作区展示。'
                      : activeTab === 'notifications'
                        ? '选择希望接收的系统通知类型。'
                        : activeTab === 'security'
                          ? '明确已实现的工程安全能力与尚未认证的规划项。'
                          : '当前版本能力边界与商业化规划。'
              }}
            </p>
          </div>
          <span class="settings-tab-index mono">
            0{{ tabs.findIndex((tab) => tab.id === activeTab) + 1 }} / 0{{ tabs.length }}
          </span>
        </div>

        <!-- 模型配置 -->
        <template v-if="activeTab === 'models'">
          <div class="notice-banner info">
            <Layers3 :size="14" style="flex: 0 0 auto" />
            <span>
              <strong>模型职责严格解耦：</strong>
              LLM 负责生成回答，Embedding 负责文本向量化，Rerank 负责召回切片精排。
              更换 LLM 不会影响已有知识库的向量维度与检索索引。
            </span>
          </div>

          <section class="card settings-card">
            <div class="settings-card-head">
              <div class="settings-section-label">
                <span class="step-badge blue">1</span>
                <div>
                  <h3>LLM 大语言模型</h3>
                  <p>职责：仅根据经过权限过滤的 Context 切片生成最终答案，不参与向量编码。</p>
                </div>
              </div>
              <span class="badge badge-green"><span class="badge-dot" /> 服务端网关已连通</span>
            </div>
            <div class="form-grid">
              <div class="form-field">
                <label class="form-label">默认对话 LLM 模型</label>
                <el-select v-model="modelForm.llmModel" style="width: 100%">
                  <el-option
                    v-for="model in modelSettings?.llmOptions"
                    :key="model.id"
                    :value="model.id"
                    :label="`${model.name}（${model.contextWindow}）`"
                  />
                </el-select>
              </div>
              <div class="form-field">
                <label class="form-label">LLM 推理端点（OpenAI Compatible Endpoint）</label>
                <el-input v-model="modelForm.llmEndpoint" class="mono" placeholder="https://gateway.company.com/v1" />
              </div>
              <div class="form-field">
                <label class="form-label">Temperature · {{ modelForm.llmTemperature }}</label>
                <el-slider v-model="modelForm.llmTemperature" :min="0" :max="2" :step="0.05" />
              </div>
              <div class="form-field">
                <label class="form-label">最大输出 Token</label>
                <el-input-number v-model="modelForm.llmMaxTokens" :min="512" :max="16384" :step="512" style="width: 100%" />
              </div>
            </div>
            <div class="settings-model-note">
              <Lock :size="11" />
              端点仅保存网关地址，模型 API Key 由后端 KMS 托管，前端不读取、不保存。
            </div>
          </section>

          <section class="card settings-card">
            <div class="settings-card-head">
              <div class="settings-section-label">
                <span class="step-badge green">2</span>
                <div>
                  <h3>Embedding 向量嵌入模型注册表</h3>
                  <p>新建知识库时选定模型并永久锁定对应的 pgvector 列维度。</p>
                </div>
              </div>
            </div>
            <div class="table-wrap settings-table-wrap">
              <table class="data-table">
                <thead>
                  <tr>
                    <th>模型名称</th>
                    <th>输出向量维度</th>
                    <th>pgvector 列类型</th>
                    <th>适用场景说明</th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="model in modelSettings?.embeddingOptions" :key="model.id">
                    <td>
                      <strong class="mono" style="font-size: 9px">{{ model.name }}</strong>
                      <span v-if="model.recommended" class="badge badge-blue" style="margin-left: 5px">推荐</span>
                    </td>
                    <td>
                      <strong class="mono text-brand" style="font-size: 9px">{{ model.dimension }} 维</strong>
                    </td>
                    <td class="mono" style="font-size: 8px">vector({{ model.dimension }})</td>
                    <td style="font-size: 8px; color: var(--ink-400)">{{ model.description }}</td>
                  </tr>
                </tbody>
              </table>
            </div>
          </section>

          <section class="card settings-card">
            <div class="settings-card-head">
              <div class="settings-section-label">
                <span class="step-badge indigo">3</span>
                <div>
                  <h3>Rerank 重排序模型（可选）</h3>
                  <p>对 pgvector 粗排召回的 Top-K 候选切片进行语义相关性二次精排。</p>
                </div>
              </div>
              <label class="settings-switch-label">
                <el-switch v-model="modelForm.rerankEnabled" size="small" />
                启用 Rerank
              </label>
            </div>
            <div class="form-grid">
              <div class="form-field">
                <label class="form-label">默认 Rerank 模型</label>
                <el-select v-model="modelForm.rerankModel" style="width: 100%" :disabled="!modelForm.rerankEnabled">
                  <el-option
                    v-for="model in modelSettings?.rerankOptions"
                    :key="model.id"
                    :value="model.id"
                    :label="model.name"
                  />
                </el-select>
              </div>
              <div class="form-field">
                <label class="form-label">重排得分阈值 (Score Threshold)</label>
                <el-input-number
                  v-model="modelForm.rerankScoreThreshold"
                  :min="0"
                  :max="1"
                  :step="0.05"
                  :precision="2"
                  style="width: 100%"
                  :disabled="!modelForm.rerankEnabled"
                />
              </div>
              <div class="form-field">
                <label class="form-label">召回 Top-K</label>
                <el-input-number v-model="modelForm.topK" :min="1" :max="20" style="width: 100%" />
              </div>
              <div class="form-field">
                <label class="form-label">默认 Chunk Size / Overlap</label>
                <div style="display: flex; gap: 6px">
                  <el-input-number v-model="modelForm.chunkSize" :min="128" :max="2048" :step="64" controls-position="right" style="width: 50%" />
                  <el-input-number v-model="modelForm.chunkOverlap" :min="0" :max="256" :step="16" controls-position="right" style="width: 50%" />
                </div>
              </div>
            </div>
          </section>

          <div class="settings-save-row">
            <span class="settings-save-hint">最近保存：{{ modelSettings?.updatedAt || '尚未保存' }}</span>
            <button class="btn btn-primary" :disabled="savingModels" @click="saveModels">
              <Save :size="13" /> {{ savingModels ? '保存中...' : '保存模型配置' }}
            </button>
          </div>
        </template>

        <!-- API Keys -->
        <template v-else-if="activeTab === 'apikeys'">
          <section class="card settings-card">
            <div class="settings-card-head">
              <div>
                <h3>租户 API Keys 管理与接入鉴权</h3>
                <p>每个 API Key 在服务端强绑定当前 tenant_id，外部系统调用时无需且不可指定其他租户。</p>
              </div>
              <button class="btn btn-primary btn-sm" @click="openCreateKey">
                <Plus :size="11" /> 生成新密钥
              </button>
            </div>

            <div v-if="!apiKeys.length">
              <EmptyState title="暂无 API Key" description="生成密钥后可用于企业内部系统集成与问答机器人接入。">
                <template #icon><KeyRound :size="22" /></template>
                <template #action>
                  <button class="btn btn-primary" @click="openCreateKey">
                    <Plus :size="12" /> 生成新密钥
                  </button>
                </template>
              </EmptyState>
            </div>

            <div v-else class="table-wrap">
              <table class="data-table">
                <thead>
                  <tr>
                    <th>密钥名称</th>
                    <th>Secret Key</th>
                    <th>创建时间</th>
                    <th>过期时间</th>
                    <th>状态</th>
                    <th>最近调用</th>
                    <th style="text-align: right">操作</th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="key in apiKeys" :key="key.id">
                    <td>
                      <strong style="font-size: 9px; color: var(--ink-800)">{{ key.name }}</strong>
                    </td>
                    <td>
                      <code class="key-masked mono">{{ key.maskedSecret }}</code>
                      <div style="font-size: 8px; color: var(--ink-500); margin-top: 4px">
                        {{ key.scopes?.join(' · ') || 'chat:use · knowledge:read' }}
                        · {{ key.callCount || 0 }} 次调用
                      </div>
                    </td>
                    <td style="font-size: 8px">{{ key.createdAt }}</td>
                    <td style="font-size: 8px">{{ formatKeyDate(key.expiresAt) }}</td>
                    <td style="font-size: 8px">
                      <span :class="['badge', key.status === 'ACTIVE' ? 'badge-green' : 'badge-slate']">
                        {{ keyStatusLabel(key.status) }}
                      </span>
                    </td>
                    <td style="font-size: 8px">{{ key.lastUsedAt }}</td>
                    <td>
                      <div style="display: flex; justify-content: flex-end; gap: 6px">
                        <button
                          class="link-btn"
                          @click="copyText(key.maskedSecret, '掩码密钥已复制')"
                        >
                          复制掩码
                        </button>
                        <button
                          v-if="key.status === 'ACTIVE'"
                          class="link-btn danger"
                          :disabled="revokingId === key.id"
                          @click="revokeKey(key)"
                        >
                          吊销
                        </button>
                      </div>
                    </td>
                  </tr>
                </tbody>
              </table>
            </div>

            <div class="api-key-note">
              <ShieldCheck :size="12" />
              <span>
                完整密钥仅在创建时返回一次，服务端加密存储。此密钥用于访问 KnowFlow 平台 API，
                <strong>不是 AI 模型密钥</strong>，前端不保存任何 AI API Key。
              </span>
            </div>
          </section>
        </template>

        <!-- 租户信息 -->
        <template v-else-if="activeTab === 'enterprise'">
          <section class="card settings-card">
            <div class="settings-card-head">
              <div>
                <h3>当前企业租户信息</h3>
                <p>tenant_id 由后端创建后永久固定，不允许前端修改。</p>
              </div>
              <span class="badge badge-blue">{{ auth.currentTenant?.planName }}</span>
            </div>
            <div class="form-grid">
              <div class="form-field">
                <label class="form-label">租户唯一标识 (tenant_id)</label>
                <el-input :model-value="auth.currentTenantId" disabled class="mono" />
              </div>
              <div class="form-field">
                <label class="form-label">企业名称</label>
                <el-input v-model="tenantForm.name" maxlength="60" />
              </div>
              <div class="form-field">
                <label class="form-label">所属行业</label>
                <el-input v-model="tenantForm.industry" maxlength="60" />
              </div>
              <div class="form-field">
                <label class="form-label">企业邮箱白名单后缀</label>
                <el-input v-model="tenantForm.domain" class="mono" placeholder="@company.com" />
              </div>
            </div>
            <div class="tenant-plan-row">
              <div>
                <span>当前套餐</span>
                <strong>{{ auth.currentTenant?.planName }}</strong>
              </div>
              <div>
                <span>成员数</span>
                <strong>{{ auth.currentTenant?.memberCount || 0 }} 人</strong>
              </div>
              <div>
                <span>创建时间</span>
                <strong>{{ auth.currentTenant?.createdAt || '—' }}</strong>
              </div>
              <div>
                <span>部署模式</span>
                <strong>多租户 SaaS / 私有化可选</strong>
              </div>
            </div>
            <div class="settings-save-row">
              <span class="settings-save-hint">租户信息变更仅对当前租户生效</span>
              <button class="btn btn-primary" :disabled="savingTenant" @click="saveTenant">
                <Save :size="13" /> {{ savingTenant ? '保存中...' : '保存修改' }}
              </button>
            </div>
          </section>
        </template>

        <!-- 通知偏好 -->
        <template v-else-if="activeTab === 'notifications'">
          <section class="card settings-card">
            <div class="settings-card-head">
              <div>
                <h3>系统通知偏好</h3>
                <p>通知通过站内消息发送，不包含任何知识库正文或模型 Prompt。</p>
              </div>
              <Bell :size="16" style="color: var(--ink-400)" />
            </div>
            <div class="notification-options">
              <div class="notification-option">
                <div>
                  <strong>流水线失败告警</strong>
                  <p>文档在上传、解析、Embedding 或向量入库阶段失败时提醒。</p>
                </div>
                <el-switch v-model="notifications.pipelineFailure" />
              </div>
              <div class="notification-option">
                <div>
                  <strong>安全与权限告警</strong>
                  <p>成员角色变更、敏感知识库访问拒绝或密钥吊销时提醒。</p>
                </div>
                <el-switch v-model="notifications.securityAlert" />
              </div>
              <div class="notification-option">
                <div>
                  <strong>每周使用量摘要</strong>
                  <p>每周一发送租户问答量、Token 与知识库检索趋势摘要。</p>
                </div>
                <el-switch v-model="notifications.weeklyDigest" />
              </div>
              <div class="notification-option">
                <div>
                  <strong>产品更新与版本说明</strong>
                  <p>新版本能力、已知问题与兼容性变更通知。</p>
                </div>
                <el-switch v-model="notifications.productUpdate" />
              </div>
            </div>
            <div class="settings-save-row">
              <span class="settings-save-hint">通知偏好仅影响当前登录账号</span>
              <button class="btn btn-primary" :disabled="savingNotifications" @click="saveNotifications">
                <Save :size="13" /> {{ savingNotifications ? '保存中...' : '保存偏好' }}
              </button>
            </div>
          </section>
        </template>

        <!-- 安全合规 -->
        <template v-else-if="activeTab === 'security'">
          <section class="card settings-card">
            <div class="security-section-title">
              <CheckCircle2 :size="14" style="color: var(--green)" />
              <div>
                <h3>KnowFlow AI v1.0 已实现工程安全能力</h3>
                <p>以下能力已在架构与代码层落地。</p>
              </div>
            </div>
            <div class="security-grid">
              <div class="security-item implemented">
                <Database :size="15" />
                <strong>数据库级 tenant_id 强制隔离</strong>
                <p>所有业务表与 pgvector 查询强制绑定后端 JWT 解析的 tenant_id，防止越权。</p>
              </div>
              <div class="security-item implemented">
                <ShieldCheck :size="15" />
                <strong>RBAC 角色与知识库 ACL</strong>
                <p>支持 Admin / 知识库管理员 / 普通成员三级角色与知识库可见性过滤。</p>
              </div>
              <div class="security-item implemented">
                <KeyRound :size="15" />
                <strong>密钥掩码与服务端托管</strong>
                <p>平台 API Key 落库加密，前端默认脱敏；AI 模型密钥不进入浏览器。</p>
              </div>
              <div class="security-item implemented">
                <Clock :size="15" />
                <strong>操作与流水线审计日志</strong>
                <p>记录文档上传、向量入库失败堆栈、成员角色变更等关键操作。</p>
              </div>
            </div>
          </section>

          <section class="card settings-card">
            <div class="security-section-title">
              <Clock :size="14" style="color: var(--amber)" />
              <div>
                <h3>规划中功能与第三方合规认证</h3>
                <p>Roadmap · 尚未完成认证，不作对外承诺。</p>
              </div>
            </div>
            <div class="roadmap-list">
              <div class="roadmap-row">
                <span>ISO/IEC 27001 信息安全管理体系认证</span>
                <span class="badge badge-amber">规划中 · 认证筹备阶段</span>
              </div>
              <div class="roadmap-row">
                <span>SOC 2 Type II 独立第三方审计报告</span>
                <span class="badge badge-amber">规划中 · 未对外承诺</span>
              </div>
              <div class="roadmap-row">
                <span>公安部信息系统安全等级保护三级备案（等保三级）</span>
                <span class="badge badge-amber">规划中 · 随商业化推进</span>
              </div>
              <div class="roadmap-row">
                <span>跨区域容灾与专属集群 SLA</span>
                <span class="badge badge-amber">规划中</span>
              </div>
            </div>
          </section>

          <div class="notice-banner warning">
            <ShieldAlert :size="14" style="flex: 0 0 auto" />
            <span>
              以上安全说明不构成对第三方的合规承诺。生产部署前必须完成独立安全评估与渗透测试；
              前端角色与租户展示不能替代后端强制校验。
            </span>
          </div>
        </template>

        <!-- 版本规划 -->
        <template v-else>
          <section class="version-hero">
            <div>
              <div class="version-kicker">
                当前部署版本
                <span class="badge" style="background: rgba(255,255,255,0.1); color: #6ee7b7">Internal / Private Preview</span>
              </div>
              <h2>KnowFlow AI v1.0</h2>
              <p>内部研发 / 私有化部署预览版。聚焦多租户 RAG 核心链路、模型解耦与 7 阶段文档处理流水线验证。</p>
            </div>
            <Sparkles :size="38" style="opacity: 0.22" />
          </section>

          <div class="version-grid">
            <section class="card settings-card">
              <div class="version-column-head">
                <span class="badge badge-green">已交付</span>
                <h3>v1.0 核心能力</h3>
              </div>
              <ul class="version-list">
                <li><CheckCircle2 :size="11" /> 多租户数据结构隔离与 RBAC 角色权限校验</li>
                <li><CheckCircle2 :size="11" /> LLM / Embedding / Rerank 三类模型解耦与维度锁定</li>
                <li><CheckCircle2 :size="11" /> 7 阶段文档入库流水线与失败断点重试</li>
                <li><CheckCircle2 :size="11" /> 基于 pgvector 切片的 RAG 全链路轨迹与 SSE 流式问答</li>
                <li><CheckCircle2 :size="11" /> 统一的 Mock / 真实后端可切换 API 层</li>
              </ul>
            </section>

            <section class="card settings-card">
              <div class="version-column-head">
                <span class="badge badge-amber">规划中</span>
                <h3>商业化与平台能力</h3>
              </div>
              <ul class="version-list planned">
                <li><Clock :size="11" /> 团队版 / 企业版多梯度订阅套餐</li>
                <li><Clock :size="11" /> 自动化存储配额熔断与 Token 预付费账单中心</li>
                <li><Clock :size="11" /> 独立专属集群与跨区域容灾 SLA</li>
                <li><Clock :size="11" /> 第三方身份源 SSO / SCIM 自动化成员同步</li>
              </ul>
            </section>
          </div>

          <div class="version-build-note">
            <Server :size="12" />
            <span>前端版本 1.0.0 · API Base URL：<code>{{ apiBaseUrl }}</code></span>
            <span class="mono">{{ mockMode ? 'MOCK_MODE' : 'REAL_API_MODE' }}</span>
          </div>
        </template>
      </main>
    </div>

    <el-dialog
      v-model="showKeyDialog"
      :title="createdSecret ? 'API Key 已生成' : '生成新的租户 API Key'"
      width="560"
      align-center
      :close-on-click-modal="!creatingKey"
      @closed="closeKeyDialog"
    >
      <template v-if="!createdSecret">
        <div class="key-dialog-tenant">
          <KeyRound :size="14" />
          <div>
            <span>密钥将绑定当前租户</span>
            <strong class="mono">{{ auth.currentTenantId }}</strong>
          </div>
        </div>
        <div class="form-field" style="margin-top: 12px">
          <label class="form-label">密钥用途名称</label>
          <el-input v-model="keyName" placeholder="例如：内部 QMS 质量系统集成密钥" maxlength="50" />
        </div>
        <div class="form-field" style="margin-top: 12px">
          <label class="form-label">权限范围</label>
          <el-checkbox-group v-model="keyScopes">
            <el-checkbox value="chat:use">
              AI 对话权限：允许调用 Chat / RAG 问答
            </el-checkbox>
            <el-checkbox value="knowledge:read">
              知识库读取权限：允许读取知识库和文档
            </el-checkbox>
          </el-checkbox-group>
          <small style="font-size: 8px; color: var(--ink-500)">
            至少选择一项；创建后不可修改，需要变更时请吊销并重新创建。
          </small>
        </div>
        <div class="form-field" style="margin-top: 12px">
          <label class="form-label">过期时间（可选）</label>
          <el-date-picker
            v-model="keyExpiresAt"
            type="datetime"
            value-format="YYYY-MM-DDTHH:mm:ssZ"
            placeholder="留空表示永不过期"
            style="width: 100%"
          />
          <small style="font-size: 8px; color: var(--ink-500)">
            留空即永不过期；设置后到期自动失效，不能恢复。
          </small>
        </div>
        <div class="notice-banner info" style="margin-top: 12px">
          <ShieldCheck :size="13" />
          <span>完整 Secret 仅在创建后展示一次，请复制并妥善保管。前端不会持久化完整密钥。</span>
        </div>
      </template>
      <template v-else>
        <div class="secret-success">
          <div class="secret-success-icon"><CheckCircle2 :size="22" /></div>
          <div>
            <strong>{{ createdKeyName }}</strong>
            <p>密钥已生成。关闭后将无法再次查看完整密钥。</p>
          </div>
        </div>
        <div class="secret-box">
          <code>{{ createdSecret }}</code>
          <button @click="copyText(createdSecret, '完整 API Key 已复制')">
            <Copy :size="13" />
          </button>
        </div>
        <div class="notice-banner warning" style="margin-top: 10px">
          <AlertTriangle :size="13" />
          <span>请勿在前端代码、Git 仓库或浏览器 localStorage 中保存完整密钥。</span>
        </div>
      </template>

      <template #footer>
        <el-button v-if="!createdSecret" @click="showKeyDialog = false">取消</el-button>
        <el-button v-if="!createdSecret" type="primary" :loading="creatingKey" @click="createKey">
          生成密钥
        </el-button>
        <el-button v-else type="primary" @click="showKeyDialog = false">我已保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.settings-layout {
  display: grid;
  grid-template-columns: 230px minmax(0, 1fr);
  gap: 18px;
  align-items: start;
}
.settings-nav {
  padding: 8px;
  position: sticky;
  top: 0;
}
.settings-nav-title {
  font-size: 8px;
  font-weight: 600;
  text-transform: uppercase;
  letter-spacing: 0.1em;
  color: var(--ink-400);
  padding: 7px 9px;
}
.settings-nav-item {
  width: 100%;
  border: 0;
  background: transparent;
  border-radius: 7px;
  padding: 8px 9px;
  display: flex;
  align-items: center;
  gap: 7px;
  text-align: left;
  font-size: 9px;
  font-weight: 500;
  color: var(--ink-600);
  margin-bottom: 1px;
}
.settings-nav-item:hover {
  background: #f8fafc;
}
.settings-nav-item.active {
  background: var(--brand-50);
  color: var(--brand-700);
  font-weight: 600;
}
.settings-nav-item svg {
  color: var(--ink-400);
  flex: 0 0 auto;
}
.settings-nav-item.active svg {
  color: var(--brand-600);
}
.settings-nav-foot {
  border-top: 1px solid var(--line-soft);
  margin-top: 7px;
  padding: 9px;
  display: flex;
  flex-direction: column;
  gap: 3px;
  font-size: 7px;
  color: var(--ink-400);
}
.settings-nav-foot .mono {
  color: var(--ink-400);
}
.settings-nav-foot strong {
  font-family: 'JetBrains Mono', monospace;
  font-size: 8px;
  color: var(--ink-600);
  font-weight: 500;
  overflow: hidden;
  text-overflow: ellipsis;
}
.settings-content {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.settings-content-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 15px;
  padding: 2px 1px 4px;
}
.settings-content-head h2 {
  font-size: 16px;
  font-weight: 700;
  color: var(--ink-900);
  letter-spacing: -0.02em;
}
.settings-content-head p {
  margin-top: 3px;
  font-size: 9px;
  color: var(--ink-400);
}
.settings-tab-index {
  font-size: 8px;
  color: var(--ink-300);
  white-space: nowrap;
}
.settings-card {
  padding: 16px;
}
.settings-card-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 13px;
}
.settings-card-head h3 {
  font-size: 11px;
  font-weight: 600;
  color: var(--ink-800);
}
.settings-card-head p {
  margin-top: 3px;
  font-size: 8px;
  color: var(--ink-400);
  line-height: 1.55;
}
.settings-section-label {
  display: flex;
  align-items: flex-start;
  gap: 8px;
}
.step-badge {
  width: 22px;
  height: 22px;
  border-radius: 6px;
  color: #fff;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 8px;
  font-weight: 700;
  flex: 0 0 22px;
}
.step-badge.blue {
  background: var(--brand-600);
}
.step-badge.green {
  background: var(--green);
}
.step-badge.indigo {
  background: var(--indigo);
}
.settings-model-note {
  display: flex;
  align-items: center;
  gap: 5px;
  margin-top: 10px;
  padding-top: 9px;
  border-top: 1px solid var(--line-soft);
  font-size: 8px;
  color: var(--ink-400);
}
.settings-switch-label {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 8px;
  font-weight: 500;
  color: var(--ink-600);
  white-space: nowrap;
}
.settings-table-wrap {
  border: 1px solid var(--line);
  border-radius: 8px;
  overflow: hidden;
}
.settings-save-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding-top: 2px;
}
.settings-save-hint {
  font-size: 8px;
  color: var(--ink-400);
}
.key-masked {
  border: 1px solid var(--line);
  background: #f8fafc;
  border-radius: 4px;
  padding: 2px 5px;
  font-size: 8px;
  color: var(--ink-600);
}
.link-btn.danger {
  color: var(--rose);
}
.link-btn:disabled {
  opacity: 0.5;
}
.api-key-note {
  display: flex;
  align-items: flex-start;
  gap: 5px;
  border-top: 1px solid var(--line-soft);
  margin-top: 11px;
  padding-top: 9px;
  font-size: 8px;
  line-height: 1.7;
  color: var(--ink-400);
}
.api-key-note strong {
  color: var(--ink-600);
}
.tenant-plan-row {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 7px;
  margin-top: 14px;
  border-top: 1px solid var(--line-soft);
  padding-top: 11px;
}
.tenant-plan-row > div {
  border: 1px solid var(--line-soft);
  background: #f8fafc;
  border-radius: 7px;
  padding: 8px;
}
.tenant-plan-row span {
  display: block;
  font-size: 8px;
  color: var(--ink-400);
}
.tenant-plan-row strong {
  display: block;
  margin-top: 3px;
  font-size: 9px;
  color: var(--ink-700);
}
.notification-options {
  border: 1px solid var(--line);
  border-radius: 9px;
  overflow: hidden;
}
.notification-option {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  padding: 11px 12px;
  border-bottom: 1px solid var(--line-soft);
}
.notification-option:last-child {
  border-bottom: 0;
}
.notification-option strong {
  display: block;
  font-size: 9px;
  color: var(--ink-700);
}
.notification-option p {
  margin-top: 2px;
  font-size: 8px;
  color: var(--ink-400);
  line-height: 1.55;
}
.security-section-title {
  display: flex;
  align-items: flex-start;
  gap: 7px;
  border-bottom: 1px solid var(--line-soft);
  padding-bottom: 11px;
  margin-bottom: 11px;
}
.security-section-title h3 {
  font-size: 11px;
  font-weight: 600;
  color: var(--ink-800);
}
.security-section-title p {
  margin-top: 2px;
  font-size: 8px;
  color: var(--ink-400);
}
.security-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px;
}
.security-item {
  border: 1px solid var(--line);
  border-radius: 8px;
  padding: 10px;
}
.security-item.implemented {
  background: rgba(236, 253, 245, 0.45);
  border-color: #a7f3d0;
}
.security-item svg {
  color: var(--green);
  margin-bottom: 5px;
}
.security-item strong {
  display: block;
  font-size: 9px;
  color: var(--ink-800);
}
.security-item p {
  margin-top: 3px;
  font-size: 8px;
  line-height: 1.65;
  color: var(--ink-500);
}
.roadmap-list {
  border: 1px solid #fde68a;
  border-radius: 8px;
  background: rgba(255, 251, 235, 0.5);
  overflow: hidden;
}
.roadmap-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 9px 11px;
  border-bottom: 1px solid rgba(253, 230, 138, 0.65);
  font-size: 9px;
  color: var(--ink-600);
}
.roadmap-row:last-child {
  border-bottom: 0;
}
.version-hero {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 20px;
  background: linear-gradient(135deg, #0f172a, #172554);
  color: #fff;
  border-radius: 12px;
  padding: 20px;
}
.version-kicker {
  display: flex;
  align-items: center;
  gap: 7px;
  color: #93c5fd;
  font-size: 8px;
  font-weight: 600;
  text-transform: uppercase;
  letter-spacing: 0.08em;
}
.version-hero h2 {
  margin-top: 4px;
  font-size: 22px;
  font-weight: 700;
  letter-spacing: -0.03em;
}
.version-hero p {
  max-width: 720px;
  margin-top: 5px;
  font-size: 9px;
  line-height: 1.7;
  color: #94a3b8;
}
.version-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 14px;
}
.version-column-head {
  display: flex;
  align-items: center;
  gap: 7px;
  margin-bottom: 10px;
}
.version-column-head h3 {
  font-size: 10px;
  font-weight: 600;
  color: var(--ink-800);
}
.version-list {
  display: flex;
  flex-direction: column;
  gap: 7px;
  padding: 0;
  margin: 0;
  list-style: none;
}
.version-list li {
  display: flex;
  align-items: flex-start;
  gap: 5px;
  font-size: 8px;
  line-height: 1.6;
  color: var(--ink-600);
}
.version-list li svg {
  color: var(--green);
  flex: 0 0 auto;
  margin-top: 1px;
}
.version-list.planned li svg {
  color: var(--amber);
}
.version-build-note {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
  border: 1px solid var(--line);
  background: #f8fafc;
  border-radius: 7px;
  padding: 8px 10px;
  font-size: 8px;
  color: var(--ink-400);
}
.version-build-note code {
  font-family: 'JetBrains Mono', monospace;
  color: var(--ink-600);
  font-size: 7px;
}
.version-build-note .mono {
  margin-left: auto;
  color: var(--brand-600);
  font-size: 7px;
}
.key-dialog-tenant {
  display: flex;
  align-items: center;
  gap: 8px;
  border: 1px solid var(--line);
  background: #f8fafc;
  border-radius: 8px;
  padding: 9px;
  color: var(--brand-600);
}
.key-dialog-tenant span {
  display: block;
  font-size: 8px;
  color: var(--ink-400);
}
.key-dialog-tenant strong {
  display: block;
  margin-top: 2px;
  font-size: 9px;
  color: var(--ink-700);
}
.secret-success {
  display: flex;
  align-items: center;
  gap: 10px;
}
.secret-success-icon {
  width: 38px;
  height: 38px;
  border-radius: 10px;
  background: var(--green-bg);
  color: var(--green);
  display: flex;
  align-items: center;
  justify-content: center;
  flex: 0 0 38px;
}
.secret-success strong {
  font-size: 11px;
  color: var(--ink-800);
}
.secret-success p {
  margin-top: 2px;
  font-size: 8px;
  color: var(--ink-400);
}
.secret-box {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  border: 1px solid #a7f3d0;
  background: #ecfdf5;
  border-radius: 8px;
  padding: 9px;
  margin-top: 12px;
}
.secret-box code {
  font-family: 'JetBrains Mono', monospace;
  font-size: 9px;
  color: #065f46;
  word-break: break-all;
}
.secret-box button {
  border: 1px solid #a7f3d0;
  background: #fff;
  color: #047857;
  border-radius: 5px;
  padding: 4px 7px;
  flex: 0 0 auto;
}
@media (max-width: 1100px) {
  .settings-layout {
    grid-template-columns: 1fr;
  }
  .settings-nav {
    position: static;
    display: flex;
    align-items: center;
    gap: 2px;
    overflow-x: auto;
    padding: 5px;
  }
  .settings-nav-title,
  .settings-nav-foot {
    display: none;
  }
  .settings-nav-item {
    width: auto;
    white-space: nowrap;
    margin: 0;
    padding: 7px 9px;
  }
  .settings-content-head {
    margin-top: 4px;
  }
}
@media (max-width: 700px) {
  .security-grid,
  .version-grid,
  .tenant-plan-row {
    grid-template-columns: 1fr;
  }
  .settings-card {
    padding: 13px;
  }
  .settings-save-row {
    flex-wrap: wrap;
  }
}
</style>

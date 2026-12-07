<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  Bot,
  Database,
  MessageSquareText,
  Pencil,
  Plus,
  RefreshCw,
  ShieldAlert,
  Sparkles,
  Trash2,
} from 'lucide-vue-next'
import PageHeader from '@/components/base/PageHeader.vue'
import EmptyState from '@/components/base/EmptyState.vue'
import ApplicationFormDialog from '@/components/application/ApplicationFormDialog.vue'
import { applicationApi } from '@/api/modules/application'
import { knowledgeApi } from '@/api/modules/knowledge'
import { settingsApi } from '@/api/modules/settings'
import { getErrorMessage } from '@/api/errors'
import { useAuthStore } from '@/stores/auth'
import { formatNumber } from '@/utils/format'
import type { AiApplication, KnowledgeBase } from '@/types'

const router = useRouter()
const auth = useAuthStore()

const loading = ref(true)
const errorText = ref('')
const applications = ref<AiApplication[]>([])
const knowledgeBases = ref<KnowledgeBase[]>([])
const showForm = ref(false)
const editingApp = ref<AiApplication | null>(null)
const togglingId = ref('')
const llmName = ref('DeepSeek-V3')
const rerankName = ref('BAAI/bge-reranker-v2-m3')

const canManage = computed(() => auth.roleCode !== 'MEMBER')
const publishedCount = computed(
  () => applications.value.filter((app) => app.published).length,
)
const totalCalls = computed(() =>
  applications.value.reduce((sum, app) => sum + app.calls, 0),
)

async function loadData(): Promise<void> {
  loading.value = true
  errorText.value = ''
  try {
    const [apps, kbs, settings] = await Promise.all([
      applicationApi.list(),
      knowledgeApi.list({ pageSize: 100 }),
      settingsApi.getModels().catch(() => null),
    ])
    applications.value = apps
    knowledgeBases.value = kbs.list
    if (settings) {
      llmName.value = settings.llmModel
      rerankName.value = settings.rerankModel
    }
  } catch (error) {
    errorText.value = getErrorMessage(error, 'AI 应用加载失败')
  } finally {
    loading.value = false
  }
}

function openCreate(): void {
  editingApp.value = null
  showForm.value = true
}

function openEdit(app: AiApplication): void {
  editingApp.value = app
  showForm.value = true
}

async function handleTogglePublish(app: AiApplication): Promise<void> {
  togglingId.value = app.id
  try {
    const updated = await applicationApi.togglePublish(app.id)
    const index = applications.value.findIndex((item) => item.id === app.id)
    if (index >= 0) applications.value[index] = updated
    ElMessage.success(updated.published ? `已发布应用「${app.name}」` : `已将「${app.name}」设为草稿`)
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '调整发布状态失败'))
  } finally {
    togglingId.value = ''
  }
}

async function handleDelete(app: AiApplication): Promise<void> {
  try {
    await ElMessageBox.confirm(
      `删除 AI 应用「${app.name}」后，外部接入调用将立即失效，该操作不可恢复。`,
      '确认删除 AI 应用？',
      { confirmButtonText: '确认删除', cancelButtonText: '取消', type: 'warning' },
    )
  } catch {
    return
  }
  try {
    await applicationApi.remove(app.id)
    applications.value = applications.value.filter((item) => item.id !== app.id)
    ElMessage.warning(`已删除 AI 应用「${app.name}」`)
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '删除 AI 应用失败'))
  }
}

function testApp(app: AiApplication): void {
  const kbId = app.boundKbIds[0]
  void router.push({
    name: 'chat',
    query: kbId ? { kb: kbId } : undefined,
  })
}

function handleSaved(app: AiApplication): void {
  const index = applications.value.findIndex((item) => item.id === app.id)
  if (index >= 0) applications.value[index] = app
  else applications.value.unshift(app)
}

onMounted(loadData)
</script>

<template>
  <div class="page-container">
    <PageHeader
      title="AI 应用管理"
      subtitle="独立配置 LLM 答案生成模型与 Rerank 检索重排模型，向量化由关联知识库的 Embedding 模型独立执行。"
    >
      <template #actions>
        <button class="btn btn-secondary" @click="loadData()">
          <RefreshCw :size="13" /> 刷新
        </button>
        <button v-if="canManage" class="btn btn-primary" @click="openCreate">
          <Plus :size="14" /> 创建 AI 应用
        </button>
      </template>
    </PageHeader>

    <div class="app-summary-strip">
      <div class="app-summary-item">
        <span class="summary-icon blue"><Bot :size="14" /></span>
        <div><strong>{{ applications.length }}</strong><span>AI 应用总数</span></div>
      </div>
      <div class="app-summary-item">
        <span class="summary-icon green"><Sparkles :size="14" /></span>
        <div><strong>{{ publishedCount }}</strong><span>已发布应用</span></div>
      </div>
      <div class="app-summary-item">
        <span class="summary-icon indigo"><MessageSquareText :size="14" /></span>
        <div><strong>{{ formatNumber(totalCalls) }}</strong><span>本月累计调用</span></div>
      </div>
      <div class="app-architecture-note">
        <span class="mono">LLM {{ llmName }}</span>
        <span class="mono">Rerank {{ rerankName.split('/').pop() }}</span>
        <span class="badge badge-slate">Embedding 由各知识库独立锁定</span>
      </div>
    </div>

    <div v-if="loading" class="app-grid" style="margin-top: 16px">
      <div v-for="index in 4" :key="index" class="card skeleton" style="height: 278px" />
    </div>

    <div v-else-if="errorText" class="card" style="margin-top: 16px">
      <EmptyState title="AI 应用加载失败" :description="errorText">
        <template #icon><ShieldAlert :size="22" /></template>
        <template #action>
          <button class="btn btn-primary" @click="loadData()">
            <RefreshCw :size="13" /> 重新加载
          </button>
        </template>
      </EmptyState>
    </div>

    <div v-else-if="!applications.length" class="card" style="margin-top: 16px">
      <EmptyState
        title="还没有 AI 应用"
        description="将知识库、LLM 与 Rerank 编排为可直接使用的企业 AI 应用。"
      >
        <template #icon><Bot :size="22" /></template>
        <template #action>
          <button v-if="canManage" class="btn btn-primary" @click="openCreate">
            <Plus :size="13" /> 创建 AI 应用
          </button>
        </template>
      </EmptyState>
    </div>

    <div v-else class="app-grid" style="margin-top: 16px">
      <article v-for="app in applications" :key="app.id" class="app-card">
        <div class="app-card-main">
          <div class="app-card-top">
            <div
              class="app-icon"
              :style="{ background: `linear-gradient(135deg, ${app.iconColor}, #4f46e5)` }"
            >
              <Bot :size="19" />
            </div>
            <div class="app-title-block">
              <div class="app-title-row">
                <h3>{{ app.name }}</h3>
                <span class="badge badge-indigo">{{ app.typeLabel }}</span>
              </div>
              <div class="app-model-tags">
                <span class="model-tag llm mono">LLM: {{ app.llm }}</span>
                <span class="model-tag rerank mono">
                  Rerank: {{ app.rerank === 'none' ? '关闭' : app.rerank.split('/').pop() }}
                </span>
              </div>
            </div>
            <button
              class="publish-pill"
              :class="{ published: app.published }"
              :disabled="!canManage || togglingId === app.id"
              @click="handleTogglePublish(app)"
            >
              <span class="dot" />
              {{ togglingId === app.id ? '更新中' : app.published ? '已发布' : '草稿' }}
            </button>
          </div>

          <p class="app-description">{{ app.description }}</p>

          <div class="app-kb-section">
            <span class="app-kb-label">关联知识库（使用各库锁定的 Embedding 模型）</span>
            <div class="app-kb-list">
              <span v-for="kbName in app.boundKbNames" :key="kbName" class="app-kb-chip">
                <Database :size="9" /> {{ kbName }}
              </span>
              <span v-if="!app.boundKbNames.length" class="badge badge-rose">未关联知识库</span>
            </div>
          </div>
        </div>

        <div class="app-card-footer">
          <span class="app-meta">
            创建于 {{ app.createdAt }} · {{ formatNumber(app.monthlyCalls) }} 次/月
          </span>
          <div class="app-actions">
            <template v-if="canManage">
              <button class="btn btn-sm btn-secondary" @click="openEdit(app)">
                <Pencil :size="10" /> 编排模型
              </button>
              <button class="icon-btn danger" title="删除应用" @click="handleDelete(app)">
                <Trash2 :size="12" />
              </button>
            </template>
            <button class="btn btn-sm btn-soft" @click="testApp(app)">
              测试问答 →
            </button>
          </div>
        </div>
      </article>
    </div>

    <div class="architecture-card">
      <div class="architecture-icon"><Sparkles :size="16" /></div>
      <div>
        <h3>模型职责严格解耦架构（LLM ≠ Embedding ≠ Rerank）</h3>
        <p>
          系统将大语言模型（生成回答）、向量嵌入模型（文本转向量）与重排序模型（召回切片精排）彻底分离。
          更换 LLM 不会影响已有知识库的向量维度与检索索引；Rerank 可按应用粒度独立开关。
        </p>
      </div>
    </div>

    <ApplicationFormDialog
      v-model="showForm"
      :application="editingApp"
      :knowledge-bases="knowledgeBases"
      @saved="handleSaved"
    />
  </div>
</template>

<style scoped>
.app-summary-strip {
  display: flex;
  align-items: stretch;
  gap: 10px;
  flex-wrap: wrap;
}
.app-summary-item {
  flex: 1;
  min-width: 140px;
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 10px;
  padding: 10px 12px;
  display: flex;
  align-items: center;
  gap: 9px;
  box-shadow: var(--card-shadow);
}
.summary-icon {
  width: 30px;
  height: 30px;
  border-radius: 8px;
  display: flex;
  align-items: center;
  justify-content: center;
}
.summary-icon.blue {
  background: var(--brand-50);
  color: var(--brand-600);
}
.summary-icon.green {
  background: var(--green-bg);
  color: var(--green);
}
.summary-icon.indigo {
  background: var(--indigo-bg);
  color: var(--indigo);
}
.app-summary-item strong {
  display: block;
  font-size: 15px;
  color: var(--ink-900);
  line-height: 1;
}
.app-summary-item span {
  display: block;
  margin-top: 4px;
  font-size: 8px;
  color: var(--ink-400);
}
.app-architecture-note {
  flex: 2;
  min-width: 300px;
  background: #f8fafc;
  border: 1px dashed var(--line);
  border-radius: 10px;
  padding: 10px 12px;
  display: flex;
  align-items: center;
  gap: 7px;
  flex-wrap: wrap;
}
.app-architecture-note .mono {
  font-size: 8px;
  color: var(--ink-500);
  border: 1px solid var(--line);
  background: #fff;
  border-radius: 4px;
  padding: 1px 5px;
}
.app-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 16px;
}
.app-card {
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 12px;
  box-shadow: var(--card-shadow);
  overflow: hidden;
  display: flex;
  flex-direction: column;
  transition: all 0.18s ease;
}
.app-card:hover {
  border-color: var(--brand-300);
  box-shadow: var(--card-shadow-hover);
}
.app-card-main {
  padding: 17px;
  flex: 1;
}
.app-card-top {
  display: flex;
  align-items: flex-start;
  gap: 10px;
}
.app-icon {
  width: 42px;
  height: 42px;
  border-radius: 11px;
  color: #fff;
  display: flex;
  align-items: center;
  justify-content: center;
  flex: 0 0 42px;
  box-shadow: 0 5px 12px rgba(37, 99, 235, 0.18);
}
.app-title-block {
  flex: 1;
  min-width: 0;
}
.app-title-row {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}
.app-title-row h3 {
  font-size: 12px;
  font-weight: 700;
  color: var(--ink-900);
}
.app-title-row .badge {
  font-size: 7px;
}
.app-model-tags {
  display: flex;
  align-items: center;
  gap: 4px;
  margin-top: 4px;
  flex-wrap: wrap;
}
.model-tag {
  font-size: 7px;
  border-radius: 3px;
  padding: 1px 4px;
}
.model-tag.llm {
  color: var(--brand-700);
  background: var(--brand-50);
}
.model-tag.rerank {
  color: var(--indigo);
  background: var(--indigo-bg);
}
.publish-pill {
  flex: 0 0 auto;
  border: 1px solid var(--line);
  background: #f8fafc;
  color: var(--ink-500);
  border-radius: 999px;
  padding: 3px 7px;
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 8px;
  font-weight: 500;
}
.publish-pill .dot {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: var(--ink-400);
}
.publish-pill.published {
  border-color: #a7f3d0;
  background: var(--green-bg);
  color: #047857;
}
.publish-pill.published .dot {
  background: #10b981;
}
.app-description {
  margin-top: 11px;
  font-size: 9px;
  line-height: 1.7;
  color: var(--ink-500);
  min-height: 31px;
}
.app-kb-section {
  margin-top: 12px;
  border-top: 1px solid var(--line-soft);
  padding-top: 9px;
}
.app-kb-label {
  display: block;
  font-size: 8px;
  color: var(--ink-400);
  margin-bottom: 5px;
}
.app-kb-list {
  display: flex;
  align-items: center;
  gap: 4px;
  flex-wrap: wrap;
}
.app-kb-chip {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  background: #f1f5f9;
  color: var(--ink-600);
  border-radius: 4px;
  padding: 2px 5px;
  font-size: 8px;
  font-weight: 500;
}
.app-kb-chip svg {
  color: var(--brand-600);
}
.app-card-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  border-top: 1px solid var(--line-soft);
  background: rgba(248, 250, 252, 0.55);
  padding: 8px 13px;
  flex-wrap: wrap;
}
.app-meta {
  font-size: 8px;
  color: var(--ink-400);
}
.app-actions {
  display: flex;
  align-items: center;
  gap: 4px;
}
.icon-btn.danger:hover {
  color: var(--rose);
  background: var(--rose-bg);
}
.architecture-card {
  margin-top: 18px;
  display: flex;
  align-items: flex-start;
  gap: 10px;
  background: linear-gradient(135deg, #0f172a, #172554);
  color: #fff;
  border-radius: 11px;
  padding: 15px;
}
.architecture-icon {
  width: 34px;
  height: 34px;
  border-radius: 9px;
  background: rgba(59, 130, 246, 0.22);
  color: #93c5fd;
  display: flex;
  align-items: center;
  justify-content: center;
  flex: 0 0 34px;
}
.architecture-card h3 {
  font-size: 10px;
  font-weight: 600;
  color: #bfdbfe;
}
.architecture-card p {
  margin-top: 4px;
  max-width: 900px;
  font-size: 8px;
  line-height: 1.7;
  color: #94a3b8;
}
@media (max-width: 900px) {
  .app-grid {
    grid-template-columns: 1fr;
  }
}
</style>

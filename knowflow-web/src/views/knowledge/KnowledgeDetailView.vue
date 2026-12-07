<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  AlertTriangle,
  ArrowLeft,
  ArrowUpRight,
  CheckCircle2,
  Database,
  Eye,
  EyeOff,
  FileText,
  Lock,
  MessageSquareText,
  RefreshCcw,
  RefreshCw,
  RotateCw,
  Search,
  ShieldAlert,
  ShieldCheck,
  Trash2,
  UploadCloud,
} from 'lucide-vue-next'
import FileTypeIcon from '@/components/base/FileTypeIcon.vue'
import PipelineBadge from '@/components/base/PipelineBadge.vue'
import PipelineProgress from '@/components/base/PipelineProgress.vue'
import EmptyState from '@/components/base/EmptyState.vue'
import KnowledgeFormDialog from '@/components/knowledge/KnowledgeFormDialog.vue'
import UploadDialog from '@/components/document/UploadDialog.vue'
import DocumentDrawer from '@/components/document/DocumentDrawer.vue'
import { knowledgeApi } from '@/api/modules/knowledge'
import { documentApi } from '@/api/modules/document'
import { getErrorMessage } from '@/api/errors'
import { useAuthStore } from '@/stores/auth'
import { useAppStore } from '@/stores/app'
import { formatDate, formatNumber } from '@/utils/format'
import type { DocumentFile, DocumentType, KnowledgeBase } from '@/types'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const appStore = useAppStore()

const kbId = computed(() => String(route.params.id || ''))
const loading = ref(true)
const errorText = ref('')
const kb = ref<KnowledgeBase | null>(null)
const documents = ref<DocumentFile[]>([])
const docKeyword = ref('')
const typeFilter = ref<DocumentType | 'ALL'>('ALL')
const showKbForm = ref(false)
const showUpload = ref(false)
const showDocDrawer = ref(false)
const activeDocId = ref('')
const retryingId = ref('')
const deletingId = ref('')
let detailPollTimer: ReturnType<typeof setInterval> | null = null
let detailPolling = false

const filteredDocuments = computed(() => {
  let list = documents.value
  const keyword = docKeyword.value.trim().toLowerCase()
  if (keyword) {
    list = list.filter(
      (doc) =>
        doc.name.toLowerCase().includes(keyword) ||
        doc.uploader.toLowerCase().includes(keyword),
    )
  }
  if (typeFilter.value !== 'ALL') {
    list = list.filter((doc) => doc.type === typeFilter.value)
  }
  return list
})

const searchableCount = computed(() =>
  documents.value.filter((doc) => doc.searchable).length,
)
const failedCount = computed(
  () => documents.value.filter((doc) => doc.stageState === 'failed').length,
)
const runningCount = computed(
  () => documents.value.filter((doc) => doc.stageState === 'running').length,
)
const canManage = computed(() => auth.roleCode !== 'MEMBER')

async function loadData(): Promise<void> {
  loading.value = true
  errorText.value = ''
  try {
    const [detail, docResult] = await Promise.all([
      knowledgeApi.detail(kbId.value),
      documentApi.list({ kbId: kbId.value, pageSize: 200 }),
    ])
    kb.value = detail
    documents.value = docResult.list
  } catch (error) {
    errorText.value = getErrorMessage(error, '知识库详情加载失败')
    kb.value = null
  } finally {
    loading.value = false
    syncDetailPolling()
  }
}

async function refreshRunningDocuments(): Promise<void> {
  if (detailPolling || document.hidden) return
  detailPolling = true
  try {
    const docResult = await documentApi.list({ kbId: kbId.value, pageSize: 200 })
    documents.value = docResult.list
    const detail = await knowledgeApi.detail(kbId.value).catch(() => null)
    if (detail) kb.value = detail
    syncDetailPolling()
  } catch {
    // 保留上一次快照
  } finally {
    detailPolling = false
  }
}

function stopDetailPolling(): void {
  if (!detailPollTimer) return
  clearInterval(detailPollTimer)
  detailPollTimer = null
}

function syncDetailPolling(): void {
  if (documents.value.some((doc) => doc.stageState === 'running')) {
    if (!detailPollTimer) {
      detailPollTimer = setInterval(() => {
        void refreshRunningDocuments()
      }, 1800)
    }
  } else {
    stopDetailPolling()
  }
}

function askAboutKb(): void {
  if (!kb.value) return
  void router.push({ name: 'chat', query: { kb: kb.value.id } })
}

function openDocument(id: string): void {
  activeDocId.value = id
  showDocDrawer.value = true
}

async function handleRetry(doc: DocumentFile): Promise<void> {
  retryingId.value = doc.id
  try {
    await documentApi.retry(doc.id)
    ElMessage.success(`已从第 ${doc.stageStep} 步创建断点重试任务`)
    await loadData()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '断点重试失败'))
  } finally {
    retryingId.value = ''
  }
}

async function handleDeleteDoc(doc: DocumentFile): Promise<void> {
  try {
    await ElMessageBox.confirm(
      `删除《${doc.name}》将同步移除其 ${doc.chunks} 个 pgvector 向量切片，该操作不可恢复。`,
      '确认删除文档？',
      { confirmButtonText: '确认删除', cancelButtonText: '取消', type: 'warning' },
    )
  } catch {
    return
  }
  deletingId.value = doc.id
  try {
    await documentApi.remove(doc.id)
    ElMessage.warning(`已删除《${doc.name}》及其关联向量切片`)
    await Promise.all([loadData(), appStore.loadCounts()])
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '删除文档失败'))
  } finally {
    deletingId.value = ''
  }
}

async function handleUploaded(): Promise<void> {
  await Promise.all([loadData(), appStore.loadCounts()])
}

async function handleKbSaved(saved: KnowledgeBase): Promise<void> {
  kb.value = saved
  await loadData()
}

watch(kbId, () => loadData())
onMounted(loadData)
onBeforeUnmount(stopDetailPolling)
</script>

<template>
  <div class="page-container">
    <div v-if="loading" class="stack">
      <div class="card skeleton" style="height: 170px" />
      <div class="grid-main-side">
        <div class="card skeleton" style="height: 440px" />
        <div class="card skeleton" style="height: 440px" />
      </div>
    </div>

    <div v-else-if="errorText" class="card">
      <EmptyState title="无法打开知识库" :description="errorText">
        <template #icon><ShieldAlert :size="22" /></template>
        <template #action>
          <button class="btn btn-secondary" @click="router.push({ name: 'knowledge-list' })">
            <ArrowLeft :size="13" /> 返回知识库列表
          </button>
        </template>
      </EmptyState>
    </div>

    <template v-else-if="kb">
      <section class="card kb-hero">
        <div class="hero-breadcrumb">
          <button class="breadcrumb-link" @click="router.push({ name: 'knowledge-list' })">
            <ArrowLeft :size="12" /> 知识库管理
          </button>
          <span class="breadcrumb-sep">/</span>
          <span class="breadcrumb-current">{{ kb.name }}</span>
          <div class="hero-tags">
            <span class="tenant-chip">tenant_id: {{ kb.tenantId }}</span>
            <span class="badge badge-blue mono">
              <Lock :size="9" /> {{ kb.embeddingModel }} · {{ kb.pgVectorColumn }}
            </span>
          </div>
        </div>

        <div class="hero-main">
          <div class="hero-copy">
            <div class="hero-title-row">
              <h1>{{ kb.name }}</h1>
              <span class="badge badge-slate">{{ kb.permissionLabel }}</span>
              <span class="badge badge-green"><span class="badge-dot" /> 已就绪</span>
            </div>
            <p>{{ kb.description }}</p>
            <div class="hero-meta">
              <span>可检索文档：<strong class="text-success">{{ searchableCount }} / {{ documents.length }} 份</strong></span>
              <span class="dot">·</span>
              <span>最近更新：<strong>{{ kb.updatedAt }}</strong></span>
              <span class="dot">·</span>
              <span>负责人：<strong>{{ kb.creator }}</strong></span>
            </div>
          </div>

          <div class="hero-actions">
            <button v-if="canManage" class="btn btn-secondary" @click="showKbForm = true">
              <Lock :size="12" style="color: var(--amber)" /> 向量配置
            </button>
            <button class="btn btn-soft" @click="askAboutKb">
              <MessageSquareText :size="13" /> 针对此库提问
            </button>
            <button class="btn btn-primary" @click="showUpload = true">
              <UploadCloud :size="14" /> 上传文档
            </button>
          </div>
        </div>
      </section>

      <div class="grid-main-side" style="margin-top: 20px">
        <section class="card doc-panel">
          <div class="doc-toolbar">
            <div class="doc-search">
              <Search :size="13" />
              <input v-model="docKeyword" type="text" placeholder="搜索当前知识库文档名称或上传人..." />
            </div>
            <div class="type-filters">
              <button
                v-for="type in (['ALL', 'PDF', 'DOCX', 'TXT'] as const)"
                :key="type"
                :class="{ active: typeFilter === type }"
                @click="typeFilter = type"
              >
                {{ type === 'ALL' ? '全部类型' : type }}
              </button>
            </div>
          </div>

          <div class="pipeline-legend">
            <strong>7 阶段入库流水线：</strong>
            <span class="mono">1.上传 → 2.保存 → 3.解析 → 4.切片 → 5.Embedding → 6.入库 →</span>
            <strong class="text-success">7.完成（可检索）</strong>
          </div>

          <div v-if="runningCount || failedCount" class="doc-alert-row">
            <span v-if="runningCount" class="badge badge-amber">{{ runningCount }} 份处理中</span>
            <span v-if="failedCount" class="badge badge-rose">{{ failedCount }} 份需要处理</span>
            <span class="doc-alert-hint">未完成第 7 步的文档不会进入 AI 问答上下文</span>
          </div>

          <div class="table-wrap">
            <table class="data-table">
              <thead>
                <tr>
                  <th>文件名称</th>
                  <th>流水线进度</th>
                  <th>检索状态</th>
                  <th>上传者</th>
                  <th style="text-align: right">操作</th>
                </tr>
              </thead>
              <tbody>
                <tr
                  v-for="doc in filteredDocuments"
                  :key="doc.id"
                  :class="{ 'failed-row': doc.stageState === 'failed' }"
                >
                  <td>
                    <div class="table-file" @click="openDocument(doc.id)">
                      <FileTypeIcon :type="doc.type" />
                      <div style="min-width: 0">
                        <div class="table-file-name">{{ doc.name }}</div>
                        <div class="table-meta">
                          {{ doc.size }} · {{ doc.chunks || 0 }} 切片
                        </div>
                        <div v-if="doc.errorInfo" class="error-code mono">
                          {{ doc.errorInfo.code }}
                        </div>
                      </div>
                    </div>
                  </td>
                  <td>
                    <div style="display: flex; flex-direction: column; gap: 5px; min-width: 150px">
                      <PipelineBadge :state="doc.stageState" :step="doc.stageStep" />
                      <PipelineProgress :doc="doc" />
                    </div>
                  </td>
                  <td>
                    <span v-if="doc.searchable" class="searchable-inline yes">
                      <CheckCircle2 :size="11" /> 可被 AI 检索
                    </span>
                    <span v-else class="searchable-inline no">
                      <EyeOff :size="11" /> 暂不可检索
                    </span>
                  </td>
                  <td>
                    <div style="font-size: 10px; color: var(--ink-700)">{{ doc.uploader }}</div>
                    <div style="font-size: 8px; color: var(--ink-400); margin-top: 2px">
                      {{ doc.uploadedAt.split(' ')[1] || doc.uploadedAt }}
                    </div>
                  </td>
                  <td>
                    <div class="row-actions">
                      <button
                        v-if="doc.stageState === 'failed'"
                        class="btn btn-sm btn-primary"
                        :disabled="retryingId === doc.id"
                        @click="handleRetry(doc)"
                      >
                        <RefreshCw :size="10" :class="{ spin: retryingId === doc.id }" />
                        {{ retryingId === doc.id ? '重试中' : '重试' }}
                      </button>
                      <button class="icon-btn" title="查看流水线详情" @click="openDocument(doc.id)">
                        <Eye :size="13" />
                      </button>
                      <button
                        class="icon-btn danger"
                        title="删除文档"
                        :disabled="deletingId === doc.id"
                        @click="handleDeleteDoc(doc)"
                      >
                        <Trash2 :size="13" />
                      </button>
                    </div>
                  </td>
                </tr>
                <tr v-if="!filteredDocuments.length">
                  <td colspan="5">
                    <EmptyState
                      :title="documents.length ? '没有匹配的文档' : '当前知识库还没有文档'"
                      :description="
                        documents.length
                          ? '调整搜索关键词或文件类型筛选。'
                          : '上传 PDF、Word 或 TXT 文档，启动 7 阶段向量化流水线。'
                      "
                    >
                      <template #icon><FileText :size="22" /></template>
                      <template #action>
                        <button v-if="!documents.length" class="btn btn-primary" @click="showUpload = true">
                          <UploadCloud :size="13" /> 上传文档
                        </button>
                      </template>
                    </EmptyState>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
        </section>

        <aside class="stack">
          <section class="card card-pad">
            <div class="side-head">
              <h3 class="card-title">向量索引与维度锁定</h3>
              <span class="badge badge-amber"><Lock :size="8" /> 维度已锁定</span>
            </div>
            <div class="vector-metrics">
              <div>
                <span>已入库切片总数</span>
                <strong>{{ formatNumber(kb.chunkCount) }}</strong>
                <small>searchable = true</small>
              </div>
              <div>
                <span>pgvector 列定义</span>
                <strong class="mono" style="color: var(--brand-600); font-size: 13px">
                  {{ kb.pgVectorColumn }}
                </strong>
                <small>HNSW 余弦索引</small>
              </div>
            </div>
            <div class="vector-detail">
              <div><span>绑定 Embedding 模型</span><strong class="mono">{{ kb.embeddingModel }}</strong></div>
              <div><span>输出向量维度</span><strong class="mono text-brand">{{ kb.vectorDim }} 维</strong></div>
              <div><span>Chunk Size / Overlap</span><strong class="mono">{{ kb.chunkSize }} / {{ kb.chunkOverlap }}</strong></div>
              <p>为防止不同维度的向量空间错乱，本库禁止直接切换不同维度的 Embedding 模型。</p>
            </div>
            <button v-if="canManage" class="btn btn-secondary" style="width: 100%" @click="showKbForm = true">
              <Lock :size="12" /> 查看向量锁定配置
            </button>
          </section>

          <section class="card card-pad">
            <h3 class="card-title" style="display: flex; align-items: center; gap: 5px">
              <ShieldCheck :size="14" style="color: var(--brand-600)" />
              后端租户与权限校验规则
            </h3>
            <div class="sql-box mono">
              SELECT * FROM document_chunks<br />
              WHERE tenant_id = '{{ kb.tenantId }}'<br />
              &nbsp;&nbsp;AND kb_id = '{{ kb.id }}'<br />
              &nbsp;&nbsp;AND searchable = true;
            </div>
            <p class="guardrail-copy">
              后端从登录态 JWT 解析 <code>tenant_id</code> 与 <code>user_id</code>，
              忽略前端伪造的租户或权限参数。普通成员请求「仅管理员」知识库时将在服务端被拒绝。
            </p>
          </section>

          <section class="card card-pad">
            <div class="side-head">
              <h3 class="card-title">最近入库流水线日志</h3>
              <button class="icon-btn" title="刷新" @click="loadData()">
                <RefreshCcw :size="12" />
              </button>
            </div>
            <div class="log-timeline">
              <div v-for="log in kb.logs" :key="log.id" class="log-item">
                <span class="log-dot" :class="log.type" />
                <div>
                  <span class="log-time">{{ log.time }}</span>
                  <p>{{ log.text }}</p>
                </div>
              </div>
              <EmptyState v-if="!kb.logs.length" title="暂无流水线日志" />
            </div>
          </section>

          <section v-if="failedCount > 0" class="notice-banner warning">
            <AlertTriangle :size="14" style="flex: 0 0 auto" />
            <span>
              当前有 <strong>{{ failedCount }}</strong> 份文档在流水线中失败。打开文档详情可查看错误诊断并从失败步骤断点重试。
            </span>
          </section>
        </aside>
      </div>
    </template>

    <KnowledgeFormDialog
      v-model="showKbForm"
      :knowledge="kb"
      @saved="handleKbSaved"
    />
    <UploadDialog
      v-model="showUpload"
      :default-kb-id="kbId"
      @uploaded="handleUploaded"
    />
    <DocumentDrawer
      v-model="showDocDrawer"
      :document-id="activeDocId"
      @retried="loadData"
    />
  </div>
</template>

<style scoped>
.kb-hero {
  padding: 17px 20px 20px;
}
.hero-breadcrumb {
  display: flex;
  align-items: center;
  gap: 7px;
  flex-wrap: wrap;
  font-size: 9px;
  color: var(--ink-400);
  padding-bottom: 12px;
  border-bottom: 1px solid var(--line-soft);
  margin-bottom: 14px;
}
.breadcrumb-link {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  border: 0;
  background: transparent;
  color: var(--ink-500);
  padding: 0;
  font-size: 9px;
  font-weight: 500;
}
.breadcrumb-link:hover {
  color: var(--brand-600);
}
.breadcrumb-sep {
  color: var(--ink-300);
}
.breadcrumb-current {
  color: var(--ink-800);
  font-weight: 600;
}
.hero-tags {
  display: flex;
  align-items: center;
  gap: 5px;
  margin-left: auto;
}
.hero-main {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 20px;
}
.hero-copy {
  min-width: 0;
  flex: 1;
}
.hero-title-row {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.hero-title-row h1 {
  font-size: 19px;
  font-weight: 700;
  letter-spacing: -0.03em;
  color: var(--ink-900);
}
.hero-copy > p {
  margin-top: 7px;
  max-width: 760px;
  font-size: 10px;
  line-height: 1.7;
  color: var(--ink-500);
}
.hero-meta {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  margin-top: 9px;
  font-size: 9px;
  color: var(--ink-400);
}
.hero-meta strong {
  color: var(--ink-700);
  font-weight: 500;
}
.hero-meta .dot {
  color: var(--ink-300);
}
.hero-actions {
  display: flex;
  align-items: center;
  gap: 7px;
  flex: 0 0 auto;
}
.doc-panel {
  overflow: hidden;
}
.doc-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 12px 14px;
  border-bottom: 1px solid var(--line-soft);
  flex-wrap: wrap;
}
.doc-search {
  display: flex;
  align-items: center;
  gap: 6px;
  height: 30px;
  width: min(280px, 100%);
  border: 1px solid var(--line);
  border-radius: 7px;
  background: #f8fafc;
  padding: 0 8px;
}
.doc-search svg {
  color: var(--ink-400);
}
.doc-search input {
  border: 0;
  outline: none;
  background: transparent;
  font-size: 9px;
  color: var(--ink-700);
  width: 100%;
}
.type-filters {
  display: flex;
  align-items: center;
  gap: 3px;
}
.type-filters button {
  height: 25px;
  border: 0;
  border-radius: 5px;
  background: #f1f5f9;
  color: var(--ink-500);
  padding: 0 8px;
  font-size: 8px;
  font-weight: 500;
}
.type-filters button.active {
  background: var(--brand-600);
  color: #fff;
}
.pipeline-legend {
  display: flex;
  align-items: center;
  gap: 7px;
  overflow-x: auto;
  white-space: nowrap;
  background: rgba(248, 250, 252, 0.9);
  border-bottom: 1px solid var(--line);
  padding: 6px 14px;
  font-size: 8px;
  color: var(--ink-500);
}
.pipeline-legend strong {
  color: var(--ink-700);
}
.doc-alert-row {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 7px 14px;
  border-bottom: 1px solid var(--line-soft);
}
.doc-alert-hint {
  margin-left: auto;
  font-size: 8px;
  color: var(--ink-400);
}
.error-code {
  font-size: 8px;
  color: var(--rose);
  margin-top: 3px;
  max-width: 240px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.searchable-inline {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 9px;
  font-weight: 500;
  white-space: nowrap;
}
.searchable-inline.yes {
  color: #047857;
}
.searchable-inline.no {
  color: var(--ink-400);
}
.row-actions {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 2px;
}
.icon-btn.danger:hover {
  color: var(--rose);
  background: var(--rose-bg);
}
.side-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 11px;
}
.vector-metrics {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 7px;
}
.vector-metrics > div {
  border: 1px solid var(--line);
  border-radius: 8px;
  background: #f8fafc;
  padding: 9px;
}
.vector-metrics span {
  display: block;
  font-size: 8px;
  color: var(--ink-400);
}
.vector-metrics strong {
  display: block;
  font-size: 18px;
  color: var(--ink-900);
  margin-top: 4px;
}
.vector-metrics small {
  display: block;
  font-size: 7px;
  color: var(--green);
  margin-top: 2px;
}
.vector-detail {
  border: 1px solid var(--line-soft);
  background: #f8fafc;
  border-radius: 7px;
  padding: 8px;
  margin: 10px 0;
}
.vector-detail div {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: 8px;
  padding: 3px 0;
}
.vector-detail span {
  color: var(--ink-400);
}
.vector-detail strong {
  color: var(--ink-700);
  font-weight: 500;
}
.vector-detail p {
  border-top: 1px solid var(--line);
  margin-top: 5px;
  padding-top: 5px;
  font-size: 8px;
  line-height: 1.55;
  color: var(--ink-400);
}
.sql-box {
  border: 1px solid var(--line);
  background: #f8fafc;
  border-radius: 7px;
  padding: 9px;
  font-size: 8px;
  line-height: 1.7;
  color: var(--ink-700);
  overflow-x: auto;
}
.guardrail-copy {
  margin-top: 8px;
  font-size: 8px;
  line-height: 1.7;
  color: var(--ink-500);
}
.guardrail-copy code {
  font-family: 'JetBrains Mono', monospace;
  font-size: 7px;
  background: #f1f5f9;
  border-radius: 2px;
  padding: 0 2px;
}
.log-timeline {
  display: flex;
  flex-direction: column;
  gap: 9px;
  position: relative;
  padding-left: 2px;
}
.log-item {
  display: flex;
  gap: 8px;
  position: relative;
}
.log-item:not(:last-child)::before {
  content: '';
  position: absolute;
  left: 4px;
  top: 11px;
  bottom: -13px;
  width: 1px;
  background: var(--line);
}
.log-dot {
  width: 9px;
  height: 9px;
  border-radius: 50%;
  border: 2px solid #fff;
  box-shadow: 0 0 0 1px var(--line);
  flex: 0 0 9px;
  margin-top: 3px;
  background: var(--brand-500);
  z-index: 1;
}
.log-dot.success {
  background: #10b981;
}
.log-dot.processing {
  background: #f59e0b;
}
.log-dot.warning {
  background: #f43f5e;
}
.log-time {
  font-size: 8px;
  color: var(--ink-400);
  font-weight: 500;
}
.log-item p {
  margin-top: 2px;
  font-size: 8px;
  line-height: 1.55;
  color: var(--ink-600);
}
.spin {
  animation: spin 1s linear infinite;
}
@keyframes spin {
  to {
    transform: rotate(360deg);
  }
}
@media (max-width: 980px) {
  .hero-main {
    flex-direction: column;
  }
  .hero-actions {
    flex-wrap: wrap;
  }
}
@media (max-width: 620px) {
  .hero-tags {
    margin-left: 0;
    width: 100%;
  }
  .doc-alert-hint {
    display: none;
  }
}
</style>

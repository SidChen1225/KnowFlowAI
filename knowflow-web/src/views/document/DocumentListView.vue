<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  AlertCircle,
  CheckCircle2,
  FileSearch,
  FileText,
  Filter,
  Loader2,
  RefreshCw,
  RotateCw,
  Search,
  ShieldAlert,
  ShieldCheck,
  Trash2,
  UploadCloud,
  XCircle,
} from 'lucide-vue-next'
import PageHeader from '@/components/base/PageHeader.vue'
import FileTypeIcon from '@/components/base/FileTypeIcon.vue'
import PipelineBadge from '@/components/base/PipelineBadge.vue'
import PipelineProgress from '@/components/base/PipelineProgress.vue'
import EmptyState from '@/components/base/EmptyState.vue'
import UploadDialog from '@/components/document/UploadDialog.vue'
import DocumentDrawer from '@/components/document/DocumentDrawer.vue'
import { documentApi } from '@/api/modules/document'
import { knowledgeApi } from '@/api/modules/knowledge'
import { getErrorMessage } from '@/api/errors'
import { useAppStore } from '@/stores/app'
import type {
  DocumentFile,
  KnowledgeBase,
  PipelineState,
} from '@/types'

const route = useRoute()
const router = useRouter()
const appStore = useAppStore()

const loading = ref(true)
const errorText = ref('')
const documents = ref<DocumentFile[]>([])
const knowledgeBases = ref<KnowledgeBase[]>([])
const keyword = ref('')
const kbFilter = ref('ALL')
const stageFilter = ref<PipelineState | 'ALL'>('ALL')
const showUpload = ref(false)
const showDocDrawer = ref(false)
const activeDocId = ref('')
const retryingId = ref('')
const deletingId = ref('')
let filterTimer: ReturnType<typeof setTimeout> | null = null
let pollTimer: ReturnType<typeof setInterval> | null = null
let polling = false

const completedCount = computed(
  () => documents.value.filter((doc) => doc.stageState === 'completed').length,
)
const runningCount = computed(
  () => documents.value.filter((doc) => doc.stageState === 'running').length,
)
const failedCount = computed(
  () => documents.value.filter((doc) => doc.stageState === 'failed').length,
)
const completedRate = computed(() =>
  documents.value.length
    ? Math.round((completedCount.value / documents.value.length) * 100)
    : 0,
)
const hasActiveFilters = computed(
  () =>
    Boolean(keyword.value.trim()) ||
    kbFilter.value !== 'ALL' ||
    stageFilter.value !== 'ALL',
)

function readQueryFilters(): void {
  const queryKeyword = route.query.keyword
  const queryStage = route.query.stage
  if (typeof queryKeyword === 'string') keyword.value = queryKeyword
  if (
    typeof queryStage === 'string' &&
    ['completed', 'running', 'failed', 'queued'].includes(queryStage)
  ) {
    stageFilter.value = queryStage as PipelineState
  }
}

async function loadData(silent = false): Promise<void> {
  if (!silent) loading.value = true
  errorText.value = ''
  try {
    const [docResult, kbResult] = await Promise.all([
      documentApi.list({
        keyword: keyword.value.trim(),
        kbId: kbFilter.value,
        stageState: stageFilter.value,
        pageSize: 200,
      }),
      knowledgeApi.list({ pageSize: 100 }),
    ])
    documents.value = docResult.list
    knowledgeBases.value = kbResult.list
  } catch (error) {
    errorText.value = getErrorMessage(error, '文档列表加载失败')
  } finally {
    loading.value = false
    syncPolling()
  }
}

async function refreshRunningDocuments(): Promise<void> {
  if (polling || document.hidden) return
  polling = true
  try {
    const result = await documentApi.list({
      keyword: keyword.value.trim(),
      kbId: kbFilter.value,
      stageState: stageFilter.value,
      pageSize: 200,
    })
    documents.value = result.list
    syncPolling()
  } catch {
    // 轮询失败保留上一次状态，下一次继续尝试
  } finally {
    polling = false
  }
}

function startPolling(): void {
  if (pollTimer) return
  pollTimer = setInterval(() => {
    void refreshRunningDocuments()
  }, 1600)
}

function stopPolling(): void {
  if (!pollTimer) return
  clearInterval(pollTimer)
  pollTimer = null
}

function syncPolling(): void {
  if (documents.value.some((doc) => doc.stageState === 'running')) startPolling()
  else stopPolling()
}

function scheduleFilter(): void {
  if (filterTimer) clearTimeout(filterTimer)
  filterTimer = setTimeout(() => loadData(true), 260)
}

watch(keyword, scheduleFilter)
watch([kbFilter, stageFilter], () => loadData(true))
watch(
  () => route.query,
  () => {
    readQueryFilters()
    void loadData(true)
  },
)

function openDocument(id: string): void {
  activeDocId.value = id
  showDocDrawer.value = true
}

async function handleRetry(doc: DocumentFile): Promise<void> {
  retryingId.value = doc.id
  try {
    await documentApi.retry(doc.id)
    ElMessage.success(`已从第 ${doc.stageStep} 步创建断点重试任务`)
    await loadData(true)
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '断点重试失败'))
  } finally {
    retryingId.value = ''
  }
}

async function handleDelete(doc: DocumentFile): Promise<void> {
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
    await Promise.all([loadData(true), appStore.loadCounts()])
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '删除文档失败'))
  } finally {
    deletingId.value = ''
  }
}

async function handleUploaded(): Promise<void> {
  await Promise.all([loadData(true), appStore.loadCounts()])
  syncPolling()
}

function clearFilters(): void {
  keyword.value = ''
  kbFilter.value = 'ALL'
  stageFilter.value = 'ALL'
  void router.replace({ name: 'documents' })
  void loadData(true)
}

onMounted(() => {
  readQueryFilters()
  void loadData()
})

onBeforeUnmount(() => {
  if (filterTimer) clearTimeout(filterTimer)
  stopPolling()
})
</script>

<template>
  <div class="page-container">
    <PageHeader
      title="文档管理"
      subtitle="严格追踪上传 → 保存 → 解析 → 切片 → Embedding → 向量入库 → 处理完成的 7 阶段全链路状态，支持失败诊断与断点重试。"
    >
      <template #actions>
        <button class="btn btn-secondary" @click="loadData()">
          <RefreshCw :size="13" /> 刷新状态
        </button>
        <button class="btn btn-primary" @click="showUpload = true">
          <UploadCloud :size="14" /> 上传新文档
        </button>
      </template>
    </PageHeader>

    <div class="doc-kpi-strip">
      <div class="doc-kpi">
        <span class="doc-kpi-icon blue"><FileText :size="15" /></span>
        <div>
          <strong>{{ documents.length }}</strong>
          <span>当前范围文档</span>
        </div>
      </div>
      <div class="doc-kpi">
        <span class="doc-kpi-icon green"><CheckCircle2 :size="15" /></span>
        <div>
          <strong>{{ completedCount }}</strong>
          <span>已完成（可检索）</span>
        </div>
      </div>
      <div class="doc-kpi">
        <span class="doc-kpi-icon amber"><Loader2 :size="15" /></span>
        <div>
          <strong>{{ runningCount }}</strong>
          <span>流水线执行中</span>
        </div>
      </div>
      <div class="doc-kpi">
        <span class="doc-kpi-icon rose"><XCircle :size="15" /></span>
        <div>
          <strong>{{ failedCount }}</strong>
          <span>阶段失败</span>
        </div>
      </div>
      <div class="doc-health">
        <div class="doc-health-head">
          <span>可检索率</span>
          <strong>{{ completedRate }}%</strong>
        </div>
        <div class="doc-health-bar">
          <span :style="{ width: `${completedRate}%` }" />
        </div>
        <small>仅第 7 步完成的文档可参与 RAG 检索</small>
      </div>
    </div>

    <section class="card filter-bar">
      <div class="doc-search">
        <Search :size="14" />
        <input v-model="keyword" type="text" placeholder="搜索文档名称、上传人或知识库..." />
      </div>
      <div class="filter-divider" />
      <div class="filter-control">
        <span><Filter :size="11" /> 知识库</span>
        <el-select v-model="kbFilter" size="small" style="width: 170px">
          <el-option label="所有授权知识库" value="ALL" />
          <el-option
            v-for="kb in knowledgeBases"
            :key="kb.id"
            :value="kb.id"
            :label="kb.name"
          />
        </el-select>
      </div>
      <div class="filter-control">
        <span>流水线状态</span>
        <el-select v-model="stageFilter" size="small" style="width: 166px">
          <el-option label="全部状态" value="ALL" />
          <el-option label="第 7 步：处理完成" value="completed" />
          <el-option label="流水线执行中" value="running" />
          <el-option label="阶段失败" value="failed" />
        </el-select>
      </div>
      <button v-if="hasActiveFilters" class="clear-filter" @click="clearFilters">重置</button>
    </section>

    <div v-if="loading" class="card" style="margin-top: 16px; padding: 12px">
      <div v-for="index in 6" :key="index" class="skeleton" style="height: 52px; margin-bottom: 7px" />
    </div>

    <div v-else-if="errorText" class="card" style="margin-top: 16px">
      <EmptyState title="文档列表加载失败" :description="errorText">
        <template #icon><ShieldAlert :size="22" /></template>
        <template #action>
          <button class="btn btn-primary" @click="loadData()">
            <RefreshCw :size="13" /> 重新加载
          </button>
        </template>
      </EmptyState>
    </div>

    <section v-else class="card table-card" style="margin-top: 16px">
      <div class="table-card-head">
        <div>
          <h2 class="card-title">文档流水线列表</h2>
          <p class="card-subtitle">未完成第 7 步入库的文档不会进入 AI 问答上下文</p>
        </div>
        <span class="badge badge-slate">{{ documents.length }} 份</span>
      </div>

      <div class="table-wrap">
        <table class="data-table">
          <thead>
            <tr>
              <th>文档名称</th>
              <th>所属知识库</th>
              <th>当前流水线阶段</th>
              <th>检索权限</th>
              <th>上传人 / 时间</th>
              <th style="text-align: right">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr
              v-for="doc in documents"
              :key="doc.id"
              :class="{ 'failed-row': doc.stageState === 'failed' }"
            >
              <td>
                <div class="table-file" @click="openDocument(doc.id)">
                  <FileTypeIcon :type="doc.type" />
                  <div style="min-width: 0">
                    <div class="table-file-name">{{ doc.name }}</div>
                    <div class="table-meta">{{ doc.size }} · {{ doc.chunks }} 个向量切片</div>
                    <div v-if="doc.errorInfo" class="error-code mono">{{ doc.errorInfo.code }}</div>
                  </div>
                </div>
              </td>
              <td>
                <button
                  class="kb-link"
                  @click="router.push({ name: 'knowledge-detail', params: { id: doc.kbId } })"
                >
                  {{ doc.kbName }}
                </button>
              </td>
              <td>
                <div style="display: flex; flex-direction: column; gap: 5px; min-width: 155px">
                  <PipelineBadge :state="doc.stageState" :step="doc.stageStep" />
                  <PipelineProgress :doc="doc" />
                </div>
              </td>
              <td>
                <span v-if="doc.searchable" class="badge badge-green">
                  <ShieldCheck :size="9" /> 已开放检索
                </span>
                <span v-else class="badge badge-slate">
                  <ShieldAlert :size="9" /> 暂不可检索
                </span>
              </td>
              <td>
                <div style="font-size: 10px; color: var(--ink-700); font-weight: 500">
                  {{ doc.uploader }}
                </div>
                <div style="font-size: 8px; color: var(--ink-400); margin-top: 2px">
                  {{ doc.uploadedAt }}
                </div>
              </td>
              <td>
                <div class="row-actions">
                  <button
                    class="row-detail-btn"
                    :class="{ failed: doc.stageState === 'failed' }"
                    @click="openDocument(doc.id)"
                  >
                    {{ doc.stageState === 'failed' ? '失败详情' : '流水线详情' }}
                  </button>
                  <button
                    v-if="doc.stageState === 'failed'"
                    class="btn btn-sm btn-primary"
                    :disabled="retryingId === doc.id"
                    @click="handleRetry(doc)"
                  >
                    <RotateCw :size="10" :class="{ spin: retryingId === doc.id }" />
                    重试
                  </button>
                  <button
                    class="icon-btn danger"
                    title="删除文档"
                    :disabled="deletingId === doc.id"
                    @click="handleDelete(doc)"
                  >
                    <Trash2 :size="13" />
                  </button>
                </div>
              </td>
            </tr>
            <tr v-if="!documents.length">
              <td colspan="6">
                <EmptyState
                  :title="hasActiveFilters ? '没有匹配的文档' : '还没有上传文档'"
                  :description="
                    hasActiveFilters
                      ? '调整搜索关键词或筛选条件后重试。'
                      : '上传 PDF、Word 或 TXT 文档，系统将启动 7 阶段异步向量化流水线。'
                  "
                >
                  <template #icon><FileSearch :size="22" /></template>
                  <template #action>
                    <button v-if="!hasActiveFilters" class="btn btn-primary" @click="showUpload = true">
                      <UploadCloud :size="13" /> 上传新文档
                    </button>
                    <button v-else class="btn btn-secondary" @click="clearFilters">清空筛选</button>
                  </template>
                </EmptyState>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>

    <div class="pipeline-note">
      <span><AlertCircle :size="12" /> 删除文档会同步删除 pgvector 向量切片；操作完成后请重新执行检索验证。</span>
      <span class="mono">数据范围：当前 JWT 租户上下文</span>
    </div>

    <UploadDialog v-model="showUpload" @uploaded="handleUploaded" />
    <DocumentDrawer
      v-model="showDocDrawer"
      :document-id="activeDocId"
      @retried="loadData(true)"
    />
  </div>
</template>

<style scoped>
.doc-kpi-strip {
  display: grid;
  grid-template-columns: repeat(4, minmax(130px, 1fr)) minmax(210px, 1.35fr);
  gap: 10px;
  margin-bottom: 16px;
}
.doc-kpi {
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 10px;
  padding: 11px;
  display: flex;
  align-items: center;
  gap: 9px;
  box-shadow: var(--card-shadow);
}
.doc-kpi-icon {
  width: 30px;
  height: 30px;
  border-radius: 8px;
  display: flex;
  align-items: center;
  justify-content: center;
  flex: 0 0 30px;
}
.doc-kpi-icon.blue {
  background: var(--brand-50);
  color: var(--brand-600);
}
.doc-kpi-icon.green {
  background: var(--green-bg);
  color: var(--green);
}
.doc-kpi-icon.amber {
  background: var(--amber-bg);
  color: var(--amber);
}
.doc-kpi-icon.rose {
  background: var(--rose-bg);
  color: var(--rose);
}
.doc-kpi strong {
  display: block;
  font-size: 17px;
  line-height: 1;
  color: var(--ink-900);
}
.doc-kpi span {
  display: block;
  margin-top: 4px;
  font-size: 8px;
  color: var(--ink-400);
}
.doc-health {
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 10px;
  padding: 10px 12px;
  box-shadow: var(--card-shadow);
}
.doc-health-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 9px;
  color: var(--ink-500);
}
.doc-health-head strong {
  font-size: 14px;
  color: var(--brand-600);
}
.doc-health-bar {
  height: 5px;
  background: var(--line-soft);
  border-radius: 999px;
  overflow: hidden;
  margin: 7px 0 5px;
}
.doc-health-bar span {
  display: block;
  height: 100%;
  border-radius: 999px;
  background: linear-gradient(90deg, var(--brand-500), var(--brand-700));
  transition: width 0.35s ease;
}
.doc-health small {
  font-size: 7px;
  color: var(--ink-400);
}
.filter-bar {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 11px 13px;
  flex-wrap: wrap;
}
.doc-search {
  display: flex;
  align-items: center;
  gap: 7px;
  height: 32px;
  flex: 1;
  min-width: 200px;
  border: 1px solid var(--line);
  border-radius: 7px;
  background: #f8fafc;
  padding: 0 9px;
}
.doc-search:focus-within {
  background: #fff;
  border-color: var(--brand-500);
  box-shadow: 0 0 0 3px rgba(37, 99, 235, 0.08);
}
.doc-search svg {
  color: var(--ink-400);
}
.doc-search input {
  border: 0;
  outline: none;
  background: transparent;
  width: 100%;
  font-size: 10px;
  color: var(--ink-700);
}
.filter-divider {
  width: 1px;
  height: 20px;
  background: var(--line);
}
.filter-control {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 9px;
  color: var(--ink-400);
  white-space: nowrap;
}
.filter-control span {
  display: inline-flex;
  align-items: center;
  gap: 3px;
}
.clear-filter {
  border: 0;
  background: transparent;
  color: var(--brand-600);
  font-size: 9px;
  font-weight: 500;
}
.table-card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 13px 16px;
  border-bottom: 1px solid var(--line-soft);
}
.kb-link {
  border: 0;
  background: transparent;
  color: var(--brand-600);
  font-size: 9px;
  font-weight: 500;
  padding: 0;
  text-align: left;
  max-width: 160px;
  line-height: 1.5;
}
.kb-link:hover {
  text-decoration: underline;
}
.error-code {
  margin-top: 3px;
  color: var(--rose);
  font-size: 8px;
  max-width: 240px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.row-actions {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 4px;
}
.row-detail-btn {
  border: 0;
  background: transparent;
  color: var(--brand-600);
  font-size: 9px;
  font-weight: 500;
  padding: 3px 5px;
  border-radius: 4px;
  white-space: nowrap;
}
.row-detail-btn:hover {
  background: var(--brand-50);
}
.row-detail-btn.failed {
  color: #be123c;
  background: #fff1f2;
  border: 1px solid #fecdd3;
}
.icon-btn.danger:hover {
  color: var(--rose);
  background: var(--rose-bg);
}
.pipeline-note {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 11px 3px;
  color: var(--ink-400);
  font-size: 8px;
}
.pipeline-note span {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}
.spin {
  animation: spin 1s linear infinite;
}
@keyframes spin {
  to {
    transform: rotate(360deg);
  }
}
@media (max-width: 1100px) {
  .doc-kpi-strip {
    grid-template-columns: repeat(2, 1fr);
  }
  .doc-health {
    grid-column: 1 / -1;
  }
}
@media (max-width: 720px) {
  .filter-bar {
    align-items: stretch;
  }
  .filter-divider {
    display: none;
  }
  .filter-control {
    justify-content: space-between;
  }
  .doc-kpi-strip {
    grid-template-columns: 1fr 1fr;
  }
  .pipeline-note .mono {
    display: none;
  }
}
</style>

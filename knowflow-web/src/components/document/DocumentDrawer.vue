<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import {
  AlertOctagon,
  CheckCircle2,
  ChevronRight,
  Circle,
  Clock3,
  FileText,
  Loader2,
  RefreshCw,
  ShieldAlert,
  ShieldCheck,
  XCircle,
} from 'lucide-vue-next'
import { documentApi } from '@/api/modules/document'
import { getErrorMessage } from '@/api/errors'
import { PIPELINE_STAGES } from '@/constants'
import type { DocumentFile } from '@/types'

const props = defineProps<{
  modelValue: boolean
  documentId?: string
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  retried: [id: string]
  deleted: [id: string]
}>()

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value),
})

const loading = ref(false)
const retrying = ref(false)
const doc = ref<DocumentFile | null>(null)
const errorText = ref('')

async function loadDetail(id: string): Promise<void> {
  loading.value = true
  errorText.value = ''
  try {
    doc.value = await documentApi.detail(id)
  } catch (error) {
    errorText.value = getErrorMessage(error, '加载文档详情失败')
  } finally {
    loading.value = false
  }
}

watch(
  () => [props.modelValue, props.documentId] as const,
  ([open, id]) => {
    if (open && id) {
      void loadDetail(id)
    }
    if (!open) {
      doc.value = null
    }
  },
  { immediate: true },
)

type StageStatus = 'done' | 'active' | 'failed' | 'pending'

function stageStatus(step: number): StageStatus {
  if (!doc.value) return 'pending'
  if (doc.value.stageState === 'completed' || step < doc.value.stageStep) return 'done'
  if (step === doc.value.stageStep && doc.value.stageState === 'running') return 'active'
  if (step === doc.value.stageStep && doc.value.stageState === 'failed') return 'failed'
  return 'pending'
}

function stageLabel(step: number): string {
  const status = stageStatus(step)
  if (status === 'done') return '已完成'
  if (status === 'active') return '执行中...'
  if (status === 'failed') return '失败中断'
  return '等待执行'
}

async function handleRetry(): Promise<void> {
  if (!doc.value) return
  retrying.value = true
  try {
    const retried = await documentApi.retry(doc.value.id)
    ElMessage.success(
      `已从第 ${retried.errorInfo?.failedStep || doc.value.stageStep} 步创建断点重试任务`,
    )
    emit('retried', retried.id)
    visible.value = false
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '断点重试失败'))
  } finally {
    retrying.value = false
  }
}
</script>

<template>
  <el-drawer
    v-model="visible"
    size="min(520px, 94vw)"
    :with-header="true"
    destroy-on-close
  >
    <template #header>
      <div class="drawer-heading">
        <div class="drawer-icon"><FileText :size="16" /></div>
        <div style="min-width: 0">
          <h3 class="drawer-title">{{ doc?.name || '文档流水线详情' }}</h3>
          <p class="drawer-subtitle">
            {{ doc ? `所属知识库：${doc.kbName} · 租户 ${doc.tenantId}` : '加载中...' }}
          </p>
        </div>
      </div>
    </template>

    <div v-if="loading" class="drawer-skeleton">
      <div class="skeleton" style="height: 34px; margin-bottom: 12px" />
      <div class="skeleton" style="height: 58px; margin-bottom: 12px" />
      <div v-for="index in 7" :key="index" class="skeleton" style="height: 48px; margin-bottom: 7px" />
    </div>

    <div v-else-if="errorText" class="notice-banner danger">
      <ShieldAlert :size="14" />
      <span>{{ errorText }}</span>
    </div>

    <template v-else-if="doc">
      <div
        class="searchable-status"
        :class="doc.searchable ? 'is-searchable' : 'not-searchable'"
      >
        <div class="searchable-icon">
          <ShieldCheck v-if="doc.searchable" :size="17" />
          <ShieldAlert v-else :size="17" />
        </div>
        <div>
          <strong>
            {{
              doc.searchable
                ? '已开放 AI 检索 (searchable = true)'
                : '暂不可被 AI 检索 (searchable = false)'
            }}
          </strong>
          <p>
            {{
              doc.searchable
                ? '向量已写入 pgvector 并建立 HNSW 索引，可参与 RAG 召回。'
                : '未完成第 7 步的文档不会进入问答上下文。'
            }}
          </p>
        </div>
      </div>

      <div class="doc-summary-grid">
        <div>
          <span>文件格式</span>
          <strong>{{ doc.type }}</strong>
        </div>
        <div>
          <span>文件大小</span>
          <strong>{{ doc.size }}</strong>
        </div>
        <div>
          <span>向量切片</span>
          <strong>{{ doc.chunks }} 个</strong>
        </div>
        <div>
          <span>上传人 / 时间</span>
          <strong style="font-size: 9px">{{ doc.uploader }} · {{ doc.uploadedAt }}</strong>
        </div>
      </div>

      <div v-if="doc.stageState === 'failed' && doc.errorInfo" class="failure-card">
        <div class="failure-head">
          <span>
            <AlertOctagon :size="14" />
            流水线异常诊断（中断于第 {{ doc.errorInfo.failedStep }} 步：{{
              doc.errorInfo.failedStageName
            }}）
          </span>
          <span class="mono">{{ doc.errorInfo.timestamp }}</span>
        </div>
        <div class="failure-code mono">错误码：{{ doc.errorInfo.code }}</div>
        <p class="failure-message">{{ doc.errorInfo.message }}</p>
        <el-button type="primary" size="small" :loading="retrying" @click="handleRetry">
          <RefreshCw v-if="!retrying" :size="12" />
          从第 {{ doc.errorInfo.failedStep }} 步立即重试
        </el-button>
      </div>

      <section class="drawer-section">
        <div class="drawer-section-head">
          <h4>7 阶段文档处理流水线</h4>
          <span class="mono">{{ doc.stageStep }} / 7</span>
        </div>
        <div class="stage-list">
          <div
            v-for="stage in PIPELINE_STAGES"
            :key="stage.step"
            class="stage-row"
            :class="stageStatus(stage.step)"
          >
            <div class="stage-status-icon">
              <CheckCircle2 v-if="stageStatus(stage.step) === 'done'" :size="16" />
              <Loader2
                v-else-if="stageStatus(stage.step) === 'active'"
                :size="16"
                class="spin"
              />
              <XCircle v-else-if="stageStatus(stage.step) === 'failed'" :size="16" />
              <Circle v-else :size="15" />
            </div>
            <div class="stage-copy">
              <strong>第 {{ stage.step }} 步：{{ stage.label }}</strong>
              <p>{{ stage.description }}</p>
            </div>
            <span class="stage-badge">{{ stageLabel(stage.step) }}</span>
          </div>
        </div>
      </section>

      <section class="drawer-section">
        <div class="drawer-section-head">
          <h4>文本切片内容预览</h4>
          <span class="mono">第 {{ doc.samplePage }} 页</span>
        </div>
        <div class="excerpt-box">{{ doc.sampleExcerpt }}</div>
        <div class="excerpt-hint">
          <Clock3 :size="11" /> 预览为 Mock 演示内容，真实切片由后端解析服务返回。
        </div>
      </section>

      <section class="drawer-section">
        <div class="drawer-section-head">
          <h4>检索关键词</h4>
        </div>
        <div class="keyword-list">
          <span v-for="keyword in doc.keywords" :key="keyword" class="badge badge-slate">
            {{ keyword }}
          </span>
        </div>
      </section>

      <div class="drawer-actions">
        <el-button
          v-if="doc.stageState === 'failed'"
          type="primary"
          :loading="retrying"
          @click="handleRetry"
        >
          <RefreshCw v-if="!retrying" :size="12" /> 断点重试
        </el-button>
        <span class="drawer-actions-hint">
          <ChevronRight :size="11" /> 删除操作请在文档列表中确认
        </span>
      </div>
    </template>
  </el-drawer>
</template>

<style scoped>
.drawer-heading {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}
.drawer-icon {
  width: 32px;
  height: 32px;
  border-radius: 8px;
  background: var(--brand-50);
  color: var(--brand-600);
  display: flex;
  align-items: center;
  justify-content: center;
  flex: 0 0 32px;
}
.drawer-title {
  font-size: 13px;
  font-weight: 600;
  color: var(--ink-900);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  max-width: 360px;
}
.drawer-subtitle {
  font-size: 9px;
  color: var(--ink-400);
  margin-top: 2px;
}
.drawer-skeleton {
  padding-top: 10px;
}
.searchable-status {
  display: flex;
  align-items: flex-start;
  gap: 9px;
  border: 1px solid;
  border-radius: 10px;
  padding: 11px;
  margin-bottom: 13px;
}
.searchable-status.is-searchable {
  background: #ecfdf5;
  border-color: #a7f3d0;
  color: #065f46;
}
.searchable-status.not-searchable {
  background: #fffbeb;
  border-color: #fde68a;
  color: #92400e;
}
.searchable-icon {
  flex: 0 0 auto;
}
.searchable-status strong {
  display: block;
  font-size: 10px;
}
.searchable-status p {
  margin-top: 3px;
  font-size: 9px;
  line-height: 1.55;
  opacity: 0.8;
}
.doc-summary-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 7px;
  margin-bottom: 14px;
}
.doc-summary-grid > div {
  background: #f8fafc;
  border: 1px solid var(--line-soft);
  border-radius: 7px;
  padding: 8px 9px;
}
.doc-summary-grid span {
  display: block;
  font-size: 8px;
  color: var(--ink-400);
}
.doc-summary-grid strong {
  display: block;
  margin-top: 2px;
  font-size: 10px;
  color: var(--ink-800);
}
.failure-card {
  border: 1px solid #fecdd3;
  background: #fff1f2;
  border-radius: 10px;
  padding: 11px;
  margin-bottom: 14px;
}
.failure-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 8px;
  color: #9f1239;
  font-size: 10px;
  font-weight: 600;
}
.failure-head span:first-child {
  display: flex;
  align-items: center;
  gap: 5px;
}
.failure-head .mono {
  font-size: 8px;
  font-weight: 400;
  color: #e11d48;
}
.failure-code {
  margin-top: 8px;
  background: #fff;
  border: 1px solid #fecdd3;
  border-radius: 5px;
  padding: 5px 7px;
  font-size: 9px;
  color: #be123c;
}
.failure-message {
  margin: 7px 0 9px;
  font-size: 9px;
  line-height: 1.65;
  color: #9f1239;
}
.drawer-section {
  border-top: 1px solid var(--line-soft);
  padding-top: 13px;
  margin-top: 13px;
}
.drawer-section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 8px;
}
.drawer-section-head h4 {
  font-size: 10px;
  font-weight: 600;
  color: var(--ink-800);
}
.drawer-section-head span {
  font-size: 8px;
  color: var(--ink-400);
}
.stage-list {
  display: flex;
  flex-direction: column;
  gap: 5px;
}
.stage-row {
  display: flex;
  align-items: center;
  gap: 8px;
  border: 1px solid var(--line);
  border-radius: 7px;
  padding: 7px 8px;
  background: #fff;
}
.stage-row.done {
  border-color: #a7f3d0;
  background: rgba(236, 253, 245, 0.5);
  color: var(--ink-800);
}
.stage-row.active {
  border-color: #fcd34d;
  background: #fffbeb;
}
.stage-row.failed {
  border-color: #fecdd3;
  background: #fff1f2;
}
.stage-status-icon {
  width: 18px;
  display: flex;
  align-items: center;
  justify-content: center;
  flex: 0 0 18px;
}
.stage-row.done .stage-status-icon {
  color: #059669;
}
.stage-row.active .stage-status-icon {
  color: #d97706;
}
.stage-row.failed .stage-status-icon {
  color: #e11d48;
}
.stage-row.pending .stage-status-icon {
  color: var(--ink-300);
}
.stage-copy {
  min-width: 0;
  flex: 1;
}
.stage-copy strong {
  display: block;
  font-size: 9px;
  color: var(--ink-700);
}
.stage-copy p {
  margin-top: 1px;
  font-size: 8px;
  color: var(--ink-400);
}
.stage-badge {
  font-size: 8px;
  color: var(--ink-400);
  border: 1px solid var(--line);
  background: #fff;
  border-radius: 4px;
  padding: 2px 5px;
  flex: 0 0 auto;
}
.stage-row.active .stage-badge {
  color: #b45309;
}
.stage-row.failed .stage-badge {
  color: #be123c;
}
.excerpt-box {
  border: 1px solid var(--line);
  background: #f8fafc;
  border-radius: 8px;
  padding: 10px;
  font-size: 9px;
  line-height: 1.8;
  color: var(--ink-600);
}
.excerpt-hint {
  display: flex;
  align-items: center;
  gap: 4px;
  margin-top: 5px;
  font-size: 8px;
  color: var(--ink-400);
}
.keyword-list {
  display: flex;
  flex-wrap: wrap;
  gap: 5px;
}
.drawer-actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  border-top: 1px solid var(--line-soft);
  padding-top: 13px;
  margin-top: 14px;
}
.drawer-actions-hint {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  font-size: 8px;
  color: var(--ink-400);
}
.spin {
  animation: spin 1s linear infinite;
}
@keyframes spin {
  to {
    transform: rotate(360deg);
  }
}
</style>

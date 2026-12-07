<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import {
  AlertTriangle,
  CloudUpload,
  FileUp,
  FlaskConical,
  Loader2,
  Play,
  ShieldCheck,
  X,
} from 'lucide-vue-next'
import { knowledgeApi } from '@/api/modules/knowledge'
import { documentApi } from '@/api/modules/document'
import { USE_MOCK } from '@/config'
import { getErrorMessage } from '@/api/errors'
import { ACCEPTED_FILE_EXTENSIONS, MAX_FILE_SIZE, PIPELINE_STAGES } from '@/constants'
import { formatBytes, formatNumber } from '@/utils/format'
import { validateFile } from '@/utils/validation'
import type { KnowledgeBase } from '@/types'

const props = defineProps<{
  modelValue: boolean
  defaultKbId?: string
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  uploaded: [count: number]
}>()

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value),
})

const fileInput = ref<HTMLInputElement | null>(null)
const knowledgeBases = ref<KnowledgeBase[]>([])
const targetKbId = ref('')
const files = ref<File[]>([])
const dragActive = ref(false)
const uploading = ref(false)
const progress = ref(0)
const simulateFailure = ref(false)
const loadingKbs = ref(false)
const errorText = ref('')

const selectedKb = computed(() =>
  knowledgeBases.value.find((kb) => kb.id === targetKbId.value),
)
const totalBytes = computed(() => files.value.reduce((sum, file) => sum + file.size, 0))

async function loadKnowledgeBases(): Promise<void> {
  loadingKbs.value = true
  errorText.value = ''
  try {
    const result = await knowledgeApi.list({ pageSize: 100, sortBy: 'updatedAt' })
    knowledgeBases.value = result.list
    const preferred = result.list.find((kb) => kb.id === props.defaultKbId)
    targetKbId.value = preferred?.id || result.list[0]?.id || ''
  } catch (error) {
    errorText.value = getErrorMessage(error, '加载知识库失败')
  } finally {
    loadingKbs.value = false
  }
}

function resetState(): void {
  files.value = []
  progress.value = 0
  simulateFailure.value = false
  errorText.value = ''
  uploading.value = false
}

watch(
  () => props.modelValue,
  (open) => {
    if (open) {
      resetState()
      void loadKnowledgeBases()
    }
  },
)

function openFilePicker(): void {
  if (uploading.value) return
  fileInput.value?.click()
}

function addFiles(incoming: File[]): void {
  errorText.value = ''
  const accepted: File[] = []
  for (const file of incoming) {
    const message = validateFile(file)
    if (message) {
      ElMessage.warning(`${file.name}：${message}`)
      continue
    }
    if (files.value.length + accepted.length >= 5) {
      ElMessage.warning('单次最多上传 5 个文件')
      break
    }
    if (files.value.some((item) => item.name === file.name && item.size === file.size)) {
      continue
    }
    accepted.push(file)
  }
  files.value.push(...accepted)
}

function handleFileChange(event: Event): void {
  const target = event.target as HTMLInputElement
  addFiles(Array.from(target.files || []))
  target.value = ''
}

function handleDrop(event: DragEvent): void {
  dragActive.value = false
  if (uploading.value) return
  addFiles(Array.from(event.dataTransfer?.files || []))
}

function removeFile(index: number): void {
  if (uploading.value) return
  files.value.splice(index, 1)
}

async function handleUpload(): Promise<void> {
  if (!targetKbId.value) {
    errorText.value = '请选择目标知识库'
    return
  }
  if (!files.value.length) {
    errorText.value = '请至少选择一个支持的文件'
    return
  }

  uploading.value = true
  progress.value = 0
  errorText.value = ''
  let successCount = 0

  try {
    for (let index = 0; index < files.value.length; index += 1) {
      const file = files.value[index]
      await documentApi.upload({
        kbId: targetKbId.value,
        file,
        simulateFailure: simulateFailure.value,
        onProgress: (percent) => {
          progress.value = Math.round(((index + percent / 100) / files.value.length) * 100)
        },
      })
      successCount += 1
    }
    progress.value = 100
    ElMessage.success(
      `${successCount} 个文件已进入 7 阶段向量化流水线，完成前暂不可被 AI 检索`,
    )
    emit('uploaded', successCount)
    visible.value = false
  } catch (error) {
    errorText.value = getErrorMessage(error, '文件上传失败，请稍后重试')
    ElMessage.error(errorText.value)
  } finally {
    uploading.value = false
  }
}

function handleClose(): void {
  if (!uploading.value) visible.value = false
}
</script>

<template>
  <el-dialog
    v-model="visible"
    width="560"
    :close-on-click-modal="!uploading"
    :close-on-press-escape="!uploading"
    :show-close="!uploading"
    align-center
    destroy-on-close
  >
    <template #header>
      <div class="dialog-heading">
        <div class="dialog-icon"><CloudUpload :size="17" /></div>
        <div>
          <h3>上传企业文档</h3>
          <p>上传成功 ≠ 立即可检索，需完成全部 7 个阶段后才对 AI 问答开放</p>
        </div>
      </div>
    </template>

    <div class="upload-target">
      <label class="form-label">目标知识库（自动继承该库 Embedding 模型与维度）</label>
      <el-select
        v-model="targetKbId"
        :loading="loadingKbs"
        placeholder="请选择目标知识库"
        style="width: 100%"
        :disabled="uploading"
      >
        <el-option
          v-for="kb in knowledgeBases"
          :key="kb.id"
          :value="kb.id"
          :label="kb.name"
        >
          <div class="kb-select-option">
            <span style="min-width: 0; overflow: hidden; text-overflow: ellipsis">
              {{ kb.name }}
            </span>
            <span class="mono">{{ kb.embeddingModel }} · {{ kb.pgVectorColumn }}</span>
          </div>
        </el-option>
      </el-select>
      <p v-if="selectedKb" class="form-hint" style="margin-top: 5px">
        <ShieldCheck :size="10" style="vertical-align: -2px" />
        将写入租户 {{ selectedKb.tenantId }} 的独立对象存储与向量表，权限策略：{{
          selectedKb.permissionLabel
        }}
      </p>
      <div v-if="!loadingKbs && !knowledgeBases.length" class="notice-banner warning" style="margin-top: 8px">
        <AlertTriangle :size="13" />
        <span>当前租户暂无可用知识库，请先创建知识库再上传文档。</span>
      </div>
    </div>

    <div
      class="dropzone"
      :class="{ active: dragActive, disabled: uploading }"
      @click="openFilePicker"
      @dragenter.prevent="dragActive = true"
      @dragover.prevent="dragActive = true"
      @dragleave.prevent="dragActive = false"
      @drop.prevent="handleDrop"
    >
      <input
        ref="fileInput"
        type="file"
        accept=".pdf,.doc,.docx,.txt"
        multiple
        hidden
        @change="handleFileChange"
      />
      <div class="dropzone-icon"><FileUp :size="20" /></div>
      <div class="dropzone-title">点击选择本地文件，或拖拽至此区域</div>
      <div class="dropzone-hint">支持 PDF、DOC、DOCX、TXT，单个文件最大 50MB，单次最多 5 个</div>
    </div>

    <div v-if="files.length" class="staged-files">
      <div v-for="(file, index) in files" :key="`${file.name}-${index}`" class="staged-file">
        <div class="staged-file-icon">
          {{ file.name.split('.').pop()?.toUpperCase() || 'FILE' }}
        </div>
        <div class="staged-file-main">
          <div class="staged-file-name">{{ file.name }}</div>
          <div class="staged-file-meta">
            {{ formatBytes(file.size) }} · 将执行 7 阶段异步处理
          </div>
        </div>
        <span class="badge badge-blue">待上传</span>
        <button class="icon-btn" style="width: 24px; height: 24px" :disabled="uploading" @click.stop="removeFile(index)">
          <X :size="13" />
        </button>
      </div>
      <div class="staged-total">
        共 {{ files.length }} 个文件 · {{ formatBytes(totalBytes) }} · 预计生成
        {{ formatNumber(files.length * 42) }} 个切片（Mock 估算）
      </div>
    </div>

    <div v-if="USE_MOCK" class="mock-option">
      <el-checkbox v-model="simulateFailure" :disabled="uploading">
        <span class="mock-option-title">演练模式：模拟在第 5 步「Embedding」触发超时失败</span>
        <span class="mock-option-hint">用于测试失败诊断与断点重试，仅 Mock 模式可用</span>
      </el-checkbox>
      <FlaskConical :size="15" />
    </div>

    <div v-if="uploading" class="upload-progress">
      <div class="progress-label">
        <span><Loader2 :size="12" class="spin" /> 正在上传至租户隔离对象存储...</span>
        <span class="mono">{{ progress }}%</span>
      </div>
      <el-progress :percentage="progress" :show-text="false" :stroke-width="5" />
    </div>

    <div v-if="errorText" class="notice-banner danger" style="margin-top: 10px">
      <AlertTriangle :size="13" />
      <span>{{ errorText }}</span>
    </div>

    <div class="pipeline-summary">
      <div class="pipeline-summary-head">
        <span>7 阶段异步向量化流水线</span>
        <span class="mono">searchable=false → true</span>
      </div>
      <div class="pipeline-stages">
        <span v-for="stage in PIPELINE_STAGES" :key="stage.step" class="pipeline-stage-chip">
          {{ stage.step }}. {{ stage.label }}
        </span>
      </div>
    </div>

    <template #footer>
      <div class="dialog-footer">
        <span class="dialog-footer-hint">
          <ShieldCheck :size="11" /> 文件类型与大小校验仅是第一层防护
        </span>
        <div style="display: flex; gap: 8px">
          <el-button :disabled="uploading" @click="handleClose">取消</el-button>
          <el-button
            type="primary"
            :loading="uploading"
            :disabled="!files.length || !targetKbId"
            @click="handleUpload"
          >
            <Play v-if="!uploading" :size="12" />
            {{ uploading ? '流水线启动中...' : '上传并启动流水线' }}
          </el-button>
        </div>
      </div>
    </template>
  </el-dialog>
</template>

<style scoped>
.dialog-heading {
  display: flex;
  align-items: center;
  gap: 11px;
}
.dialog-icon {
  width: 34px;
  height: 34px;
  border-radius: 9px;
  background: var(--brand-50);
  color: var(--brand-600);
  display: flex;
  align-items: center;
  justify-content: center;
  flex: 0 0 34px;
}
.dialog-heading h3 {
  font-size: 14px;
  font-weight: 600;
  color: var(--ink-900);
}
.dialog-heading p {
  margin-top: 2px;
  font-size: 9px;
  color: var(--ink-400);
}
.upload-target {
  margin-bottom: 14px;
}
.kb-select-option {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  font-size: 10px;
}
.kb-select-option .mono {
  font-size: 8px;
  color: var(--ink-400);
}
.dropzone {
  border: 2px dashed var(--ink-300);
  background: rgba(248, 250, 252, 0.8);
  border-radius: 12px;
  padding: 22px 16px;
  text-align: center;
  cursor: pointer;
  transition: all 0.15s ease;
}
.dropzone:hover,
.dropzone.active {
  border-color: var(--brand-500);
  background: rgba(239, 246, 255, 0.5);
}
.dropzone.disabled {
  cursor: not-allowed;
  opacity: 0.65;
}
.dropzone-icon {
  width: 40px;
  height: 40px;
  border-radius: 50%;
  background: #fff;
  border: 1px solid var(--line);
  color: var(--brand-600);
  display: flex;
  align-items: center;
  justify-content: center;
  margin: 0 auto 9px;
  box-shadow: var(--card-shadow);
}
.dropzone-title {
  font-size: 11px;
  font-weight: 600;
  color: var(--ink-800);
}
.dropzone-hint {
  font-size: 9px;
  color: var(--ink-400);
  margin-top: 4px;
}
.staged-files {
  margin-top: 12px;
  border: 1px solid var(--line);
  border-radius: 9px;
  overflow: hidden;
}
.staged-file {
  display: flex;
  align-items: center;
  gap: 9px;
  padding: 9px 10px;
  border-bottom: 1px solid var(--line-soft);
}
.staged-file:last-of-type {
  border-bottom: 0;
}
.staged-file-icon {
  width: 30px;
  height: 30px;
  border-radius: 7px;
  background: var(--brand-50);
  color: var(--brand-700);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 7px;
  font-weight: 700;
  flex: 0 0 30px;
}
.staged-file-main {
  min-width: 0;
  flex: 1;
}
.staged-file-name {
  font-size: 10px;
  font-weight: 500;
  color: var(--ink-800);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.staged-file-meta {
  font-size: 8px;
  color: var(--ink-400);
  margin-top: 2px;
}
.staged-total {
  background: #f8fafc;
  padding: 6px 10px;
  font-size: 8px;
  color: var(--ink-400);
  border-top: 1px solid var(--line-soft);
}
.mock-option {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-top: 11px;
  border: 1px solid #fde68a;
  background: rgba(255, 251, 235, 0.8);
  border-radius: 8px;
  padding: 8px 10px;
  color: #b45309;
}
.mock-option :deep(.el-checkbox) {
  height: auto;
  align-items: flex-start;
}
.mock-option :deep(.el-checkbox__label) {
  display: flex;
  flex-direction: column;
  white-space: normal;
  line-height: 1.4;
}
.mock-option-title {
  font-size: 9px;
  font-weight: 600;
  color: #92400e;
}
.mock-option-hint {
  font-size: 8px;
  color: #a16207;
  margin-top: 2px;
}
.upload-progress {
  margin-top: 11px;
  border: 1px solid var(--line);
  border-radius: 8px;
  padding: 9px;
}
.progress-label {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: 9px;
  color: var(--ink-500);
  margin-bottom: 6px;
}
.progress-label span:first-child {
  display: inline-flex;
  align-items: center;
  gap: 5px;
}
.progress-label .mono {
  color: var(--brand-600);
}
.spin {
  animation: spin 1s linear infinite;
}
@keyframes spin {
  to {
    transform: rotate(360deg);
  }
}
.pipeline-summary {
  margin-top: 12px;
  border: 1px solid var(--line);
  background: #f8fafc;
  border-radius: 9px;
  padding: 9px 10px;
}
.pipeline-summary-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: 9px;
  font-weight: 600;
  color: var(--ink-600);
  margin-bottom: 6px;
}
.pipeline-summary-head .mono {
  font-size: 8px;
  color: var(--ink-400);
}
.pipeline-stages {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 4px;
}
.pipeline-stage-chip {
  font-size: 8px;
  color: var(--ink-500);
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 4px;
  padding: 2px 5px;
}
.dialog-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.dialog-footer-hint {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 8px;
  color: var(--ink-400);
}
</style>

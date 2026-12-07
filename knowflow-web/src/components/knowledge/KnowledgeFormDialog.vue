<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { Check, Cpu, Database, Info, Lock, RefreshCcw, ShieldCheck } from 'lucide-vue-next'
import { EMBEDDING_MODELS } from '@/constants'
import { USE_MOCK } from '@/config'
import { knowledgeApi } from '@/api/modules/knowledge'
import { departmentApi } from '@/api/modules/department'
import { getErrorMessage } from '@/api/errors'
import { useAuthStore } from '@/stores/auth'
import type {
  Department,
  EmbeddingModelOption,
  KnowledgeBase,
  KnowledgePayload,
  KnowledgePermission,
} from '@/types'

const props = defineProps<{
  modelValue: boolean
  knowledge?: KnowledgeBase | null
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  saved: [kb: KnowledgeBase]
}>()

const auth = useAuthStore()
const formRef = ref<FormInstance>()
const saving = ref(false)
const reindexing = ref(false)
const models = ref<EmbeddingModelOption[]>([...EMBEDDING_MODELS])
const departments = ref<Department[]>([])

const isEdit = computed(() => Boolean(props.knowledge?.id))
const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value),
})

const form = reactive({
  name: '',
  description: '',
  permission: 'ALL' as KnowledgePermission,
  embeddingModel: 'BAAI/bge-m3',
  chunkSize: 512,
  chunkOverlap: 64,
  departmentIds: [] as string[],
})

const permissionOptions: {
  value: KnowledgePermission
  label: string
  hint: string
}[] = [
  { value: 'ALL', label: '全员可见', hint: '当前租户所有成员' },
  { value: 'DEPARTMENT', label: '仅指定部门', hint: '按部门组授权' },
  { value: 'ADMIN', label: '仅管理员', hint: 'Admin / 知识库管理员' },
]

const selectedModel = computed(
  () => models.value.find((model) => model.id === form.embeddingModel) || models.value[0],
)
const vectorDim = computed(() => (isEdit.value ? props.knowledge?.vectorDim : selectedModel.value?.dimension) || 1024)
const modelIdForEdit = computed(() => props.knowledge?.embeddingModel || '')

const rules: FormRules<typeof form> = {
  name: [
    { required: true, message: '请输入知识库名称', trigger: 'blur' },
    { min: 2, max: 60, message: '名称长度应为 2-60 个字符', trigger: 'blur' },
  ],
  description: [{ max: 500, message: '描述不能超过 500 个字符', trigger: 'blur' }],
  chunkSize: [
    { required: true, message: '请输入切片长度', trigger: 'blur' },
    {
      validator: (_rule, value: number, callback) => {
        if (value < 128 || value > 2048) callback(new Error('Chunk Size 应在 128-2048 之间'))
        else callback()
      },
      trigger: 'blur',
    },
  ],
  chunkOverlap: [
    {
      validator: (_rule, value: number, callback) => {
        if (value < 0 || value > 256) callback(new Error('Overlap 应在 0-256 之间'))
        else if (value >= form.chunkSize) callback(new Error('Overlap 必须小于 Chunk Size'))
        else callback()
      },
      trigger: 'blur',
    },
  ],
}

function resetForm(): void {
  form.name = props.knowledge?.name || ''
  form.description = props.knowledge?.description || ''
  form.permission = props.knowledge?.permission || 'ALL'
  form.embeddingModel = props.knowledge?.embeddingModel || 'BAAI/bge-m3'
  form.chunkSize = props.knowledge?.chunkSize || 512
  form.chunkOverlap = props.knowledge?.chunkOverlap ?? 64
  form.departmentIds = [...(props.knowledge?.departmentIds || [])]
  formRef.value?.clearValidate()
}

async function loadDepartments(): Promise<void> {
  try {
    departments.value = await departmentApi.list()
  } catch {
    departments.value = []
  }
}

async function loadModels(): Promise<void> {
  try {
    models.value = await knowledgeApi.embeddingModels()
    if (!models.value.some((model) => model.id === form.embeddingModel)) {
      form.embeddingModel = models.value[0]?.id || form.embeddingModel
    }
  } catch {
    models.value = [...EMBEDDING_MODELS]
  }
}

watch(
  () => props.modelValue,
  (open) => {
    if (!open) return
    resetForm()
    void loadDepartments()
    if (!isEdit.value) void loadModels()
  },
)

async function handleSave(): Promise<void> {
  if (!formRef.value) return
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return

  saving.value = true
  try {
    const payload: KnowledgePayload = {
      name: form.name.trim(),
      description: form.description.trim(),
      permission: form.permission,
      chunkSize: form.chunkSize,
      chunkOverlap: form.chunkOverlap,
      departmentIds: form.permission === 'DEPARTMENT' ? [...form.departmentIds] : [],
    }
    if (!isEdit.value) {
      payload.embeddingModel = form.embeddingModel
      payload.vectorDim = selectedModel.value?.dimension || 1024
    }
    const kb = isEdit.value
      ? await knowledgeApi.update(props.knowledge!.id, payload)
      : await knowledgeApi.create(payload)
    ElMessage.success(
      isEdit.value
        ? `知识库「${kb.name}」基础信息已更新，向量维度保持锁定`
        : `已创建知识库「${kb.name}」并锁定 ${kb.vectorDim} 维向量`,
    )
    emit('saved', kb)
    visible.value = false
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '保存知识库失败'))
  } finally {
    saving.value = false
  }
}

async function handleReindex(): Promise<void> {
  if (!props.knowledge) return
  try {
    await ElMessageBox.confirm(
      '更换 Embedding 模型或维度会创建 pgvector 影子表，并对全部文档重新执行向量化，期间检索结果可能短暂不一致。是否继续？',
      '重建向量索引',
      {
        confirmButtonText: '创建重建任务',
        cancelButtonText: '取消',
        type: 'warning',
      },
    )
  } catch {
    return
  }
  reindexing.value = true
  try {
    const result = await knowledgeApi.reindex(props.knowledge.id)
    ElMessage.success(result.message)
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '创建重建任务失败'))
  } finally {
    reindexing.value = false
  }
}
</script>

<template>
  <el-dialog
    v-model="visible"
    :width="600"
    :close-on-click-modal="false"
    destroy-on-close
    align-center
  >
    <template #header>
      <div class="dialog-heading">
        <div class="dialog-icon">
          <Database :size="17" />
        </div>
        <div>
          <h3>{{ isEdit ? '知识库设置' : '创建知识库' }}</h3>
          <p>配置访问权限与独立 Embedding 向量模型（与 LLM 推理模型完全解耦）</p>
        </div>
      </div>
    </template>

    <el-form ref="formRef" :model="form" :rules="rules" label-position="top">
      <div class="dialog-tenant-note">
        <span>自动绑定后端租户上下文（不可篡改）</span>
        <code>tenant_id: {{ props.knowledge?.tenantId || auth.currentTenantId }}</code>
      </div>

      <el-form-item label="知识库名称" prop="name">
        <el-input v-model="form.name" placeholder="例如：产品质量与研发规范库" maxlength="60" show-word-limit />
      </el-form-item>

      <el-form-item label="知识库描述" prop="description">
        <el-input
          v-model="form.description"
          type="textarea"
          :rows="3"
          maxlength="500"
          show-word-limit
          placeholder="简要描述该知识库收录的文档范围与适用业务场景..."
        />
      </el-form-item>

      <el-form-item label="访问权限控制 (ACL 策略)">
        <div class="permission-grid">
          <button
            v-for="option in permissionOptions"
            :key="option.value"
            type="button"
            class="permission-option"
            :class="{ active: form.permission === option.value }"
            @click="form.permission = option.value"
          >
            <span class="permission-option-head">
              {{ option.label }}
              <Check v-if="form.permission === option.value" :size="12" />
            </span>
            <span>{{ option.hint }}</span>
          </button>
        </div>
      </el-form-item>

      <el-form-item
        v-if="form.permission === 'DEPARTMENT'"
        label="授权部门"
      >
        <el-select
          v-model="form.departmentIds"
          multiple
          filterable
          style="width: 100%"
          placeholder="选择可访问该知识库的部门"
        >
          <el-option
            v-for="department in departments"
            :key="department.id"
            :value="department.id"
            :label="department.name"
          />
        </el-select>
        <p class="form-hint" style="margin-top: 4px">
          只有所属部门在列表中的成员可以检索；OWNER/ADMIN 始终可见。
        </p>
      </el-form-item>

      <div class="embedding-panel">
        <div class="embedding-head">
          <span><Cpu :size="13" /> Embedding 向量嵌入配置</span>
          <span class="mono vector-badge">vector({{ vectorDim }})</span>
        </div>

        <div v-if="!isEdit" class="embedding-body">
          <label class="form-label">选择 Embedding 模型（决定 pgvector 向量维度）</label>
          <el-select v-model="form.embeddingModel" style="width: 100%" placeholder="选择向量模型">
            <el-option
              v-for="model in models"
              :key="model.id"
              :value="model.id"
              :label="`${model.name}（${model.dimension} 维）`"
            >
              <div class="model-option">
                <span class="mono">{{ model.name }}</span>
                <span class="model-option-meta">
                  {{ model.dimension }} 维
                  <span v-if="model.recommended" class="badge badge-blue">推荐</span>
                </span>
              </div>
            </el-option>
          </el-select>
          <p class="form-hint" style="margin-top: 4px">{{ selectedModel?.description }}</p>

          <div class="dimension-warning">
            <Lock :size="13" />
            <div>
              <strong>维度锁定规则：</strong>
              知识库创建后，pgvector 向量列维度（当前为
              <code>vector({{ vectorDim }})</code>）与 HNSW 索引结构将永久锁定，不可直接切换不同维度的模型复用旧向量。
            </div>
          </div>
        </div>

        <div v-else class="embedding-body">
          <div class="locked-model-card">
            <div class="locked-model-icon"><Lock :size="15" /></div>
            <div style="min-width: 0">
              <strong class="mono">{{ modelIdForEdit }} · {{ vectorDim }} 维</strong>
              <p>pgvector 索引已绑定，禁止直接修改维度以免向量空间不兼容</p>
            </div>
            <span class="badge badge-slate">已锁定</span>
          </div>
          <div class="reindex-row">
            <span>如需更换模型，必须执行全量重建：</span>
            <button type="button" class="link-btn" :disabled="reindexing" @click="handleReindex">
              <RefreshCcw :size="11" />
              {{ reindexing ? '创建任务中...' : '重建向量索引' }}
            </button>
          </div>
        </div>

        <div class="chunk-grid">
          <div>
            <label class="form-label">切片最大长度 (Chunk Size)</label>
            <el-form-item prop="chunkSize" style="margin-bottom: 0">
              <el-input-number v-model="form.chunkSize" :min="128" :max="2048" :step="64" controls-position="right" style="width: 100%" />
            </el-form-item>
          </div>
          <div>
            <label class="form-label">切片重叠长度 (Overlap)</label>
            <el-form-item prop="chunkOverlap" style="margin-bottom: 0">
              <el-input-number v-model="form.chunkOverlap" :min="0" :max="256" :step="16" controls-position="right" style="width: 100%" />
            </el-form-item>
          </div>
        </div>
      </div>

      <div class="dialog-security-line">
        <ShieldCheck :size="12" />
        权限与租户过滤仅用于界面展示，后端必须基于 JWT 再次执行 tenant_id 与 ACL 强制校验。
        <span v-if="USE_MOCK" class="badge badge-amber">Mock</span>
      </div>
    </el-form>

    <template #footer>
      <div class="dialog-footer">
        <span class="dialog-footer-hint"><Info :size="11" /> 保存后写操作将记录审计日志</span>
        <div style="display: flex; gap: 8px">
          <el-button @click="visible = false">取消</el-button>
          <el-button type="primary" :loading="saving" @click="handleSave">
            保存知识库配置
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
.dialog-tenant-note {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  border: 1px solid var(--line);
  background: #f8fafc;
  border-radius: 8px;
  padding: 8px 10px;
  margin-bottom: 16px;
  font-size: 9px;
  color: var(--ink-500);
}
.dialog-tenant-note code {
  font-family: 'JetBrains Mono', monospace;
  color: var(--ink-800);
  font-size: 9px;
  font-weight: 600;
}
.permission-grid {
  width: 100%;
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 8px;
}
.permission-option {
  border: 1px solid var(--line);
  border-radius: 8px;
  background: #fff;
  padding: 9px;
  text-align: left;
  transition: all 0.15s ease;
}
.permission-option:hover {
  border-color: var(--brand-300);
}
.permission-option.active {
  border-color: var(--brand-600);
  background: var(--brand-50);
}
.permission-option-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 4px;
  font-size: 10px;
  font-weight: 600;
  color: var(--ink-800);
}
.permission-option > span:last-child {
  display: block;
  margin-top: 3px;
  font-size: 8px;
  color: var(--ink-400);
}
.embedding-panel {
  border: 1px solid var(--line);
  border-radius: 10px;
  overflow: hidden;
  background: #f8fafc;
  margin-bottom: 14px;
}
.embedding-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 9px 12px;
  border-bottom: 1px solid var(--line);
  background: #f1f5f9;
  font-size: 10px;
  font-weight: 600;
  color: var(--ink-700);
}
.embedding-head span:first-child {
  display: flex;
  align-items: center;
  gap: 5px;
}
.vector-badge {
  color: #fff;
  background: var(--brand-600);
  border-radius: 4px;
  padding: 2px 6px;
  font-size: 9px;
}
.embedding-body {
  padding: 12px;
}
.model-option {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  font-size: 10px;
}
.model-option-meta {
  display: flex;
  align-items: center;
  gap: 6px;
  color: var(--ink-400);
  font-size: 9px;
}
.dimension-warning {
  display: flex;
  align-items: flex-start;
  gap: 7px;
  background: #fffbeb;
  border: 1px solid #fde68a;
  border-radius: 7px;
  padding: 8px;
  margin-top: 8px;
  color: #92400e;
  font-size: 9px;
  line-height: 1.6;
}
.dimension-warning code {
  font-family: 'JetBrains Mono', monospace;
  background: #fef3c7;
  border-radius: 2px;
  padding: 0 2px;
}
.locked-model-card {
  display: flex;
  align-items: center;
  gap: 9px;
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 8px;
  padding: 9px;
}
.locked-model-icon {
  width: 28px;
  height: 28px;
  border-radius: 7px;
  background: #f1f5f9;
  color: #d97706;
  display: flex;
  align-items: center;
  justify-content: center;
  flex: 0 0 28px;
}
.locked-model-card strong {
  display: block;
  font-size: 10px;
  color: var(--ink-800);
}
.locked-model-card p {
  margin-top: 2px;
  font-size: 8px;
  color: var(--ink-400);
}
.locked-model-card .badge {
  margin-left: auto;
  flex: 0 0 auto;
}
.reindex-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 9px 2px 0;
  font-size: 9px;
  color: var(--ink-500);
}
.reindex-row .link-btn {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  color: #b45309;
}
.chunk-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
  padding-top: 11px;
  margin-top: 11px;
  border-top: 1px solid var(--line);
}
.dialog-security-line {
  display: flex;
  align-items: center;
  gap: 5px;
  font-size: 8px;
  line-height: 1.6;
  color: var(--ink-400);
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
@media (max-width: 600px) {
  .permission-grid,
  .chunk-grid {
    grid-template-columns: 1fr;
  }
  .dialog-footer-hint {
    display: none;
  }
}
</style>

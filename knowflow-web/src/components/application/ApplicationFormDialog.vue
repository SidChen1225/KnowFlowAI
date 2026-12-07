<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { Bot, BrainCircuit, Database, Info, Layers3, Sparkles } from 'lucide-vue-next'
import { APP_TYPES, LLM_MODELS, RERANK_MODELS } from '@/constants'
import { applicationApi } from '@/api/modules/application'
import { getErrorMessage } from '@/api/errors'
import type {
  AiApplication,
  ApplicationPayload,
  ApplicationType,
  KnowledgeBase,
} from '@/types'

const props = defineProps<{
  modelValue: boolean
  application?: AiApplication | null
  knowledgeBases: KnowledgeBase[]
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  saved: [app: AiApplication]
}>()

const formRef = ref<FormInstance>()
const saving = ref(false)
const isEdit = computed(() => Boolean(props.application?.id))
const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value),
})

const form = reactive<ApplicationPayload>({
  name: '',
  type: 'KNOWLEDGE_QA',
  description: '',
  boundKbIds: [],
  llm: 'DeepSeek-V3',
  rerank: 'BAAI/bge-reranker-v2-m3',
  published: true,
})

const rules: FormRules<ApplicationPayload> = {
  name: [
    { required: true, message: '请输入应用名称', trigger: 'blur' },
    { min: 2, max: 40, message: '名称长度应为 2-40 个字符', trigger: 'blur' },
  ],
  type: [{ required: true, message: '请选择应用类型', trigger: 'change' }],
  description: [{ max: 300, message: '描述不能超过 300 个字符', trigger: 'blur' }],
  boundKbIds: [
    {
      validator: (_rule, value: string[], callback) => {
        if (!value.length) callback(new Error('请至少关联一个知识库'))
        else callback()
      },
      trigger: 'change',
    },
  ],
  llm: [{ required: true, message: '请选择 LLM 模型', trigger: 'change' }],
}

function resetForm(): void {
  form.name = props.application?.name || ''
  form.type = props.application?.type || 'KNOWLEDGE_QA'
  form.description = props.application?.description || ''
  form.boundKbIds = props.application?.boundKbIds
    ? [...props.application.boundKbIds]
    : props.knowledgeBases.slice(0, 1).map((kb) => kb.id)
  form.llm = props.application?.llm || 'DeepSeek-V3'
  form.rerank = props.application?.rerank || 'BAAI/bge-reranker-v2-m3'
  form.published = props.application?.published ?? true
  formRef.value?.clearValidate()
}

watch(
  () => props.modelValue,
  (open) => {
    if (open) resetForm()
  },
)

async function handleSave(): Promise<void> {
  if (!formRef.value) return
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  saving.value = true
  try {
    const payload: ApplicationPayload = {
      ...form,
      name: form.name.trim(),
      description:
        form.description.trim() || '基于企业知识库的定制化 AI 知识问答应用',
      boundKbIds: [...form.boundKbIds],
    }
    const app = isEdit.value
      ? await applicationApi.update(props.application!.id, payload)
      : await applicationApi.create(payload)
    ElMessage.success(
      isEdit.value ? `AI 应用「${app.name}」配置已更新` : `AI 应用「${app.name}」创建成功`,
    )
    emit('saved', app)
    visible.value = false
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '保存 AI 应用失败'))
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" width="640" align-center :close-on-click-modal="false" destroy-on-close>
    <template #header>
      <div class="dialog-heading">
        <div class="dialog-icon"><Bot :size="17" /></div>
        <div>
          <h3>{{ isEdit ? '编辑 AI 应用' : '创建 AI 应用' }}</h3>
          <p>独立编排 LLM 生成模型与 Rerank 重排模型，向量化由关联知识库的 Embedding 模型独立执行</p>
        </div>
      </div>
    </template>

    <div class="decouple-banner">
      <Layers3 :size="14" />
      <div>
        <strong>模型职责严格解耦：LLM ≠ Embedding ≠ Rerank</strong>
        <p>更换 LLM 不会影响已有知识库的向量维度与检索索引。</p>
      </div>
    </div>

    <el-form ref="formRef" :model="form" :rules="rules" label-position="top">
      <div class="form-grid">
        <el-form-item label="应用名称" prop="name">
          <el-input v-model="form.name" placeholder="例如：企业全库智能问答助手" maxlength="40" />
        </el-form-item>
        <el-form-item label="应用类型" prop="type">
          <el-select v-model="form.type" style="width: 100%">
            <el-option
              v-for="type in APP_TYPES"
              :key="type.value"
              :value="type.value"
              :label="type.label"
            />
          </el-select>
        </el-form-item>
      </div>

      <el-form-item label="应用描述" prop="description">
        <el-input
          v-model="form.description"
          type="textarea"
          :rows="3"
          maxlength="300"
          show-word-limit
          placeholder="描述该应用的适用人群与业务场景..."
        />
      </el-form-item>

      <el-form-item label="关联知识库（使用各库锁定的 Embedding 模型）" prop="boundKbIds">
        <el-select
          v-model="form.boundKbIds"
          multiple
          collapse-tags
          collapse-tags-tooltip
          placeholder="选择授权知识库"
          style="width: 100%"
        >
          <el-option
            v-for="kb in knowledgeBases"
            :key="kb.id"
            :value="kb.id"
            :label="kb.name"
          >
            <div class="kb-option">
              <span><Database :size="11" /> {{ kb.name }}</span>
              <span class="mono">{{ kb.pgVectorColumn }}</span>
            </div>
          </el-option>
        </el-select>
      </el-form-item>

      <div class="model-grid">
        <div class="model-panel">
          <div class="model-panel-head">
            <span><BrainCircuit :size="12" /> 1. LLM 答案生成</span>
            <span class="badge badge-blue">推理</span>
          </div>
          <el-form-item prop="llm" style="margin-bottom: 0">
            <el-select v-model="form.llm" style="width: 100%">
              <el-option
                v-for="model in LLM_MODELS"
                :key="model.id"
                :value="model.id"
                :label="model.name"
              >
                <div class="model-option">
                  <span>{{ model.name }}</span>
                  <small>{{ model.contextWindow }} · {{ model.description }}</small>
                </div>
              </el-option>
            </el-select>
          </el-form-item>
        </div>

        <div class="model-panel">
          <div class="model-panel-head">
            <span><Sparkles :size="12" /> 2. Rerank 检索重排</span>
            <span class="badge badge-indigo">可选</span>
          </div>
          <el-select v-model="form.rerank" style="width: 100%">
            <el-option label="不启用 Rerank" value="none" />
            <el-option
              v-for="model in RERANK_MODELS"
              :key="model.id"
              :value="model.id"
              :label="model.name"
            />
          </el-select>
        </div>
      </div>

      <div class="publish-row">
        <div>
          <strong>保存后立即发布</strong>
          <p>草稿状态仅管理员可见，发布后成员可在 AI 问答中选用。</p>
        </div>
        <el-switch v-model="form.published" />
      </div>

      <div class="dialog-security-line">
        <Info :size="12" />
        模型 API Key 由后端密钥管理服务托管，前端不保存任何 AI API Key。
      </div>
    </el-form>

    <template #footer>
      <div class="dialog-footer">
        <span class="dialog-footer-hint">配置变更将记录到审计日志</span>
        <div style="display: flex; gap: 8px">
          <el-button @click="visible = false">取消</el-button>
          <el-button type="primary" :loading="saving" @click="handleSave">
            {{ isEdit ? '保存配置' : '创建应用' }}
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
  gap: 10px;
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
  font-size: 9px;
  color: var(--ink-400);
  margin-top: 2px;
}
.decouple-banner {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  background: var(--brand-50);
  border: 1px solid var(--brand-200);
  border-radius: 8px;
  padding: 8px 10px;
  color: var(--brand-800);
  margin-bottom: 15px;
}
.decouple-banner strong {
  display: block;
  font-size: 9px;
  font-weight: 600;
}
.decouple-banner p {
  margin-top: 2px;
  font-size: 8px;
  opacity: 0.8;
}
.kb-option {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  font-size: 10px;
}
.kb-option span:first-child {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}
.kb-option .mono {
  color: var(--ink-400);
  font-size: 8px;
}
.model-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
  margin-bottom: 14px;
}
.model-panel {
  border: 1px solid var(--line);
  border-radius: 9px;
  background: #f8fafc;
  padding: 9px;
}
.model-panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
  margin-bottom: 7px;
  font-size: 9px;
  font-weight: 600;
  color: var(--ink-600);
}
.model-panel-head span:first-child {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}
.model-option {
  display: flex;
  flex-direction: column;
  gap: 1px;
}
.model-option small {
  color: var(--ink-400);
  font-size: 8px;
}
.publish-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  border: 1px solid var(--line);
  border-radius: 8px;
  padding: 9px 11px;
  margin-bottom: 12px;
}
.publish-row strong {
  display: block;
  font-size: 9px;
  color: var(--ink-700);
}
.publish-row p {
  margin-top: 2px;
  font-size: 8px;
  color: var(--ink-400);
}
.dialog-security-line {
  display: flex;
  align-items: center;
  gap: 5px;
  font-size: 8px;
  color: var(--ink-400);
  line-height: 1.6;
}
.dialog-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.dialog-footer-hint {
  font-size: 8px;
  color: var(--ink-400);
}
@media (max-width: 600px) {
  .form-grid,
  .model-grid {
    grid-template-columns: 1fr;
  }
}
</style>

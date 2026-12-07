<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { Building2, Plus, RefreshCw } from 'lucide-vue-next'
import { departmentApi } from '@/api/modules/department'
import { getErrorMessage } from '@/api/errors'
import type { Department } from '@/types'

const props = defineProps<{
  modelValue: boolean
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  changed: []
}>()

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value),
})

const loading = ref(false)
const saving = ref(false)
const departments = ref<Department[]>([])
const formRef = ref<FormInstance>()
const form = reactive({ name: '', sortOrder: 0 })

const rules: FormRules<typeof form> = {
  name: [
    { required: true, message: '请输入部门名称', trigger: 'blur' },
    { min: 2, max: 50, message: '部门名称长度应为 2-50 个字符', trigger: 'blur' },
  ],
}

async function load(): Promise<void> {
  loading.value = true
  try {
    departments.value = await departmentApi.list()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '部门列表加载失败'))
  } finally {
    loading.value = false
  }
}

async function create(): Promise<void> {
  if (!formRef.value) return
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  saving.value = true
  try {
    await departmentApi.create(form.name.trim(), undefined, form.sortOrder)
    ElMessage.success('部门已创建')
    form.name = ''
    form.sortOrder = 0
    formRef.value.clearValidate()
    await load()
    emit('changed')
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '创建部门失败'))
  } finally {
    saving.value = false
  }
}

watch(
  () => props.modelValue,
  (open) => {
    if (open) void load()
  },
)
</script>

<template>
  <el-dialog v-model="visible" title="部门管理" width="620" align-center>
    <div class="department-note">
      <Building2 :size="14" />
      <span>部门用于知识库的 DEPARTMENT 可见性授权；成员只能归属一个部门。</span>
    </div>

    <div class="department-create">
      <el-form ref="formRef" :model="form" :rules="rules" inline>
        <el-form-item prop="name">
          <el-input v-model="form.name" placeholder="新部门名称" maxlength="50" />
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="form.sortOrder" :min="0" :max="9999" controls-position="right" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="saving" @click="create">
            <Plus :size="13" /> 创建部门
          </el-button>
        </el-form-item>
      </el-form>
    </div>

    <div class="department-list">
      <div class="department-list-head">
        <strong>现有部门（{{ departments.length }}）</strong>
        <button class="link-btn" :disabled="loading" @click="load">
          <RefreshCw :size="11" /> 刷新
        </button>
      </div>
      <div v-if="loading" class="department-empty">加载中...</div>
      <div v-else-if="!departments.length" class="department-empty">暂无部门，请先创建。</div>
      <div v-else class="department-rows">
        <div v-for="department in departments" :key="department.id" class="department-row">
          <span class="mono">{{ department.id }}</span>
          <strong>{{ department.name }}</strong>
          <span class="badge" :class="department.status === 'ACTIVE' ? 'badge-green' : 'badge-slate'">
            {{ department.status === 'ACTIVE' ? '启用' : '停用' }}
          </span>
        </div>
      </div>
    </div>
  </el-dialog>
</template>

<style scoped>
.department-note {
  display: flex;
  align-items: center;
  gap: 7px;
  padding: 9px 11px;
  margin-bottom: 12px;
  border-radius: 8px;
  background: var(--brand-50, #eef2ff);
  color: var(--ink-600);
  font-size: 9px;
}

.department-create {
  padding: 10px;
  border: 1px solid var(--line);
  border-radius: 8px;
  background: var(--surface-2, #f8fafc);
}

.department-list {
  margin-top: 12px;
}

.department-list-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 7px;
  font-size: 10px;
}

.department-empty {
  padding: 18px;
  text-align: center;
  color: var(--ink-400);
  font-size: 9px;
}

.department-rows {
  display: grid;
  gap: 5px;
}

.department-row {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 7px 9px;
  border: 1px solid var(--line);
  border-radius: 7px;
  font-size: 9px;
}

.department-row .mono {
  color: var(--ink-400);
}

.department-row strong {
  flex: 1;
  font-size: 9px;
}
</style>

<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { Info, Mail, Send, UserPlus } from 'lucide-vue-next'
import { ROLES } from '@/constants'
import { memberApi } from '@/api/modules/member'
import { getErrorMessage } from '@/api/errors'
import { useAuthStore } from '@/stores/auth'
import { emailRules } from '@/utils/validation'
import type { InviteMemberPayload, RoleCode, TenantMember } from '@/types'

const props = defineProps<{
  modelValue: boolean
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  invited: [member: TenantMember]
}>()

const auth = useAuthStore()
const formRef = ref<FormInstance>()
const saving = ref(false)
const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value),
})

const assignableRoles = computed(() => {
  if (auth.roleCode === 'OWNER') {
    return ROLES.filter((role) =>
      ['ADMIN', 'KNOWLEDGE_MANAGER', 'MEMBER'].includes(role.code),
    )
  }
  if (auth.roleCode === 'ADMIN') {
    return ROLES.filter((role) =>
      ['KNOWLEDGE_MANAGER', 'MEMBER'].includes(role.code),
    )
  }
  return []
})

const form = reactive<InviteMemberPayload>({
  name: '',
  email: '',
  department: '',
  roleCode: 'MEMBER',
})

const rules: FormRules<InviteMemberPayload> = {
  name: [{ required: true, message: '请输入成员姓名', trigger: 'blur' }],
  email: emailRules,
  department: [{ required: true, message: '请输入所属部门', trigger: 'blur' }],
  roleCode: [{ required: true, message: '请选择成员角色', trigger: 'change' }],
}

watch(
  () => props.modelValue,
  (open) => {
    if (!open) return
    form.name = ''
    form.email = ''
    form.department = ''
    form.roleCode = 'MEMBER'
    formRef.value?.clearValidate()
  },
)

async function handleSubmit(): Promise<void> {
  if (!formRef.value) return
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  saving.value = true
  try {
    const member = await memberApi.invite({ ...form })
    ElMessage.success(`已向 ${member.name}（${member.email}）发送租户邀请`)
    emit('invited', member)
    visible.value = false
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '邀请成员失败'))
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" width="520" align-center :close-on-click-modal="false" destroy-on-close>
    <template #header>
      <div class="dialog-heading">
        <div class="dialog-icon"><UserPlus :size="17" /></div>
        <div>
          <h3>邀请成员加入租户</h3>
          <p>成员将收到企业邮箱邀请，并自动绑定当前 tenant_id 数据空间</p>
        </div>
      </div>
    </template>

    <div class="tenant-bind">
      <span>当前租户</span>
      <strong>{{ auth.currentTenant?.name }}</strong>
      <code>tenant_id: {{ auth.currentTenantId }}</code>
    </div>

    <el-form ref="formRef" :model="form" :rules="rules" label-position="top">
      <div class="form-grid">
        <el-form-item label="成员姓名" prop="name">
          <el-input v-model="form.name" placeholder="请输入姓名" maxlength="30" />
        </el-form-item>
        <el-form-item label="所属部门" prop="department">
          <el-input v-model="form.department" placeholder="例如：研发中心" maxlength="40" />
        </el-form-item>
      </div>

      <el-form-item label="企业邮箱" prop="email">
        <el-input v-model="form.email" placeholder="name@company.com" clearable>
          <template #prefix><Mail :size="13" /></template>
        </el-input>
      </el-form-item>

      <el-form-item label="成员角色" prop="roleCode">
        <div class="role-choice-grid">
          <button
            v-for="role in assignableRoles"
            :key="role.code"
            type="button"
            class="role-choice"
            :class="{ active: form.roleCode === role.code }"
            @click="form.roleCode = role.code as RoleCode"
          >
            <strong>{{ role.nameZh }}</strong>
            <span>{{ role.description }}</span>
          </button>
        </div>
      </el-form-item>

      <div class="invite-note">
        <Info :size="12" />
        <span>
          邀请链接由后端生成并设置有效期。前端角色选择只影响展示，服务端仍会执行 RBAC 与租户成员校验。
        </span>
      </div>
    </el-form>

    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="saving" @click="handleSubmit">
        <Send v-if="!saving" :size="12" /> 发送邀请
      </el-button>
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
.tenant-bind {
  display: flex;
  align-items: center;
  gap: 7px;
  flex-wrap: wrap;
  border: 1px solid var(--line);
  background: #f8fafc;
  border-radius: 8px;
  padding: 8px 9px;
  margin-bottom: 14px;
  font-size: 9px;
  color: var(--ink-400);
}
.tenant-bind strong {
  color: var(--ink-700);
  font-weight: 600;
}
.tenant-bind code {
  margin-left: auto;
  font-family: 'JetBrains Mono', monospace;
  font-size: 8px;
  color: var(--brand-600);
}
.role-choice-grid {
  width: 100%;
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 6px;
}
.role-choice {
  border: 1px solid var(--line);
  border-radius: 7px;
  background: #fff;
  padding: 8px;
  text-align: left;
  transition: all 0.15s ease;
}
.role-choice:hover {
  border-color: var(--brand-300);
}
.role-choice.active {
  border-color: var(--brand-600);
  background: var(--brand-50);
}
.role-choice strong {
  display: block;
  font-size: 9px;
  color: var(--ink-800);
}
.role-choice span {
  display: block;
  margin-top: 3px;
  font-size: 7px;
  line-height: 1.45;
  color: var(--ink-400);
}
.invite-note {
  display: flex;
  align-items: flex-start;
  gap: 5px;
  font-size: 8px;
  line-height: 1.6;
  color: var(--ink-400);
}
@media (max-width: 560px) {
  .role-choice-grid {
    grid-template-columns: 1fr;
  }
}
</style>

<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import type { FormInstance, FormRules } from 'element-plus'
import { ElMessage } from 'element-plus'
import { ArrowLeft, ArrowRight, Building2, Lock, Mail, UserRound } from 'lucide-vue-next'
import AuthLayout from '@/components/auth/AuthLayout.vue'
import { useAuthStore } from '@/stores/auth'
import { getErrorMessage } from '@/api/errors'
import { emailRules, strongPasswordRules } from '@/utils/validation'
import type { RegisterPayload } from '@/types'

interface RegisterForm extends RegisterPayload {
  confirmPassword: string
  agreement: boolean
}

const router = useRouter()
const auth = useAuthStore()
const formRef = ref<FormInstance>()

const form = reactive<RegisterForm>({
  companyName: '',
  adminName: '',
  email: '',
  password: '',
  confirmPassword: '',
  industry: '',
  agreement: false,
})

const rules: FormRules<RegisterForm> = {
  companyName: [
    { required: true, message: '请输入企业名称', trigger: 'blur' },
    { min: 2, max: 60, message: '企业名称长度应为 2-60 个字符', trigger: 'blur' },
  ],
  adminName: [{ required: true, message: '请输入管理员姓名', trigger: 'blur' }],
  email: emailRules,
  password: strongPasswordRules,
  confirmPassword: [
    { required: true, message: '请再次输入密码', trigger: 'blur' },
    {
      validator: (_rule, value: string, callback) => {
        if (value !== form.password) callback(new Error('两次输入的密码不一致'))
        else callback()
      },
      trigger: 'blur',
    },
  ],
  agreement: [
    {
      validator: (_rule, value: boolean, callback) => {
        if (!value) callback(new Error('请阅读并同意服务条款与企业数据安全约定'))
        else callback()
      },
      trigger: 'change',
    },
  ],
}

async function handleSubmit(): Promise<void> {
  if (!formRef.value) return
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return

  try {
    await auth.register({
      companyName: form.companyName,
      adminName: form.adminName,
      email: form.email,
      password: form.password,
      industry: form.industry,
    })
    ElMessage.success('企业租户空间初始化完成')
    await router.replace({ name: 'dashboard' })
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '租户初始化失败，请稍后重试'))
  }
}
</script>

<template>
  <AuthLayout caption="创建租户即代表您确认拥有该组织的管理授权">
    <div class="auth-form-head">
      <h2>初始化企业租户空间</h2>
      <p>
        为您的组织创建独立隔离的
        <code class="auth-code">tenant_id</code> 空间
      </p>
    </div>

    <el-form
      ref="formRef"
      :model="form"
      :rules="rules"
      label-position="top"
      class="auth-form register-form"
      @keyup.enter="handleSubmit"
    >
      <div class="auth-form-grid">
        <el-form-item label="企业名称" prop="companyName">
          <el-input v-model="form.companyName" placeholder="例如：星辰智能科技有限公司" size="large">
            <template #prefix><Building2 :size="15" /></template>
          </el-input>
        </el-form-item>
        <el-form-item label="所属行业" prop="industry">
          <el-input v-model="form.industry" placeholder="例如：智能制造" size="large" />
        </el-form-item>
      </div>

      <el-form-item label="管理员姓名" prop="adminName">
        <el-input v-model="form.adminName" placeholder="请输入您的真实姓名" size="large">
          <template #prefix><UserRound :size="15" /></template>
        </el-input>
      </el-form-item>

      <el-form-item label="工作邮箱" prop="email">
        <el-input v-model="form.email" placeholder="admin@company.com" size="large" clearable>
          <template #prefix><Mail :size="15" /></template>
        </el-input>
      </el-form-item>

      <div class="auth-form-grid">
        <el-form-item label="登录密码" prop="password">
          <el-input
            v-model="form.password"
            type="password"
            placeholder="至少 8 位，含字母和数字"
            size="large"
            show-password
          >
            <template #prefix><Lock :size="15" /></template>
          </el-input>
        </el-form-item>
        <el-form-item label="确认密码" prop="confirmPassword">
          <el-input
            v-model="form.confirmPassword"
            type="password"
            placeholder="再次输入密码"
            size="large"
            show-password
          >
            <template #prefix><Lock :size="15" /></template>
          </el-input>
        </el-form-item>
      </div>

      <el-form-item prop="agreement" class="agreement-item">
        <el-checkbox v-model="form.agreement">
          我已阅读并同意
          <span class="text-brand">服务条款</span>
          与
          <span class="text-brand">企业数据安全约定</span>
        </el-checkbox>
      </el-form-item>

      <el-button
        type="primary"
        size="large"
        class="auth-submit"
        :loading="auth.loading"
        @click="handleSubmit"
      >
        初始化租户空间并进入
        <ArrowRight v-if="!auth.loading" :size="15" />
      </el-button>
    </el-form>

    <div class="auth-switch">
      <router-link :to="{ name: 'login' }" class="back-link">
        <ArrowLeft :size="13" /> 返回已有账号登录
      </router-link>
    </div>
  </AuthLayout>
</template>

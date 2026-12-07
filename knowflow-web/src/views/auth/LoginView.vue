<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import type { FormInstance, FormRules } from 'element-plus'
import { ElMessage } from 'element-plus'
import { ArrowRight, ChevronRight, Lock, Mail, ShieldCheck } from 'lucide-vue-next'
import AuthLayout from '@/components/auth/AuthLayout.vue'
import { useAuthStore } from '@/stores/auth'
import { USE_MOCK } from '@/config'
import { getErrorMessage } from '@/api/errors'
import { emailRules, passwordRules } from '@/utils/validation'
import type { LoginPayload } from '@/types'

const router = useRouter()
const route = useRoute()
const auth = useAuthStore()

const formRef = ref<FormInstance>()
const form = reactive<LoginPayload>({
  email: USE_MOCK ? 'lin.chen@starlight-tech.cn' : '',
  password: USE_MOCK ? 'Knowflow2026' : '',
  remember: true,
})

const rules: FormRules<LoginPayload> = {
  email: emailRules,
  password: passwordRules,
}

function fillDemoAccount(): void {
  form.email = 'lin.chen@starlight-tech.cn'
  form.password = 'Knowflow2026'
  ElMessage.info('已填入 Mock 演示账号')
}

function handleForgot(): void {
  ElMessage.info('重置密码链接将由后端发送至企业邮箱，请联系租户管理员开通')
}

async function handleSubmit(): Promise<void> {
  if (!formRef.value) return
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return

  try {
    await auth.login({ ...form })
    ElMessage.success('登录成功，已绑定租户上下文')
    const redirect =
      typeof route.query.redirect === 'string' && route.query.redirect.startsWith('/')
        ? route.query.redirect
        : '/dashboard'
    await router.replace(redirect)
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '登录失败，请检查邮箱与密码'))
  }
}
</script>

<template>
  <AuthLayout>
    <div class="auth-form-head">
      <h2>登录企业工作台</h2>
      <p>让企业知识真正被 AI 理解 · 请输入您的工作邮箱</p>
    </div>

    <div v-if="USE_MOCK" class="demo-account-card">
      <div>
        <strong>Mock 演示账号</strong>
        <span class="mono">lin.chen@starlight-tech.cn / Knowflow2026</span>
      </div>
      <button type="button" @click="fillDemoAccount">填入</button>
    </div>

    <el-form
      ref="formRef"
      :model="form"
      :rules="rules"
      label-position="top"
      class="auth-form"
      @keyup.enter="handleSubmit"
    >
      <el-form-item label="企业邮箱" prop="email">
        <el-input v-model="form.email" placeholder="name@company.com" size="large" clearable>
          <template #prefix><Mail :size="15" /></template>
        </el-input>
      </el-form-item>

      <el-form-item prop="password" class="auth-password-item">
        <template #label>
          <div class="auth-label-row">
            <span>登录密码</span>
            <button type="button" class="link-btn" @click="handleForgot">忘记密码？</button>
          </div>
        </template>
        <el-input
          v-model="form.password"
          type="password"
          placeholder="请输入登录密码"
          size="large"
          show-password
        >
          <template #prefix><Lock :size="15" /></template>
        </el-input>
      </el-form-item>

      <div class="auth-form-row">
        <el-checkbox v-model="form.remember">7 天内记住登录状态</el-checkbox>
        <span class="auth-jwt-hint"><ShieldCheck :size="11" /> JWT 租户上下文鉴权</span>
      </div>

      <el-button
        type="primary"
        size="large"
        class="auth-submit"
        :loading="auth.loading"
        @click="handleSubmit"
      >
        登录工作台
        <ArrowRight v-if="!auth.loading" :size="15" />
      </el-button>
    </el-form>

    <div class="auth-switch">
      <span>尚未初始化租户空间？</span>
      <router-link :to="{ name: 'register' }">
        创建企业租户 <ChevronRight :size="13" />
      </router-link>
    </div>

    <div class="auth-security-note">
      登录态仅用于前端界面展示。真实环境的认证、权限与租户隔离必须由后端基于 JWT 强制校验。
    </div>
  </AuthLayout>
</template>

<script setup lang="ts">
import { Sparkles } from 'lucide-vue-next'
import AuthBrandPanel from './AuthBrandPanel.vue'

defineProps<{
  caption?: string
}>()
</script>

<template>
  <div class="auth-page">
    <AuthBrandPanel />

    <section class="auth-form-panel">
      <div class="auth-mobile-brand">
        <div class="auth-logo small"><Sparkles :size="17" /></div>
        <span>KnowFlow AI</span>
      </div>

      <div class="auth-card">
        <slot />
      </div>

      <div class="auth-legal">
        <span>{{ caption || '企业知识安全由租户隔离与后端权限校验共同保障' }}</span>
        <span>v1.0 · 研发预览版</span>
      </div>
    </section>
  </div>
</template>

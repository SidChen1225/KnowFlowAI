<script setup lang="ts">
import { computed } from 'vue'
import { useRouter } from 'vue-router'
import { ArrowLeft, Compass, Sparkles } from 'lucide-vue-next'
import { useAuthStore } from '@/stores/auth'

const router = useRouter()
const auth = useAuthStore()
const target = computed(() => (auth.isAuthenticated ? '/dashboard' : '/login'))
</script>

<template>
  <div class="not-found-page">
    <div class="not-found-glow" />
    <div class="not-found-content">
      <div class="not-found-brand">
        <span class="not-found-logo"><Sparkles :size="17" /></span>
        KnowFlow AI
      </div>
      <div class="not-found-code">404</div>
      <div class="not-found-icon"><Compass :size="22" /></div>
      <h1>页面走丢了</h1>
      <p>你访问的路径不存在，或当前租户上下文中没有对应的页面。</p>
      <div class="not-found-actions">
        <button class="btn btn-secondary" @click="router.back()">
          <ArrowLeft :size="13" /> 返回上一页
        </button>
        <button class="btn btn-primary" @click="router.replace(target)">
          {{ auth.isAuthenticated ? '回到工作台' : '前往登录' }}
        </button>
      </div>
    </div>
  </div>
</template>

<style scoped>
.not-found-page {
  position: relative;
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
  background:
    radial-gradient(circle at 18% 15%, rgba(219, 234, 254, 0.7), transparent 30%),
    #f8fafc;
}
.not-found-glow {
  position: absolute;
  width: 500px;
  height: 500px;
  right: -100px;
  bottom: -180px;
  background: rgba(37, 99, 235, 0.08);
  border-radius: 50%;
  filter: blur(40px);
}
.not-found-content {
  position: relative;
  text-align: center;
  padding: 30px;
  max-width: 430px;
}
.not-found-brand {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  font-size: 12px;
  font-weight: 700;
  color: var(--ink-800);
  margin-bottom: 20px;
}
.not-found-logo {
  width: 30px;
  height: 30px;
  border-radius: 8px;
  background: var(--brand-600);
  color: #fff;
  display: flex;
  align-items: center;
  justify-content: center;
}
.not-found-code {
  font-family: 'JetBrains Mono', monospace;
  font-size: 72px;
  font-weight: 700;
  line-height: 1;
  letter-spacing: -0.08em;
  color: transparent;
  background: linear-gradient(180deg, #bfdbfe, #e2e8f0);
  -webkit-background-clip: text;
  background-clip: text;
}
.not-found-icon {
  width: 46px;
  height: 46px;
  border-radius: 13px;
  background: #fff;
  border: 1px solid var(--line);
  color: var(--brand-600);
  display: flex;
  align-items: center;
  justify-content: center;
  margin: -10px auto 12px;
  box-shadow: var(--card-shadow);
}
.not-found-content h1 {
  font-size: 20px;
  font-weight: 700;
  color: var(--ink-900);
}
.not-found-content p {
  margin-top: 6px;
  font-size: 10px;
  line-height: 1.7;
  color: var(--ink-500);
}
.not-found-actions {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  margin-top: 20px;
}
</style>

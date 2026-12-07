<script setup lang="ts">
import { onBeforeUnmount, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '@/stores/auth'

const router = useRouter()
const auth = useAuthStore()

function handleUnauthorized(): void {
  auth.clearSession()
  ElMessage.warning('登录状态已失效，请重新登录')
  void router.replace({
    name: 'login',
    query: { redirect: router.currentRoute.value.fullPath },
  })
}

onMounted(() => {
  window.addEventListener('knowflow:unauthorized', handleUnauthorized)
})

onBeforeUnmount(() => {
  window.removeEventListener('knowflow:unauthorized', handleUnauthorized)
})
</script>

<template>
  <router-view v-slot="{ Component }">
    <component :is="Component" />
  </router-view>
</template>

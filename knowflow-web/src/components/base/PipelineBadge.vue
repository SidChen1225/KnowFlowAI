<script setup lang="ts">
import { computed } from 'vue'
import { CheckCircle2, CircleDashed, Loader2, XCircle } from 'lucide-vue-next'
import type { DocumentFile } from '@/types'

const props = defineProps<{
  state: DocumentFile['stageState']
  step?: number
}>()

const config = computed(() => {
  if (props.state === 'completed') {
    return { label: `第 7 步 · 已完成`, className: 'badge-green', icon: CheckCircle2, spin: false }
  }
  if (props.state === 'failed') {
    return {
      label: `第 ${props.step || '?'} 步 · 失败`,
      className: 'badge-rose',
      icon: XCircle,
      spin: false,
    }
  }
  if (props.state === 'running') {
    return {
      label: `第 ${props.step || '?'} 步 · 执行中`,
      className: 'badge-amber',
      icon: Loader2,
      spin: true,
    }
  }
  return { label: '等待执行', className: 'badge-slate', icon: CircleDashed, spin: false }
})
</script>

<template>
  <span class="badge" :class="config.className">
    <component :is="config.icon" :size="10" :class="{ spin: config.spin }" />
    {{ config.label }}
  </span>
</template>

<style scoped>
.spin {
  animation: spin 1s linear infinite;
}
@keyframes spin {
  to {
    transform: rotate(360deg);
  }
}
</style>

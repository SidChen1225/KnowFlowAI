<script setup lang="ts">
import { useAuthStore } from '@/stores/auth'

withDefaults(
  defineProps<{
    title: string
    subtitle?: string
    showTenant?: boolean
    showRole?: boolean
  }>(),
  {
    subtitle: '',
    showTenant: true,
    showRole: false,
  },
)

const auth = useAuthStore()
</script>

<template>
  <header class="page-header">
    <div>
      <div class="page-title-row">
        <h1 class="page-title">{{ title }}</h1>
        <span v-if="showTenant" class="tenant-chip">tenant_id: {{ auth.currentTenantId }}</span>
        <span v-if="showRole" class="role-chip">角色视角：{{ auth.currentRole.nameZh }}</span>
      </div>
      <p v-if="subtitle" class="page-subtitle">{{ subtitle }}</p>
    </div>
    <div v-if="$slots.actions" class="page-actions">
      <slot name="actions" />
    </div>
  </header>
</template>

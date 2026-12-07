<script setup lang="ts">
import { Inbox } from 'lucide-vue-next'

withDefaults(
  defineProps<{
    title?: string
    description?: string
  }>(),
  {
    title: '暂无数据',
    description: '',
  },
)
</script>

<template>
  <div class="empty-state">
    <div class="empty-icon">
      <slot name="icon">
        <Inbox :size="22" />
      </slot>
    </div>
    <div class="empty-title">{{ title }}</div>
    <p v-if="description" class="empty-desc">{{ description }}</p>
    <div v-if="$slots.action" style="margin-top: 14px">
      <slot name="action" />
    </div>
  </div>
</template>

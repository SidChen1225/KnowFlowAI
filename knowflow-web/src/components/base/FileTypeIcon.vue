<script setup lang="ts">
import type { DocumentType } from '@/types'

const props = withDefaults(
  defineProps<{
    type: DocumentType
    size?: 'sm' | 'md' | 'lg'
  }>(),
  { size: 'md' },
)

const className = `file-icon ${props.type.toLowerCase()} ${props.size === 'sm' ? 'sm' : ''}`
const label = props.type
</script>

<template>
  <span :class="className">{{ label }}</span>
</template>

<style scoped>
.file-icon.sm {
  width: 24px;
  height: 24px;
  flex-basis: 24px;
  border-radius: 6px;
  font-size: 7px;
}
</style>

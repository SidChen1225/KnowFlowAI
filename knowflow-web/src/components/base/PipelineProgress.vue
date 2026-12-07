<script setup lang="ts">
import { computed } from 'vue'
import type { DocumentFile } from '@/types'

const props = defineProps<{
  doc: DocumentFile
}>()

const steps = computed(() =>
  Array.from({ length: 7 }, (_, index) => {
    const step = index + 1
    let status: 'done' | 'active' | 'failed' | 'pending' = 'pending'
    if (props.doc.stageState === 'completed' || step < props.doc.stageStep) status = 'done'
    else if (step === props.doc.stageStep && props.doc.stageState === 'running') status = 'active'
    else if (step === props.doc.stageStep && props.doc.stageState === 'failed') status = 'failed'
    return { step, status }
  }),
)
</script>

<template>
  <div class="pipeline-progress" :title="`第 ${doc.stageStep} / 7 步`">
    <span
      v-for="item in steps"
      :key="item.step"
      class="pipeline-segment"
      :class="item.status"
    />
    <span class="pipeline-caption mono">{{ doc.stageStep }}/7</span>
  </div>
</template>

<style scoped>
.pipeline-progress {
  display: flex;
  align-items: center;
  gap: 3px;
  min-width: 150px;
}
.pipeline-segment {
  width: 14px;
  height: 3px;
  border-radius: 999px;
  background: #e2e8f0;
}
.pipeline-segment.done {
  background: #10b981;
}
.pipeline-segment.active {
  background: #f59e0b;
  animation: pulse 1.6s ease-in-out infinite;
}
.pipeline-segment.failed {
  background: #e11d48;
}
.pipeline-caption {
  margin-left: 3px;
  font-size: 9px;
  color: var(--ink-400);
}
@keyframes pulse {
  50% {
    opacity: 0.4;
  }
}
</style>

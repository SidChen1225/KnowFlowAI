<script setup lang="ts">
import { ArrowUpRight, BookOpenCheck } from 'lucide-vue-next'
import type { Citation } from '@/types'

defineProps<{
  citation: Citation
}>()

defineEmits<{
  select: [citation: Citation]
}>()
</script>

<template>
  <button class="citation-card" @click="$emit('select', citation)">
    <div class="citation-head">
      <span class="citation-title">
        <span class="citation-index">{{ citation.index }}</span>
        <BookOpenCheck :size="11" />
        <span class="citation-doc">{{ citation.docName }}</span>
      </span>
      <span class="citation-score">{{ citation.rerankScore }}</span>
    </div>
    <p class="citation-snippet">{{ citation.snippet }}</p>
    <div class="citation-foot">
      <span>{{ citation.page }} · 向量粗排 {{ citation.vectorScore }}</span>
      <span class="citation-link">查看原切片 <ArrowUpRight :size="10" /></span>
    </div>
  </button>
</template>

<style scoped>
.citation-card {
  width: 100%;
  text-align: left;
  border: 1px solid var(--line);
  background: #fff;
  border-radius: 9px;
  padding: 9px;
  transition: all 0.15s ease;
}
.citation-card:hover {
  border-color: var(--brand-400);
  box-shadow: var(--card-shadow);
}
.citation-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 7px;
  margin-bottom: 5px;
}
.citation-title {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  color: var(--brand-700);
  font-size: 9px;
  font-weight: 600;
  min-width: 0;
}
.citation-index {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  background: var(--brand-600);
  color: #fff;
  border-radius: 3px;
  font-family: 'JetBrains Mono', monospace;
  font-size: 7px;
  padding: 1px 4px;
  flex: 0 0 auto;
}
.citation-doc {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.citation-score {
  flex: 0 0 auto;
  border: 1px solid #a7f3d0;
  background: var(--green-bg);
  color: #047857;
  border-radius: 4px;
  padding: 1px 5px;
  font-size: 8px;
  font-weight: 700;
}
.citation-snippet {
  font-size: 9px;
  line-height: 1.6;
  color: var(--ink-500);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.citation-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  border-top: 1px solid var(--line-soft);
  margin-top: 6px;
  padding-top: 5px;
  font-size: 8px;
  color: var(--ink-400);
}
.citation-link {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  color: var(--brand-600);
  font-weight: 500;
}
</style>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  ArrowUpRight,
  Database,
  FolderPlus,
  Lock,
  Plus,
  RefreshCw,
  Search,
  Settings2,
  ShieldAlert,
  Trash2,
  Users,
} from 'lucide-vue-next'
import PageHeader from '@/components/base/PageHeader.vue'
import EmptyState from '@/components/base/EmptyState.vue'
import KnowledgeFormDialog from '@/components/knowledge/KnowledgeFormDialog.vue'
import { knowledgeApi } from '@/api/modules/knowledge'
import { dashboardApi } from '@/api/modules/dashboard'
import { getErrorMessage } from '@/api/errors'
import { useAuthStore } from '@/stores/auth'
import { useAppStore } from '@/stores/app'
import { formatDate, formatNumber } from '@/utils/format'
import type { KnowledgeBase } from '@/types'

const router = useRouter()
const auth = useAuthStore()
const appStore = useAppStore()

const loading = ref(true)
const errorText = ref('')
const knowledgeBases = ref<KnowledgeBase[]>([])
const tenantTotal = ref(0)
const keyword = ref('')
const sortBy = ref<'updatedAt' | 'createdAt'>('updatedAt')
const showForm = ref(false)
const editingKb = ref<KnowledgeBase | null>(null)
let searchTimer: ReturnType<typeof setTimeout> | null = null

const hiddenRestrictedCount = computed(() =>
  Math.max(0, tenantTotal.value - knowledgeBases.value.length),
)
const hasActiveSearch = computed(() => Boolean(keyword.value.trim()))
const canManage = computed(() => auth.roleCode !== 'MEMBER')

async function loadKnowledgeBases(silent = false): Promise<void> {
  if (!silent) loading.value = true
  errorText.value = ''
  try {
    const [result, stats] = await Promise.all([
      knowledgeApi.list({
        keyword: keyword.value.trim(),
        sortBy: sortBy.value,
        pageSize: 100,
      }),
      dashboardApi.stats().catch(() => null),
    ])
    knowledgeBases.value = result.list
    if (stats) tenantTotal.value = stats.tenantKnowledgeBaseCount
  } catch (error) {
    errorText.value = getErrorMessage(error, '知识库列表加载失败')
  } finally {
    loading.value = false
  }
}

function scheduleSearch(): void {
  if (searchTimer) clearTimeout(searchTimer)
  searchTimer = setTimeout(() => {
    void loadKnowledgeBases()
  }, 260)
}

watch(keyword, scheduleSearch)
watch(sortBy, () => loadKnowledgeBases())

function openCreate(): void {
  editingKb.value = null
  showForm.value = true
}

function openEdit(kb: KnowledgeBase): void {
  editingKb.value = kb
  showForm.value = true
}

function goDetail(kb: KnowledgeBase): void {
  void router.push({ name: 'knowledge-detail', params: { id: kb.id } })
}

async function handleDelete(kb: KnowledgeBase): Promise<void> {
  try {
    await ElMessageBox.confirm(
      `删除知识库「${kb.name}」将同时移除其全部 ${kb.docCount} 份文档与 ${formatNumber(
        kb.chunkCount,
      )} 个向量切片，该操作不可恢复。`,
      '确认删除知识库？',
      {
        confirmButtonText: '确认删除',
        cancelButtonText: '取消',
        type: 'warning',
      },
    )
  } catch {
    return
  }
  try {
    await knowledgeApi.remove(kb.id)
    ElMessage.warning(`已删除知识库「${kb.name}」及其关联文档`)
    await Promise.all([loadKnowledgeBases(true), appStore.loadCounts()])
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '删除知识库失败'))
  }
}

async function handleSaved(kb: KnowledgeBase): Promise<void> {
  await Promise.all([loadKnowledgeBases(true), appStore.loadCounts()])
  if (editingKb.value?.id && editingKb.value.id === kb.id) {
    editingKb.value = kb
  }
}

onMounted(() => loadKnowledgeBases())

onBeforeUnmount(() => {
  if (searchTimer) clearTimeout(searchTimer)
})
</script>

<template>
  <div class="page-container">
    <PageHeader
      title="知识库管理"
      subtitle="每个知识库独立绑定 Embedding 模型与 pgvector 向量维度。创建后维度锁定，与 LLM 推理模型完全解耦。"
    >
      <template #actions>
        <button class="btn btn-secondary" @click="loadKnowledgeBases()">
          <RefreshCw :size="13" /> 刷新
        </button>
        <button v-if="canManage" class="btn btn-primary" @click="openCreate">
          <Plus :size="14" /> 创建知识库
        </button>
      </template>
    </PageHeader>

    <div v-if="hiddenRestrictedCount > 0" class="notice-banner warning" style="margin-bottom: 16px">
      <ShieldAlert :size="15" style="flex: 0 0 auto" />
      <span>
        当前角色视角为 <strong>「{{ auth.currentRole.nameZh }}」</strong>，后端 ACL 过滤已自动隐藏
        <strong>{{ hiddenRestrictedCount }}</strong> 个「仅管理员」机密知识库，且不会进入 AI 检索范围。
        <button class="inline-link" @click="router.push({ name: 'members' })">切换角色视角 →</button>
      </span>
    </div>

    <section class="card toolbar">
      <div class="kb-search">
        <Search :size="14" />
        <input
          v-model="keyword"
          type="text"
          placeholder="搜索知识库名称、Embedding 模型或创建者..."
        />
        <button v-if="keyword" class="clear-search" @click="keyword = ''">清除</button>
      </div>
      <div class="toolbar-right">
        <span class="toolbar-count">
          <Database :size="12" />
          {{ knowledgeBases.length }} 个可访问知识库
        </span>
        <div class="sort-control">
          <span>排序</span>
          <select v-model="sortBy">
            <option value="updatedAt">按最近更新时间</option>
            <option value="createdAt">按创建时间</option>
          </select>
        </div>
      </div>
    </section>

    <div v-if="loading" class="kb-grid" style="margin-top: 18px">
      <div v-for="index in 6" :key="index" class="card skeleton" style="height: 290px" />
    </div>

    <div v-else-if="errorText" class="card" style="margin-top: 18px">
      <EmptyState title="知识库加载失败" :description="errorText">
        <template #icon><ShieldAlert :size="22" /></template>
        <template #action>
          <button class="btn btn-primary" @click="loadKnowledgeBases()">
            <RefreshCw :size="13" /> 重新加载
          </button>
        </template>
      </EmptyState>
    </div>

    <div v-else-if="!knowledgeBases.length" class="card" style="margin-top: 18px">
      <EmptyState
        :title="hasActiveSearch ? '没有匹配的知识库' : '还没有知识库'"
        :description="
          hasActiveSearch
            ? '换一个关键词，或清空搜索条件后查看全部可访问知识库。'
            : '创建第一个知识库，上传企业文档并开始构建可信赖的 AI 知识中枢。'
        "
      >
        <template #icon><Database :size="22" /></template>
        <template #action>
          <button v-if="!hasActiveSearch && canManage" class="btn btn-primary" @click="openCreate">
            <FolderPlus :size="13" /> 创建知识库
          </button>
          <button v-else-if="hasActiveSearch" class="btn btn-secondary" @click="keyword = ''">
            清空搜索
          </button>
        </template>
      </EmptyState>
    </div>

    <div v-else class="kb-grid" style="margin-top: 18px">
      <article v-for="kb in knowledgeBases" :key="kb.id" class="kb-card">
        <div class="kb-card-body" @click="goDetail(kb)">
          <div class="kb-card-top">
            <div class="kb-icon"><Database :size="18" /></div>
            <div class="kb-name-block">
              <h3>{{ kb.name }}</h3>
              <div class="kb-badges">
                <span class="badge badge-slate">
                  <Users :size="9" /> {{ kb.permissionLabel }}
                </span>
                <span class="badge badge-blue mono" title="向量维度已锁定">
                  <Lock :size="8" /> {{ kb.pgVectorColumn }}
                </span>
              </div>
            </div>
          </div>

          <p class="kb-description">{{ kb.description }}</p>

          <div class="kb-embedding">
            <span>Embedding</span>
            <strong class="mono">{{ kb.embeddingModel }} ({{ kb.vectorDim }}维)</strong>
          </div>

          <div class="kb-metrics">
            <div>
              <span>文档（已入库 / 总数）</span>
              <strong>{{ kb.searchableDocCount }} / {{ kb.docCount }} 份</strong>
            </div>
            <div>
              <span>pgvector 切片数</span>
              <strong>{{ formatNumber(kb.chunkCount) }} 个</strong>
            </div>
          </div>
        </div>

        <div class="kb-card-footer">
          <div class="kb-footer-meta">
            <span>创建者：{{ kb.creator }}</span>
            <span class="dot-sep">|</span>
            <span>{{ formatDate(kb.updatedAt) }}</span>
          </div>
          <div class="kb-card-actions">
            <button title="进入知识库详情" @click="goDetail(kb)">
              <ArrowUpRight :size="14" />
            </button>
            <button
              v-if="canManage"
              title="知识库设置"
              @click="openEdit(kb)"
            >
              <Settings2 :size="14" />
            </button>
            <button
              v-if="canManage"
              title="删除知识库"
              class="danger"
              @click="handleDelete(kb)"
            >
              <Trash2 :size="14" />
            </button>
          </div>
        </div>
      </article>
    </div>

    <KnowledgeFormDialog
      v-model="showForm"
      :knowledge="editingKb"
      @saved="handleSaved"
    />
  </div>
</template>

<style scoped>
.toolbar {
  padding: 12px 14px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
}
.kb-search {
  position: relative;
  display: flex;
  align-items: center;
  flex: 1;
  max-width: 430px;
  height: 33px;
  border: 1px solid var(--line);
  border-radius: 8px;
  background: #f8fafc;
  padding: 0 9px;
  gap: 7px;
}
.kb-search:focus-within {
  background: #fff;
  border-color: var(--brand-500);
  box-shadow: 0 0 0 3px rgba(37, 99, 235, 0.08);
}
.kb-search svg {
  color: var(--ink-400);
  flex: 0 0 auto;
}
.kb-search input {
  border: 0;
  outline: none;
  background: transparent;
  flex: 1;
  font-size: 10px;
  color: var(--ink-700);
  min-width: 0;
}
.clear-search {
  border: 0;
  background: transparent;
  color: var(--ink-400);
  font-size: 9px;
  padding: 0;
}
.toolbar-right {
  display: flex;
  align-items: center;
  gap: 14px;
}
.toolbar-count {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 9px;
  color: var(--ink-500);
  white-space: nowrap;
}
.sort-control {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 9px;
  color: var(--ink-400);
}
.sort-control select {
  border: 1px solid var(--line);
  border-radius: 7px;
  background: #fff;
  padding: 6px 26px 6px 8px;
  font-size: 10px;
  color: var(--ink-600);
  outline: none;
}
.kb-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 16px;
}
.kb-card {
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 12px;
  box-shadow: var(--card-shadow);
  overflow: hidden;
  transition: all 0.18s ease;
  display: flex;
  flex-direction: column;
}
.kb-card:hover {
  border-color: var(--brand-300);
  box-shadow: var(--card-shadow-hover);
  transform: translateY(-1px);
}
.kb-card-body {
  padding: 17px;
  cursor: pointer;
  flex: 1;
}
.kb-card-top {
  display: flex;
  align-items: flex-start;
  gap: 10px;
}
.kb-icon {
  width: 38px;
  height: 38px;
  border-radius: 10px;
  background: var(--brand-50);
  color: var(--brand-600);
  display: flex;
  align-items: center;
  justify-content: center;
  flex: 0 0 38px;
  transition: all 0.15s ease;
}
.kb-card:hover .kb-icon {
  background: var(--brand-600);
  color: #fff;
}
.kb-name-block {
  min-width: 0;
  flex: 1;
}
.kb-name-block h3 {
  font-size: 12px;
  font-weight: 700;
  color: var(--ink-900);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.kb-badges {
  display: flex;
  align-items: center;
  gap: 4px;
  margin-top: 5px;
  flex-wrap: wrap;
}
.kb-badges .badge {
  font-size: 8px;
  padding: 1px 5px;
}
.kb-description {
  margin-top: 11px;
  font-size: 9px;
  line-height: 1.7;
  color: var(--ink-500);
  min-height: 31px;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.kb-embedding {
  margin-top: 10px;
  border: 1px solid var(--line-soft);
  background: #f8fafc;
  border-radius: 7px;
  padding: 7px 8px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: 8px;
  color: var(--ink-400);
}
.kb-embedding strong {
  font-size: 8px;
  color: var(--ink-700);
  font-weight: 500;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.kb-metrics {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 6px;
  border-top: 1px solid var(--line-soft);
  margin-top: 10px;
  padding-top: 9px;
}
.kb-metrics > div {
  background: #f8fafc;
  border-radius: 7px;
  padding: 7px 8px;
}
.kb-metrics span {
  display: block;
  font-size: 8px;
  color: var(--ink-400);
}
.kb-metrics strong {
  display: block;
  margin-top: 2px;
  font-size: 10px;
  color: var(--ink-800);
}
.kb-card-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  border-top: 1px solid var(--line-soft);
  background: rgba(248, 250, 252, 0.65);
  padding: 8px 13px;
}
.kb-footer-meta {
  display: flex;
  align-items: center;
  gap: 5px;
  font-size: 8px;
  color: var(--ink-400);
  min-width: 0;
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}
.dot-sep {
  color: var(--ink-300);
}
.kb-card-actions {
  display: flex;
  align-items: center;
  gap: 1px;
  flex: 0 0 auto;
}
.kb-card-actions button {
  width: 25px;
  height: 25px;
  border: 0;
  border-radius: 5px;
  background: transparent;
  color: var(--ink-400);
  display: inline-flex;
  align-items: center;
  justify-content: center;
}
.kb-card-actions button:hover {
  background: #fff;
  color: var(--brand-600);
}
.kb-card-actions button.danger:hover {
  color: var(--rose);
  background: var(--rose-bg);
}
.inline-link {
  border: 0;
  background: transparent;
  color: #92400e;
  font-weight: 600;
  font-size: 9px;
  padding: 0 0 0 5px;
  text-decoration: underline;
}
@media (max-width: 1180px) {
  .kb-grid {
    grid-template-columns: 1fr 1fr;
  }
}
@media (max-width: 720px) {
  .kb-grid {
    grid-template-columns: 1fr;
  }
  .toolbar {
    flex-direction: column;
    align-items: stretch;
  }
  .toolbar-right {
    justify-content: space-between;
  }
  .kb-search {
    max-width: none;
  }
}
</style>

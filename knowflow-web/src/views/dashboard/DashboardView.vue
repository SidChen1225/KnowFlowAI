<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  ArrowRight,
  ArrowUpRight,
  Bot,
  CheckCircle2,
  Cpu,
  Database,
  DatabaseZap,
  FileText,
  Files,
  FolderPlus,
  Loader2,
  MessageCircle,
  MessageSquare,
  MessageSquareText,
  RefreshCw,
  ShieldAlert,
  ShieldCheck,
  Sparkles,
  Upload,
  UploadCloud,
  XCircle,
} from 'lucide-vue-next'
import PageHeader from '@/components/base/PageHeader.vue'
import FileTypeIcon from '@/components/base/FileTypeIcon.vue'
import PipelineBadge from '@/components/base/PipelineBadge.vue'
import EmptyState from '@/components/base/EmptyState.vue'
import UploadDialog from '@/components/document/UploadDialog.vue'
import DocumentDrawer from '@/components/document/DocumentDrawer.vue'
import KnowledgeFormDialog from '@/components/knowledge/KnowledgeFormDialog.vue'
import { dashboardApi } from '@/api/modules/dashboard'
import { getErrorMessage } from '@/api/errors'
import { useAuthStore } from '@/stores/auth'
import { useAppStore } from '@/stores/app'
import { formatNumber, greetingByHour } from '@/utils/format'
import { useECharts } from '@/composables/useECharts'
import type { DashboardStats, KnowledgeBase } from '@/types'

const router = useRouter()
const auth = useAuthStore()
const appStore = useAppStore()

const loading = ref(true)
const errorText = ref('')
const stats = ref<DashboardStats | null>(null)
const showUpload = ref(false)
const showKbForm = ref(false)
const showDocDrawer = ref(false)
const activeDocId = ref('')

const chartRef = ref<HTMLElement | null>(null)
const { render } = useECharts(chartRef)

const greeting = computed(() => greetingByHour())
const completedRate = computed(() => {
  if (!stats.value?.documentCount) return 0
  return Math.round((stats.value.searchableDocumentCount / stats.value.documentCount) * 100)
})

async function loadStats(): Promise<void> {
  loading.value = true
  errorText.value = ''
  try {
    stats.value = await dashboardApi.stats()
  } catch (error) {
    errorText.value = getErrorMessage(error, '工作台数据加载失败')
  } finally {
    loading.value = false
    await nextTick()
    if (stats.value) renderTrend()
  }
}

function renderTrend(): void {
  if (!stats.value || !chartRef.value) return
  const points = stats.value.trend
  render({
    grid: { left: 38, right: 16, top: 18, bottom: 26 },
    tooltip: {
      trigger: 'axis',
      backgroundColor: '#0f172a',
      borderWidth: 0,
      textStyle: { color: '#e2e8f0', fontSize: 10 },
      padding: [7, 10],
      axisPointer: { type: 'line', lineStyle: { color: '#93c5fd', type: 'dashed' } },
      formatter: (params: unknown) => {
        const list = params as { axisValue: string; value: number }[]
        const item = list[0]
        return `${item.axisValue}<br/><b>${formatNumber(item.value)}</b> 次 RAG 问答`
      },
    },
    xAxis: {
      type: 'category',
      boundaryGap: false,
      data: points.map((point) => point.label),
      axisLine: { lineStyle: { color: '#e2e8f0' } },
      axisTick: { show: false },
      axisLabel: { color: '#94a3b8', fontSize: 9, interval: 'auto' },
    },
    yAxis: {
      type: 'value',
      splitLine: { lineStyle: { color: '#f1f5f9' } },
      axisLabel: { color: '#94a3b8', fontSize: 9 },
    },
    series: [
      {
        name: '问答调用',
        type: 'line',
        smooth: 0.38,
        symbol: 'circle',
        symbolSize: 6,
        showSymbol: false,
        data: points.map((point) => point.calls),
        lineStyle: { width: 2.2, color: '#2563eb' },
        itemStyle: { color: '#2563eb', borderColor: '#fff', borderWidth: 1.5 },
        emphasis: { focus: 'series', scale: 1.4 },
        areaStyle: {
          color: {
            type: 'linear',
            x: 0,
            y: 0,
            x2: 0,
            y2: 1,
            colorStops: [
              { offset: 0, color: 'rgba(37, 99, 235, 0.18)' },
              { offset: 1, color: 'rgba(37, 99, 235, 0.01)' },
            ],
          },
        },
      },
    ],
  })
}

function openDocument(id: string): void {
  activeDocId.value = id
  showDocDrawer.value = true
}

async function handleUploaded(): Promise<void> {
  await Promise.all([loadStats(), appStore.loadCounts()])
}

function openChat(conversationId?: string): void {
  void router.push(
    conversationId
      ? { name: 'chat', params: { conversationId } }
      : { name: 'chat' },
  )
}

function goKnowledge(kb: KnowledgeBase): void {
  void router.push({ name: 'knowledge-detail', params: { id: kb.id } })
}

function goDocuments(stage?: string): void {
  void router.push({
    name: 'documents',
    query: stage ? { stage } : undefined,
  })
}

function handleKbSaved(): void {
  ElMessage.success('知识库已创建，工作台数据已刷新')
  void Promise.all([loadStats(), appStore.loadCounts()])
}

watch(
  () => stats.value,
  () => {
    void nextTick(renderTrend)
  },
)

onMounted(loadStats)
</script>

<template>
  <div class="page-container dashboard-page">
    <PageHeader
      title="工作台 Dashboard"
      :subtitle="`${greeting}，${auth.user?.name || '企业用户'}。当前租户：${
        auth.currentTenant?.name || ''
      } · 仅统计并检索当前租户且具备 ACL 访问权限的知识资产。`"
      show-role
    >
      <template #actions>
        <button class="btn btn-secondary" @click="showUpload = true">
          <Upload :size="13" /> 上传文档
        </button>
        <button class="btn btn-primary" @click="openChat()">
          <Sparkles :size="13" /> 开始 AI 问答
        </button>
      </template>
    </PageHeader>

    <div v-if="loading" class="dashboard-skeleton">
      <div class="grid grid-4">
        <div v-for="index in 4" :key="index" class="card skeleton" style="height: 116px" />
      </div>
      <div class="grid-dashboard" style="margin-top: 20px">
        <div class="card skeleton" style="height: 380px" />
        <div class="card skeleton" style="height: 380px" />
      </div>
    </div>

    <div v-else-if="errorText" class="card">
      <EmptyState title="数据加载失败" :description="errorText">
        <template #icon><ShieldAlert :size="22" /></template>
        <template #action>
          <button class="btn btn-primary" @click="loadStats">
            <RefreshCw :size="13" /> 重新加载
          </button>
        </template>
      </EmptyState>
    </div>

    <template v-else-if="stats">
      <div class="kpi-grid">
        <button class="kpi-card" @click="router.push({ name: 'knowledge-list' })">
          <div class="kpi-top">
            <span>当前有权访问知识库</span>
            <span class="kpi-icon blue"><Database :size="16" /></span>
          </div>
          <div class="kpi-value-line">
            <strong>{{ stats.knowledgeBaseCount }}</strong>
            <span class="kpi-chip">租户总计 {{ stats.tenantKnowledgeBaseCount }}</span>
          </div>
          <div class="kpi-foot">按 JWT 租户与 ACL 权限实时过滤</div>
        </button>

        <button class="kpi-card" @click="goDocuments()">
          <div class="kpi-top">
            <span>文档总数（可检索 {{ stats.searchableDocumentCount }}）</span>
            <span class="kpi-icon indigo"><Files :size="16" /></span>
          </div>
          <div class="kpi-value-line">
            <strong>{{ stats.documentCount }}</strong>
            <span v-if="stats.failedDocumentCount" class="kpi-chip danger">
              {{ stats.failedDocumentCount }} 份流水线失败
            </span>
            <span v-else class="kpi-chip success">全部就绪</span>
          </div>
          <div class="kpi-foot">已写入 pgvector 共 {{ formatNumber(stats.chunkCount) }} 个切片</div>
        </button>

        <button class="kpi-card" @click="router.push({ name: 'usage' })">
          <div class="kpi-top">
            <span>AI 问答次数</span>
            <span class="kpi-icon green"><MessageSquare :size="16" /></span>
          </div>
          <div class="kpi-value-line">
            <strong>{{ formatNumber(stats.queryCount) }}</strong>
            <span class="kpi-chip success">SSE 流式问答</span>
          </div>
          <div class="kpi-foot">强制基于 searchable=true 切片生成</div>
        </button>

        <button class="kpi-card" @click="router.push({ name: 'settings' })">
          <div class="kpi-top">
            <span>当前推理与重排引擎</span>
            <span class="kpi-icon amber"><Cpu :size="16" /></span>
          </div>
          <div class="kpi-value-line">
            <strong class="mono" style="font-size: 17px">{{ stats.activeLlmModel }}</strong>
          </div>
          <div class="kpi-foot">
            Rerank: {{ stats.rerankEnabled ? stats.activeRerankModel.split('/').pop() : '未启用' }}
          </div>
        </button>
      </div>

      <div class="grid-dashboard" style="margin-top: 20px">
        <div class="stack">
          <section class="card trend-card">
            <div class="card-header">
              <div>
                <h2 class="card-title">AI 智能问答调用趋势</h2>
                <p class="card-subtitle">
                  当前租户（{{ auth.currentTenantId }}）近 14 日 RAG 检索问答调用统计
                </p>
              </div>
              <div class="trend-header-right">
                <span class="badge badge-green"><span class="badge-dot" /> 实时</span>
                <button class="section-link" @click="router.push({ name: 'usage' })">
                  查看完整统计 →
                </button>
              </div>
            </div>
            <div ref="chartRef" class="trend-chart" />
          </section>

          <section class="card">
            <div class="card-header">
              <div>
                <h2 class="card-title">当前租户有权限的知识库</h2>
                <p class="card-subtitle">每个知识库独立绑定向量模型与维度，创建后锁定</p>
              </div>
              <button class="section-link" @click="router.push({ name: 'knowledge-list' })">
                知识库管理 →
              </button>
            </div>
            <div class="kb-preview-grid">
              <button
                v-for="kb in stats.recentKnowledgeBases"
                :key="kb.id"
                class="kb-preview"
                @click="goKnowledge(kb)"
              >
                <div class="kb-preview-top">
                  <span class="kb-preview-icon"><Database :size="15" /></span>
                  <div class="kb-preview-name">
                    <strong>{{ kb.name }}</strong>
                    <span class="mono">{{ kb.embeddingModel }} · {{ kb.pgVectorColumn }}</span>
                  </div>
                  <span class="badge badge-slate">{{ kb.permissionLabel }}</span>
                </div>
                <p>{{ kb.description }}</p>
                <div class="kb-preview-meta">
                  <span><FileText :size="10" /> {{ kb.searchableDocCount }}/{{ kb.docCount }} 文档</span>
                  <span>{{ formatNumber(kb.chunkCount) }} 切片</span>
                </div>
              </button>
            </div>
            <EmptyState
              v-if="!stats.recentKnowledgeBases.length"
              title="暂无知识库"
              description="创建第一个知识库，开始沉淀企业知识。"
            >
              <template #action>
                <button class="btn btn-primary" @click="showKbForm = true">
                  <FolderPlus :size="13" /> 创建知识库
                </button>
              </template>
            </EmptyState>
          </section>

          <div class="grid grid-2">
            <section class="card">
              <div class="card-header">
                <h2 class="card-title">文档流水线最新动态</h2>
                <button class="section-link" @click="goDocuments()">全部</button>
              </div>
              <div class="recent-list">
                <button
                  v-for="doc in stats.recentDocuments"
                  :key="doc.id"
                  class="recent-doc"
                  @click="openDocument(doc.id)"
                >
                  <FileTypeIcon :type="doc.type" size="sm" />
                  <span class="recent-doc-copy">
                    <strong>{{ doc.name }}</strong>
                    <span>{{ doc.kbName }}</span>
                  </span>
                  <PipelineBadge :state="doc.stageState" :step="doc.stageStep" />
                </button>
                <EmptyState
                  v-if="!stats.recentDocuments.length"
                  title="暂无文档"
                  description="上传文档后将在这里显示流水线状态。"
                />
              </div>
            </section>

            <section class="card">
              <div class="card-header">
                <h2 class="card-title">最近 AI 问答记录</h2>
                <button class="section-link" @click="openChat()">进入问答</button>
              </div>
              <div class="recent-list">
                <button
                  v-for="conv in stats.recentConversations"
                  :key="conv.id"
                  class="recent-conversation"
                  @click="openChat(conv.id)"
                >
                  <span class="conversation-icon"><MessageCircle :size="14" /></span>
                  <span class="recent-doc-copy">
                    <strong>{{ conv.title }}</strong>
                    <span>{{ conv.messageCount }} 条消息 · {{ conv.updatedAt }}</span>
                  </span>
                  <ArrowUpRight :size="13" style="color: var(--ink-300)" />
                </button>
                <EmptyState
                  v-if="!stats.recentConversations.length"
                  title="暂无问答记录"
                  description="向知识库提出第一个问题。"
                />
              </div>
            </section>
          </div>
        </div>

        <aside class="stack">
          <section class="card card-pad">
            <h2 class="card-title" style="margin-bottom: 12px">快捷操作</h2>
            <div class="quick-actions">
              <button class="quick-action primary" @click="showKbForm = true">
                <span class="quick-action-icon"><FolderPlus :size="15" /></span>
                <span>
                  <strong>创建知识库</strong>
                  <small>绑定独立 Embedding 模型与向量维度</small>
                </span>
                <ArrowRight :size="14" />
              </button>
              <button class="quick-action" @click="showUpload = true">
                <span class="quick-action-icon indigo"><UploadCloud :size="15" /></span>
                <span>
                  <strong>上传文档至流水线</strong>
                  <small>支持 7 阶段状态追踪与断点重试</small>
                </span>
                <ArrowRight :size="14" />
              </button>
              <button class="quick-action" @click="openChat()">
                <span class="quick-action-icon green"><MessageSquareText :size="15" /></span>
                <span>
                  <strong>开始 RAG 智能问答</strong>
                  <small>查看向量检索、Rerank 与 Prompt 轨迹</small>
                </span>
                <ArrowRight :size="14" />
              </button>
            </div>
          </section>

          <section class="card card-pad">
            <div class="side-card-head">
              <h2 class="card-title">7 阶段入库流水线状态</h2>
              <span class="card-subtitle" style="margin: 0">
                {{ stats.documentCount }} 份 · 完成率 {{ completedRate }}%
              </span>
            </div>
            <div class="pipeline-summary-list">
              <button class="pipeline-summary-item success" @click="goDocuments('completed')">
                <span><CheckCircle2 :size="12" /> 第 7 步：处理完成（可检索）</span>
                <strong>{{ stats.searchableDocumentCount }} 份</strong>
              </button>
              <button class="pipeline-summary-item warning" @click="goDocuments('running')">
                <span><Loader2 :size="12" /> 流水线执行中（暂不可检索）</span>
                <strong>{{ stats.runningDocumentCount }} 份</strong>
              </button>
              <button class="pipeline-summary-item danger" @click="goDocuments('failed')">
                <span><XCircle :size="12" /> 阶段失败（支持断点重试）</span>
                <strong>{{ stats.failedDocumentCount }} 份 →</strong>
              </button>
            </div>
          </section>

          <section class="security-card">
            <div class="security-card-head">
              <span><DatabaseZap :size="13" /> pgvector 检索安全约束</span>
              <span class="badge" style="background: rgba(255,255,255,0.08); color: #cbd5e1">v1.0</span>
            </div>
            <p>
              所有向量召回均由后端注入 <code>tenant_id</code> 与 <code>searchable = true</code> 过滤，
              未完成第 7 步入库的文档绝不参与问答生成。
            </p>
            <div class="security-card-footer">
              <ShieldCheck :size="11" /> 前端不保存模型 API Key
            </div>
          </section>

          <section class="card card-pad compact-ai-card">
            <div class="compact-ai-icon"><Bot :size="17" /></div>
            <div>
              <h3>RAG 可观测性</h3>
              <p>每次回答可查看检索 SQL、Rerank 分数与引用原文切片。</p>
              <button class="link-btn" @click="openChat()">打开智能问答 →</button>
            </div>
          </section>
        </aside>
      </div>
    </template>

    <UploadDialog v-model="showUpload" @uploaded="handleUploaded" />
    <KnowledgeFormDialog v-model="showKbForm" @saved="handleKbSaved" />
    <DocumentDrawer
      v-model="showDocDrawer"
      :document-id="activeDocId"
      @retried="handleUploaded"
    />
  </div>
</template>

<style scoped>
.dashboard-skeleton {
  display: flex;
  flex-direction: column;
  gap: 0;
}
.kpi-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 15px;
}
.kpi-card {
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 12px;
  padding: 17px;
  text-align: left;
  box-shadow: var(--card-shadow);
  transition: all 0.18s ease;
}
.kpi-card:hover {
  transform: translateY(-1px);
  border-color: var(--brand-300);
  box-shadow: var(--card-shadow-hover);
}
.kpi-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: 10px;
  color: var(--ink-500);
}
.kpi-icon {
  width: 30px;
  height: 30px;
  border-radius: 8px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}
.kpi-icon.blue {
  background: var(--brand-50);
  color: var(--brand-600);
}
.kpi-icon.indigo {
  background: var(--indigo-bg);
  color: var(--indigo);
}
.kpi-icon.green {
  background: var(--green-bg);
  color: var(--green);
}
.kpi-icon.amber {
  background: var(--amber-bg);
  color: var(--amber);
}
.kpi-value-line {
  display: flex;
  align-items: baseline;
  gap: 8px;
  flex-wrap: wrap;
  margin-top: 10px;
}
.kpi-value-line strong {
  font-size: 24px;
  line-height: 1.1;
  color: var(--ink-900);
  font-weight: 700;
  letter-spacing: -0.03em;
}
.kpi-chip {
  font-size: 8px;
  color: var(--brand-700);
  background: var(--brand-50);
  border-radius: 4px;
  padding: 2px 5px;
  font-family: 'JetBrains Mono', monospace;
}
.kpi-chip.danger {
  color: #be123c;
  background: var(--rose-bg);
}
.kpi-chip.success {
  color: #047857;
  background: var(--green-bg);
}
.kpi-foot {
  margin-top: 8px;
  font-size: 9px;
  color: var(--ink-400);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.trend-header-right {
  display: flex;
  align-items: center;
  gap: 10px;
}
.trend-chart {
  height: 230px;
  padding: 8px 12px 4px;
}
.kb-preview-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
  padding: 14px 18px 18px;
}
.kb-preview {
  border: 1px solid var(--line);
  border-radius: 9px;
  background: #fff;
  padding: 11px;
  text-align: left;
  transition: all 0.15s ease;
}
.kb-preview:hover {
  border-color: var(--brand-400);
  background: rgba(239, 246, 255, 0.25);
}
.kb-preview-top {
  display: flex;
  align-items: flex-start;
  gap: 8px;
}
.kb-preview-icon {
  width: 28px;
  height: 28px;
  border-radius: 7px;
  background: var(--brand-50);
  color: var(--brand-600);
  display: flex;
  align-items: center;
  justify-content: center;
  flex: 0 0 28px;
}
.kb-preview-name {
  min-width: 0;
  flex: 1;
}
.kb-preview-name strong {
  display: block;
  font-size: 10px;
  font-weight: 600;
  color: var(--ink-800);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.kb-preview-name span {
  display: block;
  margin-top: 2px;
  font-size: 7px;
  color: var(--ink-400);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.kb-preview-top .badge {
  flex: 0 0 auto;
}
.kb-preview p {
  margin-top: 7px;
  color: var(--ink-500);
  font-size: 9px;
  line-height: 1.55;
  height: 28px;
  overflow: hidden;
}
.kb-preview-meta {
  display: flex;
  align-items: center;
  justify-content: space-between;
  border-top: 1px solid var(--line-soft);
  margin-top: 8px;
  padding-top: 6px;
  font-size: 8px;
  color: var(--ink-400);
}
.kb-preview-meta span {
  display: inline-flex;
  align-items: center;
  gap: 3px;
}
.recent-list {
  padding: 9px 12px 13px;
}
.recent-doc,
.recent-conversation {
  width: 100%;
  border: 1px solid transparent;
  border-radius: 7px;
  background: transparent;
  padding: 7px 6px;
  display: flex;
  align-items: center;
  gap: 8px;
  text-align: left;
}
.recent-doc:hover,
.recent-conversation:hover {
  background: #f8fafc;
  border-color: var(--line-soft);
}
.recent-doc-copy {
  min-width: 0;
  flex: 1;
}
.recent-doc-copy strong {
  display: block;
  font-size: 9px;
  font-weight: 500;
  color: var(--ink-800);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.recent-doc-copy span {
  display: block;
  margin-top: 2px;
  font-size: 8px;
  color: var(--ink-400);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.recent-doc .badge {
  flex: 0 0 auto;
}
.conversation-icon {
  width: 26px;
  height: 26px;
  border-radius: 7px;
  background: var(--brand-50);
  color: var(--brand-600);
  display: flex;
  align-items: center;
  justify-content: center;
  flex: 0 0 26px;
}
.quick-actions {
  display: flex;
  flex-direction: column;
  gap: 7px;
}
.quick-action {
  width: 100%;
  border: 1px solid var(--line);
  border-radius: 9px;
  background: #f8fafc;
  padding: 9px;
  display: flex;
  align-items: center;
  gap: 9px;
  text-align: left;
  transition: all 0.15s ease;
  color: var(--ink-800);
}
.quick-action:hover {
  background: #f1f5f9;
  border-color: var(--ink-300);
}
.quick-action.primary {
  background: var(--brand-600);
  border-color: var(--brand-600);
  color: #fff;
}
.quick-action.primary:hover {
  background: var(--brand-700);
}
.quick-action-icon {
  width: 30px;
  height: 30px;
  border-radius: 7px;
  display: flex;
  align-items: center;
  justify-content: center;
  flex: 0 0 30px;
  background: rgba(255, 255, 255, 0.14);
  color: #fff;
}
.quick-action .quick-action-icon.indigo {
  background: #fff;
  border: 1px solid var(--line);
  color: var(--indigo);
}
.quick-action .quick-action-icon.green {
  background: #fff;
  border: 1px solid var(--line);
  color: var(--green);
}
.quick-action > span:nth-child(2) {
  flex: 1;
  min-width: 0;
}
.quick-action strong {
  display: block;
  font-size: 10px;
  font-weight: 600;
}
.quick-action small {
  display: block;
  margin-top: 2px;
  font-size: 8px;
  opacity: 0.65;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.side-card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 11px;
}
.pipeline-summary-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.pipeline-summary-item {
  width: 100%;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  border: 1px solid;
  border-radius: 7px;
  padding: 8px 9px;
  font-size: 9px;
  text-align: left;
}
.pipeline-summary-item span {
  display: inline-flex;
  align-items: center;
  gap: 5px;
}
.pipeline-summary-item strong {
  font-size: 10px;
}
.pipeline-summary-item.success {
  border-color: #a7f3d0;
  background: rgba(236, 253, 245, 0.7);
  color: #065f46;
}
.pipeline-summary-item.warning {
  border-color: #fde68a;
  background: rgba(255, 251, 235, 0.8);
  color: #92400e;
}
.pipeline-summary-item.danger {
  border-color: #fecdd3;
  background: rgba(255, 241, 242, 0.75);
  color: #9f1239;
}
.security-card {
  background: #0f172a;
  color: #fff;
  border-radius: 12px;
  padding: 17px;
  box-shadow: var(--card-shadow);
}
.security-card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  color: #93c5fd;
  font-size: 10px;
  font-weight: 600;
}
.security-card-head span:first-child {
  display: inline-flex;
  align-items: center;
  gap: 5px;
}
.security-card p {
  margin-top: 9px;
  font-size: 9px;
  line-height: 1.8;
  color: #94a3b8;
}
.security-card code {
  font-family: 'JetBrains Mono', monospace;
  color: #bfdbfe;
  font-size: 8px;
}
.security-card-footer {
  display: flex;
  align-items: center;
  gap: 4px;
  margin-top: 9px;
  padding-top: 8px;
  border-top: 1px solid rgba(255, 255, 255, 0.08);
  color: #64748b;
  font-size: 8px;
}
.compact-ai-card {
  display: flex;
  align-items: flex-start;
  gap: 10px;
}
.compact-ai-icon {
  width: 34px;
  height: 34px;
  border-radius: 9px;
  background: linear-gradient(140deg, var(--brand-600), var(--indigo));
  color: #fff;
  display: flex;
  align-items: center;
  justify-content: center;
  flex: 0 0 34px;
}
.compact-ai-card h3 {
  font-size: 10px;
  font-weight: 600;
  color: var(--ink-800);
}
.compact-ai-card p {
  margin: 3px 0 5px;
  font-size: 8px;
  line-height: 1.6;
  color: var(--ink-500);
}
@media (max-width: 1200px) {
  .kpi-grid {
    grid-template-columns: 1fr 1fr;
  }
}
@media (max-width: 760px) {
  .kpi-grid,
  .kb-preview-grid {
    grid-template-columns: 1fr;
  }
}
</style>

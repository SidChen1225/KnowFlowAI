<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import {
  BarChart3,
  Coins,
  Cpu,
  Gauge,
  RefreshCw,
  ShieldAlert,
  TrendingUp,
  Users,
  Database,
  Zap,
} from 'lucide-vue-next'
import PageHeader from '@/components/base/PageHeader.vue'
import EmptyState from '@/components/base/EmptyState.vue'
import { usageApi } from '@/api/modules/usage'
import { getErrorMessage } from '@/api/errors'
import { formatCompactNumber, formatNumber } from '@/utils/format'
import { useECharts } from '@/composables/useECharts'
import type { UsageRange, UsageStats } from '@/types'

const ranges: { value: UsageRange; label: string }[] = [
  { value: '7d', label: '近 7 天' },
  { value: '30d', label: '近 30 天' },
  { value: 'month', label: '本月' },
  { value: 'quarter', label: '上季度' },
]

const loading = ref(true)
const refreshing = ref(false)
const errorText = ref('')
const range = ref<UsageRange>('30d')
const stats = ref<UsageStats | null>(null)
const trendRef = ref<HTMLElement | null>(null)
const pieRef = ref<HTMLElement | null>(null)
const { render: renderTrend } = useECharts(trendRef)
const { render: renderPie } = useECharts(pieRef)

const quotaPercent = computed(() => {
  if (!stats.value) return 0
  return Math.min(
    100,
    Math.round((stats.value.quota.tokensUsed / stats.value.quota.tokensLimit) * 100),
  )
})
const topModel = computed(() => stats.value?.modelDistribution[0] || null)
const maxKbCalls = computed(() =>
  Math.max(1, ...(stats.value?.kbRanking.map((item) => item.calls) || [1])),
)

function renderCharts(): void {
  if (!stats.value) return
  const points = stats.value.trend
  renderTrend({
    grid: { left: 44, right: 18, top: 22, bottom: 30 },
    tooltip: {
      trigger: 'axis',
      backgroundColor: '#0f172a',
      borderWidth: 0,
      textStyle: { color: '#e2e8f0', fontSize: 10 },
      padding: [7, 10],
      formatter: (params: unknown) => {
        const list = params as { axisValue: string; value: number }[]
        const item = list[0]
        return `${item.axisValue}<br/><b>${formatNumber(item.value)}</b> 次问答调用`
      },
    },
    xAxis: {
      type: 'category',
      boundaryGap: false,
      data: points.map((point) => point.label),
      axisLine: { lineStyle: { color: '#e2e8f0' } },
      axisTick: { show: false },
      axisLabel: { color: '#94a3b8', fontSize: 8, interval: points.length > 20 ? 4 : 1 },
    },
    yAxis: {
      type: 'value',
      splitLine: { lineStyle: { color: '#f1f5f9' } },
      axisLabel: { color: '#94a3b8', fontSize: 8 },
    },
    series: [
      {
        type: 'line',
        data: points.map((point) => point.calls),
        smooth: 0.35,
        showSymbol: false,
        lineStyle: { width: 2.2, color: '#2563eb' },
        itemStyle: { color: '#2563eb' },
        areaStyle: {
          color: {
            type: 'linear',
            x: 0,
            y: 0,
            x2: 0,
            y2: 1,
            colorStops: [
              { offset: 0, color: 'rgba(37,99,235,0.18)' },
              { offset: 1, color: 'rgba(37,99,235,0.01)' },
            ],
          },
        },
      },
    ],
  })

  renderPie({
    tooltip: {
      trigger: 'item',
      backgroundColor: '#0f172a',
      borderWidth: 0,
      textStyle: { color: '#e2e8f0', fontSize: 10 },
      formatter: '{b}<br/>{c} 次（{d}%）',
    },
    legend: {
      bottom: 0,
      icon: 'circle',
      itemWidth: 6,
      itemHeight: 6,
      textStyle: { color: '#64748b', fontSize: 9 },
    },
    series: [
      {
        type: 'pie',
        radius: ['54%', '76%'],
        center: ['50%', '43%'],
        avoidLabelOverlap: true,
        itemStyle: { borderColor: '#fff', borderWidth: 3, borderRadius: 4 },
        label: { show: false },
        emphasis: {
          label: { show: true, fontSize: 11, fontWeight: 600, color: '#0f172a' },
        },
        data: stats.value.modelDistribution.map((model) => ({
          name: model.model,
          value: model.calls,
          itemStyle: { color: model.color },
        })),
      },
    ],
  })
}

async function loadStats(isRefresh = false): Promise<void> {
  if (isRefresh) refreshing.value = true
  else loading.value = true
  errorText.value = ''
  try {
    stats.value = await usageApi.stats(range.value)
  } catch (error) {
    errorText.value = getErrorMessage(error, '使用量统计加载失败')
  } finally {
    loading.value = false
    refreshing.value = false
    await nextTick()
    if (stats.value) renderCharts()
  }
}

async function changeRange(value: UsageRange): Promise<void> {
  if (range.value === value) return
  range.value = value
  await loadStats(true)
}

function handleRefresh(): void {
  void loadStats(true)
  ElMessage.success('统计数据已刷新')
}

watch(
  () => stats.value,
  () => nextTick(renderCharts),
)

onMounted(() => loadStats())
</script>

<template>
  <div class="page-container">
    <PageHeader
      title="使用量统计"
      subtitle="按租户隔离统计问答调用次数、LLM 输入/输出 Token 消耗及授权知识库检索排行，帮助团队治理 AI 成本。"
    >
      <template #actions>
        <button class="btn btn-secondary" :disabled="refreshing" @click="handleRefresh">
          <RefreshCw :size="13" :class="{ spin: refreshing }" /> 刷新
        </button>
        <div class="range-switch">
          <button
            v-for="item in ranges"
            :key="item.value"
            :class="{ active: range === item.value }"
            @click="changeRange(item.value)"
          >
            {{ item.label }}
          </button>
        </div>
      </template>
    </PageHeader>

    <div v-if="loading" class="stack">
      <div class="grid usage-kpi-grid">
        <div v-for="index in 5" :key="index" class="card skeleton" style="height: 100px" />
      </div>
      <div class="grid grid-2">
        <div class="card skeleton" style="height: 330px" />
        <div class="card skeleton" style="height: 330px" />
      </div>
    </div>

    <div v-else-if="errorText" class="card">
      <EmptyState title="统计数据加载失败" :description="errorText">
        <template #icon><ShieldAlert :size="22" /></template>
        <template #action>
          <button class="btn btn-primary" @click="loadStats()">
            <RefreshCw :size="13" /> 重新加载
          </button>
        </template>
      </EmptyState>
    </div>

    <template v-else-if="stats">
      <div class="usage-kpi-grid">
        <article
          v-for="(kpi, index) in stats.kpis"
          :key="kpi.key"
          class="usage-kpi"
        >
          <div class="usage-kpi-top">
            <span>{{ kpi.label }}</span>
            <span class="usage-kpi-icon" :class="kpi.tone">
              <TrendingUp v-if="kpi.key === 'today'" :size="14" />
              <BarChart3 v-else-if="kpi.key === 'period'" :size="14" />
              <Cpu v-else-if="kpi.key === 'input'" :size="14" />
              <Zap v-else-if="kpi.key === 'output'" :size="14" />
              <Coins v-else :size="14" />
            </span>
          </div>
          <strong>{{ kpi.value }}</strong>
          <span class="usage-kpi-hint">{{ kpi.hint }}</span>
          <span class="usage-kpi-index mono">0{{ index + 1 }}</span>
        </article>
      </div>

      <div class="usage-main-grid" style="margin-top: 18px">
        <section class="card">
          <div class="card-header">
            <div>
              <h2 class="card-title">AI 问答调用趋势</h2>
              <p class="card-subtitle">{{ stats.periodLabel }} · 当前租户 RAG 问答调用量</p>
            </div>
            <span class="badge badge-green"><span class="badge-dot" /> 租户隔离</span>
          </div>
          <div ref="trendRef" class="usage-trend-chart" />
        </section>

        <section class="card">
          <div class="card-header">
            <div>
              <h2 class="card-title">模型调用分布</h2>
              <p class="card-subtitle">按实际问答次数统计</p>
            </div>
            <span class="badge badge-blue">{{ topModel?.model || '暂无' }}</span>
          </div>
          <div ref="pieRef" class="usage-pie-chart" />
        </section>
      </div>

      <div class="usage-main-grid" style="margin-top: 18px">
        <section class="card">
          <div class="card-header">
            <h2 class="card-title">当前租户成员使用量排行</h2>
            <span class="card-subtitle">按问答次数</span>
          </div>
          <div class="ranking-list">
            <div
              v-for="(member, index) in stats.memberRanking"
              :key="member.memberId"
              class="member-rank"
            >
              <span class="rank-number" :class="{ top: index === 0 }">{{ index + 1 }}</span>
              <span class="rank-avatar">{{ member.avatar }}</span>
              <div class="rank-member-info">
                <strong>{{ member.name }}</strong>
                <small>{{ member.department }}</small>
              </div>
              <div class="rank-value">
                <strong>{{ formatNumber(member.calls) }} 次</strong>
                <small class="mono">{{ member.tokens }} Tokens</small>
              </div>
            </div>
            <EmptyState v-if="!stats.memberRanking.length" title="暂无成员用量" />
          </div>
        </section>

        <section class="card">
          <div class="card-header">
            <h2 class="card-title">授权知识库检索排行</h2>
            <span class="card-subtitle">{{ stats.kbRanking.length }} 个知识库</span>
          </div>
          <div class="kb-ranking-list">
            <div
              v-for="item in stats.kbRanking"
              :key="item.kbId"
              class="kb-rank-item"
            >
              <div class="kb-rank-head">
                <span><Database :size="11" /> {{ item.name }}</span>
                <strong>{{ formatNumber(item.calls) }} 次</strong>
              </div>
              <div class="kb-rank-bar">
                <span :style="{ width: `${(item.calls / maxKbCalls) * 100}%` }" />
              </div>
              <div class="kb-rank-foot">
                <span>占当前租户检索调用 {{ item.percentage }}%</span>
                <span class="mono">{{ item.kbId }}</span>
              </div>
            </div>
            <EmptyState v-if="!stats.kbRanking.length" title="暂无知识库检索数据" />
          </div>
        </section>
      </div>

      <div class="usage-bottom-grid" style="margin-top: 18px">
        <section class="card card-pad quota-card">
          <div class="quota-head">
            <div>
              <h2 class="card-title">租户配额与成本治理</h2>
              <p class="card-subtitle">Mock 配额仅用于界面演示，真实额度由后端计费系统返回</p>
            </div>
            <span class="badge badge-amber"><Gauge :size="9" /> 配额监控</span>
          </div>
          <div class="quota-block">
            <div class="quota-label">
              <span>Token 月度用量</span>
              <strong>{{ formatCompactNumber(stats.quota.tokensUsed) }} / {{ formatCompactNumber(stats.quota.tokensLimit) }}</strong>
            </div>
            <el-progress
              :percentage="quotaPercent"
              :stroke-width="7"
              :show-text="false"
              :color="quotaPercent > 80 ? '#d97706' : '#2563eb'"
            />
            <div class="quota-foot">
              <span>已使用 {{ quotaPercent }}%</span>
              <span>下次重置：{{ stats.quota.resetAt }}</span>
            </div>
          </div>
          <div class="quota-block">
            <div class="quota-label">
              <span>对象存储用量</span>
              <strong>{{ stats.quota.storageUsed }} / {{ stats.quota.storageLimit }}</strong>
            </div>
            <div class="quota-storage-bar">
              <span style="width: 24%" />
            </div>
            <div class="quota-foot">
              <span>包含文档原件与解析中间产物</span>
              <span>按租户隔离</span>
            </div>
          </div>
        </section>

        <section class="card card-pad">
          <div class="quota-head">
            <div>
              <h2 class="card-title">模型成本拆分</h2>
              <p class="card-subtitle">输入 / 输出 Token 合计（百万）</p>
            </div>
            <Cpu :size="15" style="color: var(--ink-400)" />
          </div>
          <div class="model-cost-list">
            <div v-for="model in stats.modelDistribution" :key="model.model" class="model-cost">
              <span class="model-color" :style="{ background: model.color }" />
              <div class="model-cost-name">
                <strong>{{ model.model }}</strong>
                <small>{{ model.provider }}</small>
              </div>
              <div class="model-cost-value">
                <strong>{{ formatCompactNumber(model.calls) }} 次</strong>
                <small class="mono">{{ model.tokens.toFixed(2) }}M tokens</small>
              </div>
              <span class="model-cost-pct">{{ model.percentage }}%</span>
            </div>
          </div>
          <div class="model-cost-note">
            <Users :size="11" />
            仅统计当前租户在当前周期内成功完成的问答请求。
          </div>
        </section>
      </div>
    </template>
  </div>
</template>

<style scoped>
.range-switch {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  border: 1px solid var(--line);
  background: #fff;
  border-radius: 8px;
  padding: 3px;
  box-shadow: var(--card-shadow);
}
.range-switch button {
  border: 0;
  background: transparent;
  border-radius: 5px;
  padding: 5px 9px;
  font-size: 9px;
  font-weight: 500;
  color: var(--ink-500);
}
.range-switch button.active {
  background: var(--brand-600);
  color: #fff;
  box-shadow: 0 1px 2px rgba(37, 99, 235, 0.2);
}
.usage-kpi-grid {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: 12px;
}
.usage-kpi {
  position: relative;
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 11px;
  padding: 13px;
  box-shadow: var(--card-shadow);
  overflow: hidden;
}
.usage-kpi-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
  font-size: 9px;
  color: var(--ink-500);
}
.usage-kpi-icon {
  width: 26px;
  height: 26px;
  border-radius: 7px;
  display: flex;
  align-items: center;
  justify-content: center;
}
.usage-kpi-icon.brand {
  background: var(--brand-50);
  color: var(--brand-600);
}
.usage-kpi-icon.emerald {
  background: var(--green-bg);
  color: var(--green);
}
.usage-kpi-icon.indigo {
  background: var(--indigo-bg);
  color: var(--indigo);
}
.usage-kpi-icon.amber {
  background: var(--amber-bg);
  color: var(--amber);
}
.usage-kpi > strong {
  display: block;
  margin-top: 8px;
  font-size: 22px;
  line-height: 1.1;
  letter-spacing: -0.03em;
  color: var(--ink-900);
}
.usage-kpi-hint {
  display: block;
  margin-top: 5px;
  font-size: 8px;
  color: var(--ink-400);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.usage-kpi-index {
  position: absolute;
  right: 9px;
  bottom: 7px;
  font-size: 8px;
  color: var(--ink-200);
  opacity: 0.65;
}
.usage-main-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.55fr) minmax(300px, 1fr);
  gap: 18px;
}
.usage-trend-chart {
  height: 285px;
  padding: 8px 10px 6px;
}
.usage-pie-chart {
  height: 285px;
  padding: 8px 10px 6px;
}
.ranking-list {
  padding: 9px 14px 14px;
}
.member-rank {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 7px 6px;
  border-bottom: 1px solid var(--line-soft);
}
.member-rank:last-child {
  border-bottom: 0;
}
.rank-number {
  width: 19px;
  height: 19px;
  border-radius: 5px;
  background: #f8fafc;
  border: 1px solid var(--line-soft);
  color: var(--ink-500);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 8px;
  font-weight: 700;
  flex: 0 0 19px;
}
.rank-number.top {
  background: #fffbeb;
  border-color: #fde68a;
  color: #b45309;
}
.rank-avatar {
  width: 27px;
  height: 27px;
  border-radius: 50%;
  background: var(--brand-100);
  color: var(--brand-700);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 9px;
  font-weight: 700;
  flex: 0 0 27px;
}
.rank-member-info {
  flex: 1;
  min-width: 0;
}
.rank-member-info strong {
  display: block;
  font-size: 9px;
  color: var(--ink-800);
}
.rank-member-info small {
  display: block;
  margin-top: 2px;
  font-size: 8px;
  color: var(--ink-400);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.rank-value {
  text-align: right;
  flex: 0 0 auto;
}
.rank-value strong {
  display: block;
  font-size: 9px;
  color: var(--ink-800);
}
.rank-value small {
  display: block;
  margin-top: 2px;
  font-size: 7px;
  color: var(--ink-400);
}
.kb-ranking-list {
  padding: 11px 15px 15px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.kb-rank-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  font-size: 9px;
  color: var(--ink-600);
}
.kb-rank-head span {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.kb-rank-head svg {
  color: var(--brand-600);
  flex: 0 0 auto;
}
.kb-rank-head strong {
  flex: 0 0 auto;
  color: var(--ink-700);
  font-size: 9px;
}
.kb-rank-bar {
  height: 6px;
  background: var(--line-soft);
  border-radius: 999px;
  overflow: hidden;
  margin: 5px 0 4px;
}
.kb-rank-bar span {
  display: block;
  height: 100%;
  border-radius: 999px;
  background: linear-gradient(90deg, var(--brand-500), var(--brand-700));
  transition: width 0.4s ease;
}
.kb-rank-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: 7px;
  color: var(--ink-400);
}
.kb-rank-foot .mono {
  color: var(--ink-300);
}
.usage-bottom-grid {
  display: grid;
  grid-template-columns: 1.2fr 1fr;
  gap: 18px;
}
.quota-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 13px;
}
.quota-block {
  border-top: 1px solid var(--line-soft);
  padding-top: 10px;
  margin-top: 10px;
}
.quota-label {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: 9px;
  color: var(--ink-500);
  margin-bottom: 6px;
}
.quota-label strong {
  color: var(--ink-800);
  font-size: 9px;
}
.quota-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-top: 5px;
  font-size: 7px;
  color: var(--ink-400);
}
.quota-storage-bar {
  height: 7px;
  background: var(--line-soft);
  border-radius: 999px;
  overflow: hidden;
}
.quota-storage-bar span {
  display: block;
  height: 100%;
  border-radius: 999px;
  background: linear-gradient(90deg, #10b981, #059669);
}
.model-cost-list {
  display: flex;
  flex-direction: column;
  gap: 7px;
}
.model-cost {
  display: flex;
  align-items: center;
  gap: 7px;
  border: 1px solid var(--line-soft);
  border-radius: 7px;
  padding: 7px 8px;
}
.model-color {
  width: 6px;
  height: 22px;
  border-radius: 3px;
  flex: 0 0 6px;
}
.model-cost-name {
  flex: 1;
  min-width: 0;
}
.model-cost-name strong {
  display: block;
  font-size: 9px;
  color: var(--ink-700);
}
.model-cost-name small {
  display: block;
  margin-top: 1px;
  font-size: 7px;
  color: var(--ink-400);
}
.model-cost-value {
  text-align: right;
}
.model-cost-value strong {
  display: block;
  font-size: 9px;
  color: var(--ink-700);
}
.model-cost-value small {
  display: block;
  margin-top: 1px;
  font-size: 7px;
  color: var(--ink-400);
}
.model-cost-pct {
  width: 34px;
  text-align: right;
  font-size: 8px;
  color: var(--brand-600);
  font-weight: 600;
}
.model-cost-note {
  display: flex;
  align-items: center;
  gap: 4px;
  border-top: 1px solid var(--line-soft);
  margin-top: 10px;
  padding-top: 8px;
  font-size: 7px;
  color: var(--ink-400);
}
.spin {
  animation: spin 1s linear infinite;
}
@keyframes spin {
  to {
    transform: rotate(360deg);
  }
}
@media (max-width: 1200px) {
  .usage-kpi-grid {
    grid-template-columns: repeat(3, 1fr);
  }
  .usage-main-grid,
  .usage-bottom-grid {
    grid-template-columns: 1fr;
  }
}
@media (max-width: 720px) {
  .usage-kpi-grid {
    grid-template-columns: 1fr 1fr;
  }
}
</style>

<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  ArrowUpRight,
  BookOpenCheck,
  Check,
  ChevronDown,
  ChevronUp,
  Copy,
  Database,
  Eraser,
  History,
  Loader2,
  MessageSquare,
  PanelLeft,
  Plus,
  RotateCcw,
  Search,
  Send,
  Sparkles,
  ShieldAlert,
  Square,
  ThumbsDown,
  ThumbsUp,
  Trash2,
  TriangleAlert,
  X,
} from 'lucide-vue-next'
import CitationCard from '@/components/chat/CitationCard.vue'
import EmptyState from '@/components/base/EmptyState.vue'
import { chatApi } from '@/api/modules/chat'
import { knowledgeApi } from '@/api/modules/knowledge'
import { settingsApi } from '@/api/modules/settings'
import { getErrorMessage } from '@/api/errors'
import { USE_MOCK } from '@/config'
import { CHAT_SUGGESTIONS } from '@/constants'
import { useAuthStore } from '@/stores/auth'
import { copyText } from '@/utils/clipboard'
import { timeAgo } from '@/utils/format'
import { renderMarkdown } from '@/utils/markdown'
import type {
  ChatMessage,
  ChatStreamEvent,
  Citation,
  Conversation,
  ConversationSummary,
  KnowledgeBase,
  ModelSettings,
} from '@/types'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const conversations = ref<ConversationSummary[]>([])
const activeConversation = ref<Conversation | null>(null)
const knowledgeBases = ref<KnowledgeBase[]>([])
const modelSettings = ref<ModelSettings | null>(null)
const suggestions = ref<{ title: string; hint: string }[]>([])
const selectedKbIds = ref<string[]>([])
const searchKeyword = ref('')
const question = ref('')
const loadingWorkspace = ref(true)
const loadingMessages = ref(false)
const errorText = ref('')
const isStreaming = ref(false)
const creatingConversation = ref(false)
const rerankEnabled = ref(true)
const historyOpen = ref(false)
const promptVisible = ref(false)
const promptContent = ref('')
const activeCitation = ref<Citation | null>(null)
const citationVisible = ref(false)
const messagesContainer = ref<HTMLElement | null>(null)
const textareaRef = ref<HTMLTextAreaElement | null>(null)
const messageError = ref('')
let abortController: AbortController | null = null

const selectedKbs = computed(() =>
  knowledgeBases.value.filter((kb) => selectedKbIds.value.includes(kb.id)),
)
const filteredConversations = computed(() => {
  const keyword = searchKeyword.value.trim().toLowerCase()
  if (!keyword) return conversations.value
  return conversations.value.filter((conversation) =>
    conversation.title.toLowerCase().includes(keyword),
  )
})
const fallbackSuggestions = computed(() => CHAT_SUGGESTIONS[auth.currentTenantId] || [])
const displayedSuggestions = computed(() =>
  suggestions.value.length ? suggestions.value : fallbackSuggestions.value,
)
const scopeKey = computed(() => `knowflow_chat_scope_${auth.currentTenantId}`)
const canSend = computed(
  () =>
    Boolean(question.value.trim()) &&
    Boolean(selectedKbIds.value.length) &&
    !isStreaming.value,
)

function toSummary(conversation: Conversation): ConversationSummary {
  return {
    id: conversation.id,
    tenantId: conversation.tenantId,
    title: conversation.title,
    messageCount: conversation.messages.length,
    updatedAt: conversation.updatedAt,
    group: conversation.group,
  }
}

function restoreScope(): void {
  const queryKb = typeof route.query.kb === 'string' ? route.query.kb : ''
  if (queryKb && knowledgeBases.value.some((kb) => kb.id === queryKb)) {
    selectedKbIds.value = [queryKb]
    sessionStorage.setItem(scopeKey.value, JSON.stringify(selectedKbIds.value))
    return
  }
  const stored = sessionStorage.getItem(scopeKey.value)
  if (stored) {
    try {
      const parsed = JSON.parse(stored) as string[]
      const valid = parsed.filter((id) => knowledgeBases.value.some((kb) => kb.id === id))
      if (valid.length) {
        selectedKbIds.value = valid
        return
      }
    } catch {
      /* ignore invalid cache */
    }
  }
  selectedKbIds.value = knowledgeBases.value.slice(0, 2).map((kb) => kb.id)
  sessionStorage.setItem(scopeKey.value, JSON.stringify(selectedKbIds.value))
}

async function loadConversation(id: string): Promise<void> {
  if (activeConversation.value?.id === id) return
  loadingMessages.value = true
  messageError.value = ''
  try {
    const conversation = await chatApi.getConversation(id)
    activeConversation.value = conversation
    conversation.messages.forEach((message) => {
      if (message.pipelineTrace) message.traceExpanded = message.traceExpanded ?? false
    })
    await scrollToBottom()
  } catch (error) {
    messageError.value = getErrorMessage(error, '会话加载失败')
    activeConversation.value = null
  } finally {
    loadingMessages.value = false
  }
}

async function refreshConversations(): Promise<void> {
  try {
    const list = await chatApi.listConversations()
    conversations.value = list
  } catch {
    // 列表刷新失败不阻断当前会话
  }
}

async function initialize(): Promise<void> {
  loadingWorkspace.value = true
  errorText.value = ''
  try {
    const [kbResult, convList, setting, suggestionResult] = await Promise.all([
      knowledgeApi.list({ pageSize: 100, sortBy: 'updatedAt' }),
      chatApi.listConversations(),
      settingsApi.getModels().catch(() => null),
      chatApi.suggestions().catch(() => []),
    ])
    knowledgeBases.value = kbResult.list
    conversations.value = convList
    modelSettings.value = setting
    rerankEnabled.value = setting?.rerankEnabled ?? true
    suggestions.value = suggestionResult
    restoreScope()

    const routeId =
      typeof route.params.conversationId === 'string' ? route.params.conversationId : ''
    const target = convList.find((conversation) => conversation.id === routeId) || convList[0]
    if (target) {
      await loadConversation(target.id)
      if (target.id !== routeId) {
        await router.replace({ name: 'chat', params: { conversationId: target.id } })
      }
    } else if (routeId) {
      await router.replace({ name: 'chat' })
    }
  } catch (error) {
    errorText.value = getErrorMessage(error, 'AI 问答工作区初始化失败')
  } finally {
    loadingWorkspace.value = false
  }
}

async function newConversation(): Promise<void> {
  if (isStreaming.value) stopStreaming()
  creatingConversation.value = true
  historyOpen.value = false
  try {
    const conversation = await chatApi.createConversation()
    conversations.value.unshift(toSummary(conversation))
    activeConversation.value = conversation
    messageError.value = ''
    await router.push({ name: 'chat', params: { conversationId: conversation.id } })
    await scrollToBottom()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '创建会话失败'))
  } finally {
    creatingConversation.value = false
  }
}

function selectConversation(id: string): void {
  historyOpen.value = false
  if (activeConversation.value?.id === id) return
  void router.push({ name: 'chat', params: { conversationId: id } })
}

async function deleteConversation(conversation: ConversationSummary): Promise<void> {
  try {
    await ElMessageBox.confirm(
      `删除会话「${conversation.title}」后，其问答记录将从当前租户移除。`,
      '确认删除会话？',
      { confirmButtonText: '删除', cancelButtonText: '取消', type: 'warning' },
    )
  } catch {
    return
  }
  try {
    await chatApi.deleteConversation(conversation.id)
    ElMessage.warning('会话已删除')
    await refreshConversations()
    if (activeConversation.value?.id === conversation.id) {
      const next = conversations.value[0]
      if (next) {
        await router.replace({ name: 'chat', params: { conversationId: next.id } })
        activeConversation.value = null
        await loadConversation(next.id)
      } else {
        activeConversation.value = null
        await router.replace({ name: 'chat' })
      }
    }
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '删除会话失败'))
  }
}

async function clearConversation(): Promise<void> {
  if (!activeConversation.value) return
  try {
    await ElMessageBox.confirm(
      '将清空当前会话的全部消息，但不会删除会话本身。是否继续？',
      '清空当前会话？',
      { confirmButtonText: '清空', cancelButtonText: '取消', type: 'warning' },
    )
  } catch {
    return
  }
  try {
    await chatApi.clearConversation(activeConversation.value.id)
    activeConversation.value.messages = []
    ElMessage.success('当前会话已清空')
    await refreshConversations()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '清空会话失败'))
  }
}

function toggleKb(id: string): void {
  if (isStreaming.value) return
  if (selectedKbIds.value.includes(id)) {
    if (selectedKbIds.value.length === 1) {
      ElMessage.warning('至少需要选择一个授权知识库')
      return
    }
    selectedKbIds.value = selectedKbIds.value.filter((kbId) => kbId !== id)
  } else {
    selectedKbIds.value = [...selectedKbIds.value, id]
  }
  sessionStorage.setItem(scopeKey.value, JSON.stringify(selectedKbIds.value))
}

function autoResize(): void {
  const el = textareaRef.value
  if (!el) return
  el.style.height = 'auto'
  el.style.height = `${Math.min(el.scrollHeight, 120)}px`
}

async function scrollToBottom(): Promise<void> {
  await nextTick()
  requestAnimationFrame(() => {
    const el = messagesContainer.value
    if (el) el.scrollTop = el.scrollHeight
  })
}

function stopStreaming(): void {
  abortController?.abort()
  ElMessage.info('已停止本次生成')
}

async function ensureConversation(): Promise<Conversation> {
  if (activeConversation.value) return activeConversation.value
  const conversation = await chatApi.createConversation()
  conversations.value.unshift(toSummary(conversation))
  activeConversation.value = conversation
  await router.replace({ name: 'chat', params: { conversationId: conversation.id } })
  return conversation
}

function handleStreamEvent(message: ChatMessage, event: ChatStreamEvent): void {
  if (event.type === 'meta') {
    if (event.data.messageId) message.id = event.data.messageId
    if (event.data.pipelineTrace) message.pipelineTrace = event.data.pipelineTrace
    return
  }
  if (event.type === 'token') {
    message.content += event.data.content
    void scrollToBottom()
    return
  }
  if (event.type === 'citations') {
    message.citations = event.data
    return
  }
  if (event.type === 'done') {
    message.streaming = false
    message.isMock = event.data.isMock ?? USE_MOCK
    return
  }
  if (event.type === 'error') {
    message.streaming = false
    message.error = true
    message.content = event.data.message
    throw new Error(event.data.message)
  }
}

async function streamAnswer(questionText: string, appendUserMessage: boolean): Promise<void> {
  if (isStreaming.value) return
  const conversation = await ensureConversation()
  conversation.title =
    conversation.messages.length === 0
      ? questionText.slice(0, 26)
      : conversation.title
  conversation.updatedAt = '刚刚'

  if (appendUserMessage) {
    conversation.messages.push({
      id: `pending-user-${Date.now()}`,
      role: 'user',
      content: questionText,
      time: new Date().toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit' }),
      createdAt: new Date().toISOString(),
    })
  }

  const assistant: ChatMessage = {
    id: `pending-ai-${Date.now()}`,
    role: 'assistant',
    content: '',
    time: new Date().toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit' }),
    createdAt: new Date().toISOString(),
    citations: [],
    streaming: true,
    isMock: USE_MOCK,
    traceExpanded: false,
    feedback: null,
  }
  conversation.messages.push(assistant)
  conversation.messageCount = conversation.messages.length
  isStreaming.value = true
  abortController = new AbortController()
  await scrollToBottom()

  try {
    const controller = abortController
    await chatApi.streamChat(
      {
        conversationId: conversation.id,
        question: questionText,
        kbIds: [...selectedKbIds.value],
        rerankEnabled: rerankEnabled.value,
      },
      {
        signal: controller.signal,
        onEvent: (event) => handleStreamEvent(assistant, event),
      },
    )
    assistant.streaming = false
    assistant.isMock = USE_MOCK
    if (controller.signal.aborted && !assistant.content) {
      assistant.content = '已停止本次回答生成。你可以调整问题后重新提问。'
    }
    await refreshConversations()
  } catch (error) {
    assistant.streaming = false
    if (error instanceof DOMException && error.name === 'AbortError') {
      if (!assistant.content) {
        assistant.content = '已停止本次回答生成。你可以调整问题后重新提问。'
      }
    } else {
      const message = getErrorMessage(error, 'AI 回答生成失败，请稍后重试')
      if (!assistant.content) assistant.content = message
      assistant.error = true
      ElMessage.error(message)
    }
  } finally {
    isStreaming.value = false
    abortController = null
    await scrollToBottom()
  }
}

async function handleSend(): Promise<void> {
  const text = question.value.trim()
  if (!text) return
  if (isStreaming.value) return
  if (!selectedKbIds.value.length) {
    ElMessage.warning('请至少选择一个授权知识库')
    return
  }
  question.value = ''
  await nextTick()
  autoResize()
  await streamAnswer(text, true)
}

async function regenerate(message: ChatMessage): Promise<void> {
  if (!activeConversation.value || isStreaming.value) return
  const messages = activeConversation.value.messages
  const index = messages.findIndex((item) => item.id === message.id)
  const lastUser = [...messages].reverse().find((item) => item.role === 'user')
  if (!lastUser) return
  if (index >= 0) messages.splice(index, 1)
  activeConversation.value.messageCount = messages.length
  await streamAnswer(lastUser.content, false)
}

async function toggleFeedback(message: ChatMessage, value: 'up' | 'down'): Promise<void> {
  message.feedback = message.feedback === value ? null : value
  ElMessage.success(message.feedback ? '感谢反馈，已记录到当前会话' : '已取消反馈')
}

function copyAnswer(message: ChatMessage): void {
  void copyText(message.content, 'AI 回答已复制')
}

function toggleTrace(message: ChatMessage): void {
  message.traceExpanded = !message.traceExpanded
}

function showPrompt(message: ChatMessage): void {
  if (!message.pipelineTrace) return
  promptContent.value = message.pipelineTrace.assembledPrompt
  promptVisible.value = true
}

function showCitation(citation: Citation): void {
  activeCitation.value = citation
  citationVisible.value = true
}

function sendSuggestion(title: string): void {
  question.value = title
  void handleSend()
}

function goKnowledge(): void {
  void router.push({ name: 'knowledge-list' })
}

function formatTimeLabel(updatedAt: string): string {
  if (!updatedAt) return ''
  if (/^\d{1,2}:\d{2}$/.test(updatedAt) || updatedAt === '刚刚' || updatedAt === '昨天') {
    return updatedAt
  }
  return timeAgo(updatedAt)
}

watch(
  () => route.params.conversationId,
  (id) => {
    if (typeof id === 'string' && id && id !== activeConversation.value?.id) {
      void loadConversation(id)
    }
    if (!id && activeConversation.value) {
      activeConversation.value = null
    }
  },
)

onMounted(() => {
  void initialize()
})
</script>

<template>
  <div class="chat-page">
    <div
      v-if="historyOpen"
      class="chat-history-backdrop"
      @click="historyOpen = false"
    />

    <aside class="chat-history" :class="{ open: historyOpen }">
      <div class="history-head">
        <button class="btn btn-primary new-chat-btn" :disabled="creatingConversation" @click="newConversation">
          <Loader2 v-if="creatingConversation" :size="14" class="spin" />
          <Plus v-else :size="14" />
          新建对话
        </button>
        <button class="icon-btn history-close" @click="historyOpen = false">
          <X :size="15" />
        </button>
      </div>
      <div class="history-search">
        <Search :size="12" />
        <input v-model="searchKeyword" type="text" placeholder="搜索历史对话..." />
      </div>

      <div class="history-list">
        <div class="history-label">
          当前租户对话记录
          <span>{{ filteredConversations.length }}</span>
        </div>
        <div
          v-for="conversation in filteredConversations"
          :key="conversation.id"
          class="history-item"
          :class="{ active: activeConversation?.id === conversation.id }"
          role="button"
          tabindex="0"
          @click="selectConversation(conversation.id)"
          @keydown.enter="selectConversation(conversation.id)"
        >
          <MessageSquare :size="13" />
          <span class="history-item-copy">
            <strong>{{ conversation.title }}</strong>
            <small>{{ conversation.messageCount }} 条 · {{ formatTimeLabel(conversation.updatedAt) }}</small>
          </span>
          <button
            class="history-delete"
            title="删除会话"
            @click.stop="deleteConversation(conversation)"
          >
            <Trash2 :size="11" />
          </button>
        </div>
        <div v-if="!filteredConversations.length" class="history-empty">
          {{ searchKeyword ? '没有匹配的会话' : '还没有对话记录' }}
        </div>
      </div>

      <div class="history-footer">
        <div class="history-model-row">
          <span>LLM · <strong class="mono">{{ modelSettings?.llmModel || '服务端默认' }}</strong></span>
        </div>
        <div class="history-model-row">
          <span>Rerank · <strong>{{ modelSettings?.rerankEnabled ? '已启用' : '关闭' }}</strong></span>
          <span class="mono">{{ auth.currentTenantId }}</span>
        </div>
        <div v-if="USE_MOCK" class="history-mock-note">
          Mock 模式：回答由本地演示数据生成，非真实模型输出
        </div>
      </div>
    </aside>

    <section class="chat-main">
      <header class="chat-context-bar">
        <div class="chat-context-left">
          <button class="icon-btn history-toggle" @click="historyOpen = true">
            <PanelLeft :size="15" />
          </button>
          <div class="chat-context-title">
            <strong>{{ activeConversation?.title || '新对话' }}</strong>
            <span class="tenant-chip">tenant_id: {{ auth.currentTenantId }}</span>
          </div>
        </div>
        <div class="chat-context-right">
          <label class="rerank-switch">
            <el-switch v-model="rerankEnabled" size="small" :disabled="isStreaming" />
            <span>启用 Rerank 精排</span>
          </label>
          <button class="icon-btn" title="清空当前会话" :disabled="!activeConversation" @click="clearConversation">
            <Eraser :size="14" />
          </button>
          <button class="icon-btn" title="会话历史" @click="historyOpen = true">
            <History :size="14" />
          </button>
        </div>
      </header>

      <div v-if="loadingWorkspace" class="chat-loading">
        <Loader2 :size="20" class="spin" />
        <span>正在加载租户隔离的问答工作区...</span>
      </div>

      <div v-else-if="errorText" class="chat-loading">
        <TriangleAlert :size="20" style="color: var(--rose)" />
        <span>{{ errorText }}</span>
        <button class="btn btn-primary" @click="initialize">重新加载</button>
      </div>

      <template v-else>
        <div ref="messagesContainer" class="chat-messages">
          <div v-if="messageError" class="chat-inline-alert">
            <TriangleAlert :size="13" /> {{ messageError }}
          </div>

          <div v-if="loadingMessages" class="chat-messages-loading">
            <Loader2 :size="16" class="spin" /> 正在加载会话...
          </div>

          <div
            v-else-if="!activeConversation || activeConversation.messages.length === 0"
            class="chat-welcome"
          >
            <div class="welcome-icon"><Sparkles :size="23" /></div>
            <h2>KnowFlow AI 真实 RAG 检索问答</h2>
            <p>
              严格检索当前租户（<code>{{ auth.currentTenantId }}</code>）已选知识库中
              「第 7 步：处理完成」的真实切片，并展示可追溯的引用来源。
            </p>

            <div v-if="!selectedKbIds.length" class="notice-banner warning" style="max-width: 560px">
              <TriangleAlert :size="14" />
              <span>当前没有可用的授权知识库，请先创建知识库或切换角色视角。</span>
            </div>

            <div class="suggestion-grid">
              <button
                v-for="suggestion in displayedSuggestions.slice(0, 4)"
                :key="suggestion.title"
                class="suggestion-card"
                @click="sendSuggestion(suggestion.title)"
              >
                <Sparkles :size="12" />
                <span>
                  <strong>{{ suggestion.title }}</strong>
                  <small>{{ suggestion.hint }}</small>
                </span>
                <ArrowUpRight :size="12" />
              </button>
            </div>

            <div class="welcome-scope">
              <Database :size="11" />
              将检索：
              <span v-for="kb in selectedKbs" :key="kb.id">{{ kb.name }}</span>
            </div>
          </div>

          <div v-else class="message-stream">
            <template v-for="message in activeConversation.messages" :key="message.id">
              <div v-if="message.role === 'user'" class="message-row user">
                <div class="user-message">
                  <p>{{ message.content }}</p>
                  <span class="message-time">{{ message.time }}</span>
                </div>
              </div>

              <div v-else class="message-row assistant">
                <div class="assistant-avatar"><Sparkles :size="15" /></div>
                <div class="assistant-body">
                  <div class="assistant-meta">
                    <span class="assistant-name">KnowFlow RAG</span>
                    <span v-if="message.isMock" class="badge badge-amber">Mock 模拟回答</span>
                    <span v-if="message.error" class="badge badge-rose">生成失败</span>
                    <span class="message-time">{{ message.time }}</span>
                  </div>

                  <div v-if="message.pipelineTrace" class="trace-panel">
                    <button class="trace-toggle" @click="toggleTrace(message)">
                      <div class="trace-title">
                        <span
                          class="trace-dot"
                          :class="{ live: message.streaming }"
                        />
                        <span>RAG 检索与生成全链路轨迹</span>
                        <span class="mono trace-latency">
                          {{ message.pipelineTrace.totalLatency }}
                        </span>
                      </div>
                      <ChevronUp v-if="message.traceExpanded" :size="13" />
                      <ChevronDown v-else :size="13" />
                    </button>
                    <div v-if="message.traceExpanded" class="trace-body">
                      <div class="trace-grid">
                        <div>
                          <span>1. 问题清洗</span>
                          <strong>{{ message.pipelineTrace.queryCleaned }}</strong>
                        </div>
                        <div>
                          <span>2. 问题向量化</span>
                          <strong class="mono">{{ message.pipelineTrace.embeddingModel }} · {{ message.pipelineTrace.embeddingLatency }}</strong>
                        </div>
                        <div>
                          <span>3. 向量召回 / 4. 权限过滤</span>
                          <strong>
                            粗排 {{ message.pipelineTrace.recalledRawCount }} 条 →
                            ACL 过滤后 {{ message.pipelineTrace.aclFilteredCount }} 条
                          </strong>
                        </div>
                        <div>
                          <span>5. Rerank / 7. LLM SSE</span>
                          <strong>
                            {{
                              message.pipelineTrace.rerankEnabled
                                ? `${message.pipelineTrace.rerankModel.split('/').pop()}（${message.pipelineTrace.rerankScoreShift}）`
                                : '未启用 Rerank'
                            }}
                            · {{ message.pipelineTrace.llmModel }}
                          </strong>
                        </div>
                      </div>
                      <div class="trace-sql-row">
                        <code class="mono">{{ message.pipelineTrace.sqlFilter }}</code>
                        <button class="link-btn" @click="showPrompt(message)">6. 查看拼接 Prompt →</button>
                      </div>
                    </div>
                  </div>

                  <div
                    class="assistant-bubble"
                    :class="{ streaming: message.streaming, 'has-error': message.error }"
                  >
                    <div v-if="message.streaming && !message.content" class="typing-dots">
                      <span /><span /><span />
                    </div>
                    <div
                      v-else-if="message.content"
                      class="markdown-body"
                      v-html="renderMarkdown(message.content)"
                    />
                    <span v-if="message.streaming && message.content" class="typing-cursor" />
                  </div>

                  <div
                    v-if="!message.streaming && message.citations?.length"
                    class="citation-section"
                  >
                    <div class="citation-section-title">
                      <BookOpenCheck :size="12" />
                      结构化引用来源（{{ message.citations.length }} 处 pgvector + Rerank 命中）
                    </div>
                    <div class="citation-grid">
                      <CitationCard
                        v-for="citation in message.citations"
                        :key="citation.id"
                        :citation="citation"
                        @select="showCitation"
                      />
                    </div>
                  </div>

                  <div v-if="!message.streaming && !message.error" class="message-actions">
                    <button @click="copyAnswer(message)">
                      <Copy :size="11" /> 复制回答
                    </button>
                    <button @click="regenerate(message)">
                      <RotateCcw :size="11" /> 重新生成
                    </button>
                    <span class="message-actions-divider" />
                    <button
                      :class="{ selected: message.feedback === 'up' }"
                      title="有帮助"
                      @click="toggleFeedback(message, 'up')"
                    >
                      <ThumbsUp :size="12" />
                    </button>
                    <button
                      :class="{ selected: message.feedback === 'down' }"
                      title="需改进"
                      @click="toggleFeedback(message, 'down')"
                    >
                      <ThumbsDown :size="12" />
                    </button>
                  </div>
                </div>
              </div>
            </template>
            <div class="message-spacer" />
          </div>
        </div>

        <footer class="chat-composer">
          <div class="composer-inner">
            <div class="scope-row">
              <span class="scope-label"><Database :size="11" /> 授权检索库：</span>
              <span v-for="kb in selectedKbs" :key="kb.id" class="scope-chip">
                {{ kb.name }}
                <button :disabled="isStreaming" @click="toggleKb(kb.id)">×</button>
              </span>
              <el-popover placement="top-start" :width="330" trigger="click">
                <template #reference>
                  <button class="add-scope-btn" :disabled="isStreaming">
                    <Plus :size="11" /> 选择知识库
                  </button>
                </template>
                <div class="scope-popover">
                  <div class="scope-popover-head">
                    当前租户有权限的知识库（{{ knowledgeBases.length }}）
                  </div>
                  <button
                    v-for="kb in knowledgeBases"
                    :key="kb.id"
                    class="scope-option"
                    @click="toggleKb(kb.id)"
                  >
                    <span>
                      <strong>{{ kb.name }}</strong>
                      <small class="mono">{{ kb.embeddingModel }} · {{ kb.pgVectorColumn }}</small>
                    </span>
                    <span class="scope-check" :class="{ checked: selectedKbIds.includes(kb.id) }">
                      <Check v-if="selectedKbIds.includes(kb.id)" :size="10" />
                    </span>
                  </button>
                  <div v-if="!knowledgeBases.length" class="scope-empty">
                    当前角色无权访问任何知识库。
                    <button class="link-btn" @click="goKnowledge">前往知识库管理 →</button>
                  </div>
                </div>
              </el-popover>

              <button v-if="isStreaming" class="stop-btn" @click="stopStreaming">
                <Square :size="10" fill="currentColor" /> 停止 SSE 生成
              </button>
              <span v-else class="scope-hint">
                仅检索 <code>searchable=true</code> 的已入库切片
              </span>
            </div>

            <div class="composer-box">
              <textarea
                ref="textareaRef"
                v-model="question"
                rows="2"
                maxlength="2000"
                placeholder="输入您的业务问题（系统将执行向量化 → pgvector 过滤检索 → Rerank → LLM 流式回答）"
                :disabled="isStreaming"
                @input="autoResize"
                @keydown.enter.exact.prevent="handleSend"
              />
              <div class="composer-footer">
                <span class="composer-footnote">
                  <span>Enter 发送 · Shift + Enter 换行</span>
                  <span>未命中内容将如实拒答，不编造答案</span>
                </span>
                <button class="send-btn" :disabled="!canSend" @click="handleSend">
                  <template v-if="isStreaming">
                    <Loader2 :size="13" class="spin" /> 生成中
                  </template>
                  <template v-else>
                    发送提问 <Send :size="13" />
                  </template>
                </button>
              </div>
            </div>
            <p class="composer-footnote-mobile">
              仅基于已授权知识库生成回答。Mock 模式内容已明确标记，不代表真实模型输出。
            </p>
          </div>
        </footer>
      </template>
    </section>

    <el-dialog v-model="promptVisible" title="拼接 Prompt 检查器" width="720" align-center>
      <div class="prompt-dialog-note">
        <TriangleAlert :size="12" />
        以下为演示用的 Prompt 结构，真实内容由后端检索与权限过滤后组装，前端不会持有模型密钥。
      </div>
      <pre class="prompt-pre">{{ promptContent }}</pre>
      <template #footer>
        <el-button @click="promptVisible = false">关闭</el-button>
        <el-button type="primary" @click="copyText(promptContent, 'Prompt 已复制')">复制 Prompt</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="citationVisible" title="引用切片详情" width="620" align-center>
      <div v-if="activeCitation" class="citation-dialog">
        <div class="citation-dialog-head">
          <div class="citation-dialog-icon"><BookOpenCheck :size="18" /></div>
          <div>
            <h3>{{ activeCitation.docName }}</h3>
            <p>{{ activeCitation.kbName }} · {{ activeCitation.page }}</p>
          </div>
          <span class="badge badge-green">Rerank {{ activeCitation.rerankScore }}</span>
        </div>
        <div class="citation-dialog-snippet">{{ activeCitation.snippet }}</div>
        <div class="citation-dialog-meta">
          <span>向量粗排得分：<strong class="mono">{{ activeCitation.vectorScore }}</strong></span>
          <span>引用编号：<strong class="mono">[{{ activeCitation.index }}]</strong></span>
          <span>文档 ID：<strong class="mono">{{ activeCitation.docId }}</strong></span>
        </div>
        <div class="notice-banner info" style="margin-top: 12px">
          <ShieldAlert :size="12" />
          <span>引用内容来自当前租户已授权且 searchable=true 的切片。</span>
        </div>
      </div>
      <template #footer>
        <el-button type="primary" @click="citationVisible = false">查看完毕</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.chat-page {
  height: calc(100vh - 60px);
  display: flex;
  overflow: hidden;
  background: #fff;
}

.chat-history {
  width: 260px;
  flex: 0 0 260px;
  background: #f8fafc;
  border-right: 1px solid var(--line);
  display: flex;
  flex-direction: column;
  min-height: 0;
  z-index: 40;
}
.history-head {
  padding: 13px 12px 9px;
}
.new-chat-btn {
  width: 100%;
  height: 33px;
}
.history-close {
  display: none;
}
.history-search {
  display: flex;
  align-items: center;
  gap: 6px;
  margin: 0 12px 9px;
  border: 1px solid var(--line);
  border-radius: 7px;
  background: #fff;
  height: 29px;
  padding: 0 8px;
}
.history-search svg {
  color: var(--ink-400);
}
.history-search input {
  width: 100%;
  border: 0;
  outline: none;
  font-size: 9px;
  color: var(--ink-700);
  background: transparent;
}
.history-list {
  flex: 1;
  overflow-y: auto;
  padding: 0 8px;
}
.history-label {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 4px 7px 7px;
  font-size: 8px;
  font-weight: 600;
  color: var(--ink-400);
}
.history-label span {
  font-family: 'JetBrains Mono', monospace;
  font-size: 8px;
}
.history-item {
  width: 100%;
  border: 1px solid transparent;
  background: transparent;
  border-radius: 7px;
  padding: 7px;
  display: flex;
  align-items: flex-start;
  gap: 6px;
  text-align: left;
  color: var(--ink-500);
  margin-bottom: 2px;
  cursor: pointer;
}
.history-item:hover {
  background: rgba(226, 232, 240, 0.45);
}
.history-item.active {
  background: #fff;
  border-color: var(--line);
  color: var(--brand-700);
  box-shadow: var(--card-shadow);
}
.history-item > svg {
  flex: 0 0 auto;
  margin-top: 2px;
  color: var(--ink-400);
}
.history-item.active > svg {
  color: var(--brand-600);
}
.history-item-copy {
  min-width: 0;
  flex: 1;
}
.history-item-copy strong {
  display: block;
  font-size: 9px;
  font-weight: 500;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.history-item-copy small {
  display: block;
  font-size: 7px;
  color: var(--ink-400);
  margin-top: 3px;
}
.history-delete {
  width: 20px;
  height: 20px;
  border: 0;
  background: transparent;
  border-radius: 4px;
  color: var(--ink-400);
  visibility: hidden;
  flex: 0 0 20px;
}
.history-item:hover .history-delete {
  visibility: visible;
}
.history-delete:hover {
  color: var(--rose);
  background: var(--rose-bg);
}
.history-empty {
  text-align: center;
  padding: 24px 10px;
  font-size: 9px;
  color: var(--ink-400);
}
.history-footer {
  border-top: 1px solid var(--line);
  padding: 9px 11px;
  background: #f8fafc;
}
.history-model-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: 8px;
  color: var(--ink-400);
  padding: 2px 0;
}
.history-model-row strong {
  color: var(--ink-600);
  font-weight: 500;
}
.history-model-row .mono {
  font-size: 7px;
  color: var(--ink-400);
  max-width: 105px;
  overflow: hidden;
  text-overflow: ellipsis;
}
.history-mock-note {
  margin-top: 5px;
  border-top: 1px solid var(--line);
  padding-top: 5px;
  font-size: 7px;
  line-height: 1.5;
  color: #a16207;
}
.chat-main {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  background: #fff;
}
.chat-context-bar {
  height: 48px;
  flex: 0 0 48px;
  border-bottom: 1px solid var(--line-soft);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 0 16px;
}
.chat-context-left,
.chat-context-right {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}
.history-toggle {
  display: none;
}
.chat-context-title {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}
.chat-context-title strong {
  font-size: 10px;
  font-weight: 600;
  color: var(--ink-800);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  max-width: 360px;
}
.chat-context-right {
  flex: 0 0 auto;
}
.rerank-switch {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  border: 1px solid #c7d2fe;
  background: rgba(238, 242, 255, 0.6);
  border-radius: 6px;
  padding: 4px 7px;
  font-size: 8px;
  color: #4338ca;
  cursor: pointer;
}
.chat-loading {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 10px;
  color: var(--ink-500);
  font-size: 10px;
}
.chat-messages {
  flex: 1;
  overflow-y: auto;
  min-height: 0;
  padding: 22px 28px;
  scroll-behavior: smooth;
}
.chat-inline-alert {
  max-width: 780px;
  margin: 0 auto 14px;
  display: flex;
  align-items: center;
  gap: 6px;
  background: var(--rose-bg);
  border: 1px solid #fecdd3;
  color: #9f1239;
  border-radius: 7px;
  padding: 7px 9px;
  font-size: 9px;
}
.chat-messages-loading {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  padding-top: 70px;
  color: var(--ink-400);
  font-size: 9px;
}
.chat-welcome {
  max-width: 760px;
  margin: 0 auto;
  padding: 26px 10px 30px;
  text-align: center;
}
.welcome-icon {
  width: 48px;
  height: 48px;
  border-radius: 14px;
  background: linear-gradient(140deg, var(--brand-600), var(--indigo));
  color: #fff;
  display: flex;
  align-items: center;
  justify-content: center;
  margin: 0 auto 12px;
  box-shadow: 0 10px 24px rgba(37, 99, 235, 0.24);
}
.chat-welcome h2 {
  font-size: 17px;
  font-weight: 700;
  letter-spacing: -0.02em;
  color: var(--ink-900);
}
.chat-welcome > p {
  max-width: 560px;
  margin: 6px auto 16px;
  font-size: 9px;
  line-height: 1.75;
  color: var(--ink-500);
}
.chat-welcome code {
  font-family: 'JetBrains Mono', monospace;
  font-size: 8px;
  background: #f1f5f9;
  border-radius: 2px;
  padding: 1px 3px;
}
.suggestion-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 7px;
  max-width: 660px;
  margin: 16px auto 0;
}
.suggestion-card {
  display: flex;
  align-items: flex-start;
  gap: 7px;
  border: 1px solid var(--line);
  background: #fff;
  border-radius: 9px;
  padding: 10px;
  text-align: left;
  color: var(--ink-700);
  transition: all 0.15s ease;
}
.suggestion-card:hover {
  border-color: var(--brand-400);
  background: rgba(239, 246, 255, 0.3);
}
.suggestion-card > svg:first-child {
  flex: 0 0 auto;
  color: var(--brand-500);
  margin-top: 1px;
}
.suggestion-card > svg:last-child {
  flex: 0 0 auto;
  color: var(--ink-300);
  margin-left: auto;
  margin-top: 1px;
}
.suggestion-card span {
  min-width: 0;
}
.suggestion-card strong {
  display: block;
  font-size: 9px;
  font-weight: 600;
  line-height: 1.5;
}
.suggestion-card small {
  display: block;
  margin-top: 3px;
  font-size: 7px;
  color: var(--ink-400);
  line-height: 1.45;
}
.welcome-scope {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  flex-wrap: wrap;
  margin-top: 17px;
  font-size: 8px;
  color: var(--ink-400);
}
.welcome-scope span {
  border: 1px solid var(--line);
  background: #f8fafc;
  border-radius: 4px;
  padding: 1px 5px;
  color: var(--ink-600);
}
.message-stream {
  max-width: 820px;
  margin: 0 auto;
}
.message-row {
  display: flex;
  margin-bottom: 20px;
}
.message-row.user {
  justify-content: flex-end;
}
.user-message {
  max-width: 78%;
  background: var(--brand-600);
  color: #fff;
  border-radius: 13px 13px 3px 13px;
  padding: 10px 13px;
  box-shadow: 0 3px 8px rgba(37, 99, 235, 0.12);
}
.user-message p {
  font-size: 11px;
  line-height: 1.7;
  white-space: pre-wrap;
  word-break: break-word;
}
.message-time {
  display: block;
  margin-top: 4px;
  font-size: 7px;
  opacity: 0.55;
}
.assistant {
  align-items: flex-start;
  gap: 9px;
}
.assistant-avatar {
  width: 30px;
  height: 30px;
  border-radius: 9px;
  background: linear-gradient(140deg, var(--brand-600), var(--indigo));
  color: #fff;
  display: flex;
  align-items: center;
  justify-content: center;
  flex: 0 0 30px;
  margin-top: 1px;
  box-shadow: 0 4px 10px rgba(37, 99, 235, 0.18);
}
.assistant-body {
  flex: 1;
  min-width: 0;
}
.assistant-meta {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-bottom: 6px;
}
.assistant-name {
  font-size: 9px;
  font-weight: 600;
  color: var(--ink-700);
}
.assistant-meta .message-time {
  margin: 0 0 0 2px;
  color: var(--ink-400);
  opacity: 1;
}
.trace-panel {
  border: 1px solid var(--line);
  background: #f8fafc;
  border-radius: 8px;
  overflow: hidden;
  margin-bottom: 8px;
}
.trace-toggle {
  width: 100%;
  border: 0;
  background: transparent;
  padding: 7px 9px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  color: var(--ink-600);
}
.trace-toggle:hover {
  background: #f1f5f9;
}
.trace-title {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
  font-size: 8px;
  font-weight: 600;
}
.trace-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #10b981;
  flex: 0 0 6px;
}
.trace-dot.live {
  background: #f59e0b;
  animation: pulse 1.3s infinite;
}
.trace-latency {
  color: var(--ink-400);
  font-weight: 400;
  font-size: 7px;
}
.trace-body {
  border-top: 1px solid var(--line);
  background: #fff;
  padding: 9px;
}
.trace-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 5px;
}
.trace-grid > div {
  background: #f8fafc;
  border: 1px solid var(--line-soft);
  border-radius: 5px;
  padding: 6px;
}
.trace-grid span {
  display: block;
  font-size: 7px;
  color: var(--ink-400);
}
.trace-grid strong {
  display: block;
  margin-top: 3px;
  font-size: 8px;
  line-height: 1.45;
  color: var(--ink-700);
  font-weight: 500;
  word-break: break-word;
}
.trace-sql-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-top: 6px;
}
.trace-sql-row code {
  font-size: 7px;
  color: var(--ink-500);
  background: #f1f5f9;
  border-radius: 3px;
  padding: 3px 5px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  max-width: 72%;
}
.trace-sql-row .link-btn {
  flex: 0 0 auto;
  font-size: 8px;
}
.assistant-bubble {
  border: 1px solid var(--line);
  background: #f8fafc;
  border-radius: 3px 13px 13px 13px;
  padding: 12px 14px;
  font-size: 11px;
  line-height: 1.8;
  color: var(--ink-800);
  min-height: 40px;
}
.assistant-bubble.has-error {
  border-color: #fecdd3;
  background: #fff1f2;
  color: #9f1239;
}
.assistant-bubble.streaming {
  border-color: var(--brand-200);
}
.markdown-body :deep(p) {
  margin: 0 0 5px;
}
.markdown-body :deep(p:last-child) {
  margin-bottom: 0;
}
.markdown-body :deep(strong) {
  color: var(--ink-900);
  font-weight: 600;
}
.markdown-body :deep(code) {
  font-family: 'JetBrains Mono', monospace;
  font-size: 9px;
  background: #eef2f7;
  border-radius: 3px;
  padding: 1px 3px;
}
.markdown-body :deep(ul) {
  margin: 4px 0 6px;
  padding-left: 16px;
}
.markdown-body :deep(li) {
  margin: 2px 0;
}
.markdown-body :deep(blockquote) {
  margin: 7px 0 0;
  border-left: 2px solid var(--brand-300);
  background: #fff;
  border-radius: 0 5px 5px 0;
  padding: 5px 8px;
  font-size: 9px;
  color: var(--ink-500);
}
.markdown-body :deep(.citation-ref) {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  background: var(--brand-50);
  color: var(--brand-700);
  border: 1px solid var(--brand-200);
  border-radius: 3px;
  font-size: 8px;
  font-weight: 600;
  padding: 0 3px;
  margin: 0 1px;
  vertical-align: 1px;
}
.typing-cursor::after {
  content: '▋';
  color: var(--brand-600);
  font-size: 9px;
  margin-left: 2px;
  animation: blink 0.85s infinite;
}
.typing-dots {
  display: flex;
  align-items: center;
  gap: 4px;
  height: 16px;
}
.typing-dots span {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: var(--brand-400);
  animation: bounce 1.1s infinite;
}
.typing-dots span:nth-child(2) {
  animation-delay: 0.15s;
}
.typing-dots span:nth-child(3) {
  animation-delay: 0.3s;
}
.citation-section {
  margin-top: 9px;
}
.citation-section-title {
  display: flex;
  align-items: center;
  gap: 4px;
  font-size: 8px;
  font-weight: 600;
  color: var(--ink-500);
  margin-bottom: 5px;
}
.citation-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 6px;
}
.message-actions {
  display: flex;
  align-items: center;
  gap: 2px;
  margin-top: 5px;
}
.message-actions button {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  border: 0;
  background: transparent;
  color: var(--ink-400);
  border-radius: 4px;
  padding: 3px 5px;
  font-size: 8px;
}
.message-actions button:hover {
  background: #f1f5f9;
  color: var(--ink-700);
}
.message-actions button.selected {
  color: var(--brand-600);
  background: var(--brand-50);
}
.message-actions-divider {
  width: 1px;
  height: 10px;
  background: var(--line);
  margin: 0 2px;
}
.message-spacer {
  height: 2px;
}
.chat-composer {
  flex: 0 0 auto;
  border-top: 1px solid var(--line-soft);
  background: #fff;
  padding: 9px 24px 14px;
}
.composer-inner {
  max-width: 820px;
  margin: 0 auto;
}
.scope-row {
  display: flex;
  align-items: center;
  gap: 4px;
  flex-wrap: wrap;
  margin-bottom: 6px;
}
.scope-label {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  font-size: 8px;
  color: var(--ink-500);
  font-weight: 500;
}
.scope-chip {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  border: 1px solid var(--brand-200);
  background: var(--brand-50);
  color: var(--brand-700);
  border-radius: 4px;
  padding: 1px 5px;
  font-size: 8px;
  max-width: 190px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.scope-chip button {
  border: 0;
  background: transparent;
  color: var(--brand-500);
  font-size: 11px;
  padding: 0;
  line-height: 1;
}
.scope-chip button:hover {
  color: var(--rose);
}
.add-scope-btn {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  border: 0;
  background: #f1f5f9;
  color: var(--ink-500);
  border-radius: 4px;
  padding: 2px 5px;
  font-size: 8px;
  font-weight: 500;
}
.add-scope-btn:hover {
  background: #e2e8f0;
}
.scope-hint {
  margin-left: auto;
  font-size: 7px;
  color: var(--ink-400);
}
.scope-hint code {
  font-family: 'JetBrains Mono', monospace;
  background: #f1f5f9;
  border-radius: 2px;
  padding: 0 2px;
}
.stop-btn {
  margin-left: auto;
  display: inline-flex;
  align-items: center;
  gap: 4px;
  border: 1px solid #fecdd3;
  background: var(--rose-bg);
  color: #be123c;
  border-radius: 4px;
  padding: 2px 6px;
  font-size: 8px;
  font-weight: 600;
}
.composer-box {
  border: 1px solid var(--line);
  border-radius: 10px;
  background: #f8fafc;
  padding: 8px;
  transition: all 0.15s ease;
}
.composer-box:focus-within {
  background: #fff;
  border-color: var(--brand-500);
  box-shadow: 0 0 0 3px rgba(37, 99, 235, 0.08);
}
.composer-box textarea {
  width: 100%;
  border: 0;
  outline: none;
  resize: none;
  background: transparent;
  font-size: 11px;
  line-height: 1.7;
  color: var(--ink-800);
  min-height: 38px;
  max-height: 120px;
  padding: 2px 4px;
}
.composer-box textarea::placeholder {
  color: var(--ink-400);
}
.composer-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  border-top: 1px solid var(--line);
  margin-top: 4px;
  padding-top: 7px;
}
.composer-footnote {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 7px;
  color: var(--ink-400);
}
.composer-footnote span + span::before {
  content: '·';
  margin-right: 7px;
  color: var(--ink-300);
}
.send-btn {
  height: 28px;
  border: 0;
  border-radius: 7px;
  background: var(--brand-600);
  color: #fff;
  padding: 0 11px;
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 9px;
  font-weight: 600;
  box-shadow: 0 2px 5px rgba(37, 99, 235, 0.18);
}
.send-btn:hover:not(:disabled) {
  background: var(--brand-700);
}
.send-btn:disabled {
  opacity: 0.5;
}
.composer-footnote-mobile {
  display: none;
}
.scope-popover {
  padding: 2px;
}
.scope-popover-head {
  font-size: 9px;
  font-weight: 600;
  color: var(--ink-500);
  padding: 4px 5px 7px;
  border-bottom: 1px solid var(--line-soft);
  margin-bottom: 3px;
}
.scope-option {
  width: 100%;
  border: 0;
  background: transparent;
  border-radius: 6px;
  padding: 6px 5px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  text-align: left;
}
.scope-option:hover {
  background: #f8fafc;
}
.scope-option strong {
  display: block;
  font-size: 9px;
  color: var(--ink-700);
  font-weight: 500;
}
.scope-option small {
  display: block;
  margin-top: 2px;
  font-size: 7px;
  color: var(--ink-400);
}
.scope-check {
  width: 14px;
  height: 14px;
  border-radius: 3px;
  border: 1px solid var(--ink-300);
  display: flex;
  align-items: center;
  justify-content: center;
  flex: 0 0 14px;
  color: #fff;
}
.scope-check.checked {
  background: var(--brand-600);
  border-color: var(--brand-600);
}
.scope-empty {
  padding: 12px 5px;
  font-size: 8px;
  color: var(--ink-400);
  line-height: 1.6;
}
.prompt-dialog-note {
  display: flex;
  align-items: center;
  gap: 5px;
  font-size: 8px;
  color: #a16207;
  background: #fffbeb;
  border: 1px solid #fde68a;
  border-radius: 6px;
  padding: 6px 8px;
  margin-bottom: 9px;
}
.prompt-pre {
  margin: 0;
  max-height: 50vh;
  overflow: auto;
  border: 1px solid var(--line);
  background: #f8fafc;
  border-radius: 8px;
  padding: 11px;
  font-family: 'JetBrains Mono', monospace;
  font-size: 9px;
  line-height: 1.7;
  color: var(--ink-600);
  white-space: pre-wrap;
  word-break: break-word;
}
.citation-dialog-head {
  display: flex;
  align-items: flex-start;
  gap: 9px;
}
.citation-dialog-icon {
  width: 34px;
  height: 34px;
  border-radius: 8px;
  background: var(--brand-50);
  color: var(--brand-600);
  display: flex;
  align-items: center;
  justify-content: center;
  flex: 0 0 34px;
}
.citation-dialog-head > div:nth-child(2) {
  flex: 1;
}
.citation-dialog-head h3 {
  font-size: 12px;
  font-weight: 600;
  color: var(--ink-900);
}
.citation-dialog-head p {
  margin-top: 3px;
  font-size: 8px;
  color: var(--ink-400);
}
.citation-dialog-snippet {
  margin-top: 12px;
  border: 1px solid var(--line);
  background: #f8fafc;
  border-radius: 8px;
  padding: 11px;
  font-size: 10px;
  line-height: 1.8;
  color: var(--ink-600);
}
.citation-dialog-meta {
  display: flex;
  align-items: center;
  gap: 14px;
  flex-wrap: wrap;
  margin-top: 9px;
  font-size: 8px;
  color: var(--ink-400);
}
.citation-dialog-meta strong {
  color: var(--ink-700);
}
.chat-history-backdrop {
  display: none;
}
.spin {
  animation: spin 1s linear infinite;
}
@keyframes spin {
  to {
    transform: rotate(360deg);
  }
}
@keyframes blink {
  50% {
    opacity: 0;
  }
}
@keyframes pulse {
  50% {
    opacity: 0.35;
  }
}
@keyframes bounce {
  0%,
  60%,
  100% {
    transform: translateY(0);
    opacity: 0.45;
  }
  30% {
    transform: translateY(-3px);
    opacity: 1;
  }
}
@media (max-width: 1000px) {
  .chat-history {
    position: fixed;
    top: 0;
    bottom: 0;
    left: 0;
    transform: translateX(-105%);
    transition: transform 0.22s ease;
    box-shadow: var(--float-shadow);
  }
  .chat-history.open {
    transform: translateX(0);
  }
  .chat-history-backdrop {
    display: block;
    position: fixed;
    inset: 0;
    z-index: 35;
    background: rgba(15, 23, 42, 0.3);
  }
  .history-toggle {
    display: inline-flex;
  }
  .history-close {
    display: inline-flex;
    position: absolute;
    right: 10px;
    top: 13px;
  }
}
@media (max-width: 700px) {
  .chat-context-bar {
    padding: 0 10px;
  }
  .chat-context-title .tenant-chip,
  .chat-context-right .icon-btn:last-child {
    display: none;
  }
  .rerank-switch span {
    display: none;
  }
  .chat-messages {
    padding: 16px 12px;
  }
  .chat-composer {
    padding: 8px 10px 10px;
  }
  .composer-footnote span:last-child {
    display: none;
  }
  .composer-footnote-mobile {
    display: block;
    text-align: center;
    font-size: 7px;
    color: var(--ink-400);
    margin-top: 5px;
  }
  .suggestion-grid,
  .citation-grid,
  .trace-grid {
    grid-template-columns: 1fr;
  }
  .user-message {
    max-width: 88%;
  }
  .scope-hint {
    display: none;
  }
}
</style>

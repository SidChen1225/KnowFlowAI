import { API_BASE_URL, USE_MOCK } from '@/config'
import type {
  ChatRequest,
  ChatStreamEvent,
  ChatStreamHandlers,
  Citation,
  Conversation,
  ConversationSummary,
  PipelineTrace,
} from '@/types'
import { storage } from '@/utils/storage'
import { ApiError } from '../errors'
import { conversationDetailFromRaw, conversationFromRaw } from '../adapters'
import { mockApi } from '../mock'
import { http } from '../request'

function emitSseBlock(
  block: string,
  onEvent: (event: ChatStreamEvent) => void,
): boolean {
  let eventName = ''
  const dataLines: string[] = []
  for (const line of block.split(/\r?\n/)) {
    if (line.startsWith('event:')) eventName = line.slice(6).trim()
    else if (line.startsWith('data:')) dataLines.push(line.slice(5).trimStart())
  }
  if (!dataLines.length) return false
  const raw = dataLines.join('\n')
  if (raw === '[DONE]') {
    onEvent({ type: 'done', data: { messageId: '' } })
    return true
  }

  let payload: Record<string, unknown>
  try {
    payload = JSON.parse(raw) as Record<string, unknown>
  } catch {
    onEvent({ type: 'token', data: { content: raw } })
    return false
  }

  const type = (eventName || String(payload.type || '')) as ChatStreamEvent['type']
  const nested =
    payload.data && typeof payload.data === 'object'
      ? (payload.data as Record<string, unknown>)
      : payload

  switch (type) {
    case 'meta':
      onEvent({
        type: 'meta',
        data: {
          conversationId: String(nested.conversationId || ''),
          messageId: String(nested.messageId || ''),
          pipelineTrace: nested.pipelineTrace as PipelineTrace,
        },
      })
      break
    case 'token':
      onEvent({
        type: 'token',
        data: { content: String(nested.content ?? nested.token ?? '') },
      })
      break
    case 'citations':
      onEvent({
        type: 'citations',
        data: (Array.isArray(nested) ? nested : nested.citations) as Citation[],
      })
      break
    case 'done':
      onEvent({
        type: 'done',
        data: {
          messageId: String(nested.messageId || ''),
          isMock: Boolean(nested.isMock),
        },
      })
      return true
    case 'error':
      onEvent({
        type: 'error',
        data: {
          code: String(nested.code || 'CHAT_STREAM_ERROR'),
          message: String(nested.message || 'AI 流式回答生成失败'),
        },
      })
      return true
    default:
      break
  }
  return false
}

async function streamRealChat(
  payload: ChatRequest,
  handlers: ChatStreamHandlers,
): Promise<void> {
  const response = await fetch(`${API_BASE_URL}/chat/stream`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      Accept: 'text/event-stream',
      Authorization: storage.getToken() ? `Bearer ${storage.getToken()}` : '',
      'X-Tenant-Id': storage.getTenantId(),
    },
    body: JSON.stringify(payload),
    signal: handlers.signal,
  })

  if (!response.ok) {
    let message = `AI 服务响应异常（HTTP ${response.status}）`
    try {
      const body = (await response.json()) as { message?: string }
      if (body?.message) message = body.message
    } catch {
      /* ignore non-json error */
    }
    if (response.status === 401) {
      storage.clearAuth()
      window.dispatchEvent(new CustomEvent('knowflow:unauthorized'))
    }
    throw new ApiError(message, response.status, response.status)
  }

  if (!response.body) {
    throw new ApiError('当前浏览器不支持流式响应', 500, 500)
  }

  const reader = response.body.getReader()
  const decoder = new TextDecoder('utf-8')
  let buffer = ''
  let finished = false

  try {
    while (!finished) {
      const { done, value } = await reader.read()
      if (done) break
      buffer += decoder.decode(value, { stream: true })
      const blocks = buffer.split(/\r?\n\r?\n/)
      buffer = blocks.pop() || ''
      for (const block of blocks) {
        if (emitSseBlock(block, handlers.onEvent)) {
          finished = true
          break
        }
      }
    }
    if (!finished && buffer.trim()) emitSseBlock(buffer, handlers.onEvent)
  } finally {
    reader.releaseLock()
  }
}

export const chatApi = {
  listConversations(): Promise<ConversationSummary[]> {
    if (USE_MOCK) return mockApi.chat.listConversations()
    return http
      .get<Record<string, unknown>[]>('/chat/conversations')
      .then((rows) => rows.map(conversationFromRaw))
  },

  getConversation(id: string): Promise<Conversation> {
    if (USE_MOCK) return mockApi.chat.getConversation(id)
    return http
      .get<Record<string, unknown>>(`/chat/conversations/${id}`)
      .then(conversationDetailFromRaw)
  },

  createConversation(): Promise<Conversation> {
    if (USE_MOCK) return mockApi.chat.createConversation()
    return http
      .post<Record<string, unknown>>('/chat/conversations')
      .then((raw) => ({ ...conversationFromRaw(raw), messages: [] }))
  },

  deleteConversation(id: string): Promise<void> {
    if (USE_MOCK) return mockApi.chat.deleteConversation(id)
    return http.delete<void>(`/chat/conversations/${id}`)
  },

  clearConversation(id: string): Promise<void> {
    if (USE_MOCK) return mockApi.chat.clearConversation(id)
    return http.delete<void>(`/chat/conversations/${id}/messages`)
  },

  suggestions(): Promise<{ title: string; hint: string }[]> {
    if (USE_MOCK) return mockApi.chat.suggestions()
    return Promise.resolve([])
  },

  /**
   * SSE 流式问答。
   * 真实后端：POST /chat/stream，Content-Type: text/event-stream。
   * 事件协议见 src/types（meta / token / citations / done / error）。
   */
  streamChat(payload: ChatRequest, handlers: ChatStreamHandlers): Promise<void> {
    if (USE_MOCK) return mockApi.chat.streamChat(payload, handlers)
    return streamRealChat(payload, handlers)
  },
}

import { USE_MOCK } from '@/config'
import type {
  EmbeddingModelOption,
  KnowledgeBase,
  KnowledgeListQuery,
  KnowledgePayload,
  PageResult,
} from '@/types'
import {
  embeddingFromRaw,
  knowledgeFromRaw,
  pageResult,
} from '../adapters'
import { http } from '../request'
import { mockApi } from '../mock'

function createBody(payload: KnowledgePayload): Record<string, unknown> {
  return {
    name: payload.name,
    description: payload.description,
    visibility: payload.permission,
    chunkSize: payload.chunkSize,
    chunkOverlap: payload.chunkOverlap,
    departmentIds: payload.departmentIds || [],
  }
}

export const knowledgeApi = {
  list(query: KnowledgeListQuery = {}): Promise<PageResult<KnowledgeBase>> {
    if (USE_MOCK) return mockApi.knowledge.list(query)
    return http
      .get<Record<string, unknown>>('/knowledge-bases', {
        page: query.page || 1,
        size: query.pageSize || 10,
        keyword: query.keyword || undefined,
        sort: query.sortBy || 'updatedAt',
      })
      .then((raw) => pageResult(raw, knowledgeFromRaw, query.page, query.pageSize))
  },

  detail(id: string): Promise<KnowledgeBase> {
    if (USE_MOCK) return mockApi.knowledge.detail(id)
    return http.get<Record<string, unknown>>(`/knowledge-bases/${id}`).then(knowledgeFromRaw)
  },

  create(payload: KnowledgePayload): Promise<KnowledgeBase> {
    if (USE_MOCK) return mockApi.knowledge.create(payload)
    return http
      .post<Record<string, unknown>>('/knowledge-bases', createBody(payload))
      .then(knowledgeFromRaw)
  },

  update(id: string, payload: KnowledgePayload): Promise<KnowledgeBase> {
    if (USE_MOCK) return mockApi.knowledge.update(id, payload)
    return http
      .put<Record<string, unknown>>(`/knowledge-bases/${id}`, {
        name: payload.name,
        description: payload.description,
        visibility: payload.permission,
        departmentIds: payload.departmentIds || [],
      })
      .then(knowledgeFromRaw)
  },

  remove(id: string): Promise<void> {
    if (USE_MOCK) return mockApi.knowledge.remove(id)
    return http.delete<void>(`/knowledge-bases/${id}`)
  },

  reindex(id: string): Promise<{ taskId: string; message: string }> {
    if (USE_MOCK) return mockApi.knowledge.reindex(id)
    return http
      .post<Record<string, unknown>>(`/knowledge-bases/${id}/reindex`)
      .then((raw) => ({ taskId: '', message: String(raw.message || '重建任务已入队') }))
  },

  embeddingModels(): Promise<EmbeddingModelOption[]> {
    if (USE_MOCK) return mockApi.knowledge.embeddingModels()
    return http
      .get<Record<string, unknown>[]>('/knowledge-bases/embedding-models')
      .then((rows) => rows.map(embeddingFromRaw))
  },
}

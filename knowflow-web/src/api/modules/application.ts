import { USE_MOCK } from '@/config'
import type { AiApplication, ApplicationPayload } from '@/types'
import { applicationFromRaw } from '../adapters'
import { http } from '../request'
import { mockApi } from '../mock'

function body(payload: ApplicationPayload): Record<string, unknown> {
  return {
    name: payload.name,
    type: payload.type,
    description: payload.description,
    llmModel: payload.llm,
    rerankModel: payload.rerank,
    knowledgeBaseIds: payload.boundKbIds.map((id) => Number(id)),
  }
}

export const applicationApi = {
  list(): Promise<AiApplication[]> {
    if (USE_MOCK) return mockApi.application.list()
    return http
      .get<Record<string, unknown>[]>('/applications')
      .then((rows) => rows.map(applicationFromRaw))
  },

  create(payload: ApplicationPayload): Promise<AiApplication> {
    if (USE_MOCK) return mockApi.application.create(payload)
    return http
      .post<Record<string, unknown>>('/applications', body(payload))
      .then(async (raw) => {
        const app = applicationFromRaw(raw)
        if (payload.published) {
          return applicationApi.togglePublish(app.id)
        }
        return app
      })
  },

  update(id: string, payload: ApplicationPayload): Promise<AiApplication> {
    if (USE_MOCK) return mockApi.application.update(id, payload)
    return http
      .put<Record<string, unknown>>(`/applications/${id}`, body(payload))
      .then(async (raw) => {
        const app = applicationFromRaw(raw)
        if (app.published !== payload.published) {
          return applicationApi.togglePublish(app.id)
        }
        return app
      })
  },

  togglePublish(id: string): Promise<AiApplication> {
    if (USE_MOCK) return mockApi.application.togglePublish(id)
    return http
      .patch<Record<string, unknown>>(`/applications/${id}/publish`)
      .then(applicationFromRaw)
  },

  remove(id: string): Promise<void> {
    if (USE_MOCK) return mockApi.application.remove(id)
    return http.delete<void>(`/applications/${id}`)
  },
}

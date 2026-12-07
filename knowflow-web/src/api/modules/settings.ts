import { USE_MOCK } from '@/config'
import type {
  ApiKey,
  CreatedApiKey,
  ModelSettings,
  ModelSettingsPayload,
  NotificationSettings,
} from '@/types'
import {
  apiKeyFromRaw,
  createdApiKeyFromRaw,
  modelSettingsFromRaw,
} from '../adapters'
import { http } from '../request'
import { mockApi } from '../mock'

export const settingsApi = {
  getModels(): Promise<ModelSettings> {
    if (USE_MOCK) return mockApi.settings.getModels()
    return http
      .get<Record<string, unknown>>('/settings/models')
      .then(modelSettingsFromRaw)
  },

  updateModels(payload: ModelSettingsPayload): Promise<ModelSettings> {
    if (USE_MOCK) return mockApi.settings.updateModels(payload)
    return http
      .put<Record<string, unknown>>('/settings/models', payload)
      .then(modelSettingsFromRaw)
  },

  listApiKeys(): Promise<ApiKey[]> {
    if (USE_MOCK) return mockApi.settings.listApiKeys()
    return http
      .get<Record<string, unknown>[]>('/settings/api-keys')
      .then((rows) => rows.map(apiKeyFromRaw))
  },

  createApiKey(name: string, expiresAt: string | undefined, scopes: string[]): Promise<CreatedApiKey> {
    if (USE_MOCK) return mockApi.settings.createApiKey(name, expiresAt, scopes)
    return http
      .post<Record<string, unknown>>('/settings/api-keys', {
        name,
        expiresAt: expiresAt || null,
        scopes,
      })
      .then(createdApiKeyFromRaw)
  },

  revokeApiKey(id: string): Promise<void> {
    if (USE_MOCK) return mockApi.settings.revokeApiKey(id)
    return http.delete<void>(`/settings/api-keys/${id}`)
  },

  getNotifications(): Promise<NotificationSettings> {
    if (USE_MOCK) return mockApi.settings.getNotifications()
    return http.get<NotificationSettings>('/settings/notifications')
  },

  updateNotifications(payload: NotificationSettings): Promise<NotificationSettings> {
    if (USE_MOCK) return mockApi.settings.updateNotifications(payload)
    return http.put<NotificationSettings>('/settings/notifications', payload)
  },
}

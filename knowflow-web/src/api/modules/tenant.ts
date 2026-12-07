import { ROLES } from '@/constants'
import { USE_MOCK } from '@/config'
import type { Role, Tenant, TenantSettingsPayload } from '@/types'
import { storage } from '@/utils/storage'
import { tenantFromWorkspace } from '../adapters'
import { http } from '../request'
import { mockApi } from '../mock'

export const tenantApi = {
  list(): Promise<Tenant[]> {
    if (USE_MOCK) return mockApi.tenant.list()
    return http
      .get<Record<string, unknown>[]>('/tenants')
      .then((rows) => rows.map(tenantFromWorkspace))
  },

  getCurrent(): Promise<Tenant> {
    if (USE_MOCK) return mockApi.tenant.getCurrent()
    return http.get<Record<string, unknown>>('/tenants/current').then(tenantFromWorkspace)
  },

  switchTenant(tenantId: string): Promise<Tenant> {
    if (USE_MOCK) return mockApi.tenant.switchTenant(tenantId)
    return http
      .post<Record<string, unknown>>('/tenants/switch', { tenantId: Number(tenantId) })
      .then(tenantFromWorkspace)
  },

  update(payload: TenantSettingsPayload): Promise<Tenant> {
    if (USE_MOCK) return mockApi.tenant.update(payload)
    const tenantId = storage.getTenantId()
    return http
      .put<Record<string, unknown>>(`/tenants/${tenantId}`, { name: payload.name })
      .then(tenantFromWorkspace)
  },

  roles(): Promise<Role[]> {
    return Promise.resolve(ROLES)
  },
}

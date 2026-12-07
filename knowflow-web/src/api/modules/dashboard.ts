import { USE_MOCK } from '@/config'
import type { DashboardStats } from '@/types'
import { dashboardFromRaw } from '../adapters'
import { http } from '../request'
import { mockApi } from '../mock'

export const dashboardApi = {
  stats(): Promise<DashboardStats> {
    if (USE_MOCK) return mockApi.dashboard.stats()
    return http.get<Record<string, unknown>>('/dashboard/stats').then(dashboardFromRaw)
  },
}

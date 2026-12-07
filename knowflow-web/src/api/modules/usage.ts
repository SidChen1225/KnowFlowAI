import { USE_MOCK } from '@/config'
import type { UsageRange, UsageStats } from '@/types'
import { usageFromRaw } from '../adapters'
import { http } from '../request'
import { mockApi } from '../mock'

export const usageApi = {
  stats(range: UsageRange): Promise<UsageStats> {
    if (USE_MOCK) return mockApi.usage.stats(range)
    return http
      .get<Record<string, unknown>>('/usage/stats', { range })
      .then(usageFromRaw)
  },
}

import {
  REFRESH_TOKEN_KEY,
  ROLE_KEY,
  TENANT_KEY,
  TOKEN_KEY,
  USER_KEY,
} from '@/config'
import type { RoleCode, User } from '@/types'

function safeParse<T>(raw: string | null): T | null {
  if (!raw) return null
  try {
    return JSON.parse(raw) as T
  } catch {
    return null
  }
}

export const storage = {
  getToken: (): string => localStorage.getItem(TOKEN_KEY) || '',
  setToken: (token: string): void => {
    if (token) localStorage.setItem(TOKEN_KEY, token)
    else localStorage.removeItem(TOKEN_KEY)
  },
  getRefreshToken: (): string => localStorage.getItem(REFRESH_TOKEN_KEY) || '',
  setRefreshToken: (token: string): void => {
    if (token) localStorage.setItem(REFRESH_TOKEN_KEY, token)
    else localStorage.removeItem(REFRESH_TOKEN_KEY)
  },
  getUser: (): User | null => safeParse<User>(localStorage.getItem(USER_KEY)),
  setUser: (user: User | null): void => {
    if (user) localStorage.setItem(USER_KEY, JSON.stringify(user))
    else localStorage.removeItem(USER_KEY)
  },
  getTenantId: (): string => localStorage.getItem(TENANT_KEY) || '',
  setTenantId: (tenantId: string): void => {
    if (tenantId) localStorage.setItem(TENANT_KEY, tenantId)
    else localStorage.removeItem(TENANT_KEY)
  },
  getRole: (): RoleCode | null => localStorage.getItem(ROLE_KEY) as RoleCode | null,
  setRole: (role: RoleCode): void => localStorage.setItem(ROLE_KEY, role),
  clearAuth: (): void => {
    localStorage.removeItem(TOKEN_KEY)
    localStorage.removeItem(REFRESH_TOKEN_KEY)
    localStorage.removeItem(USER_KEY)
    localStorage.removeItem(TENANT_KEY)
    localStorage.removeItem(ROLE_KEY)
  },
}

import { USE_MOCK } from '@/config'
import type { AuthSession, LoginPayload, RegisterPayload, User } from '@/types'
import { storage } from '@/utils/storage'
import { authSession, userFromMe } from '../adapters'
import { http } from '../request'
import { mockApi } from '../mock'

export const authApi = {
  login(payload: LoginPayload): Promise<AuthSession> {
    if (USE_MOCK) return mockApi.auth.login(payload)
    return http
      .post<Record<string, unknown>>('/auth/login', {
        account: payload.email,
        password: payload.password,
      })
      .then(authSession)
  },

  register(payload: RegisterPayload): Promise<AuthSession> {
    if (USE_MOCK) return mockApi.auth.register(payload)
    const username = payload.email.split('@')[0].replace(/[^a-zA-Z0-9_]/g, '_')
    return http
      .post<Record<string, unknown>>('/auth/register', {
        username,
        email: payload.email,
        password: payload.password,
        companyName: payload.companyName,
        displayName: payload.adminName,
      })
      .then(authSession)
  },

  logout(): Promise<void> {
    if (USE_MOCK) return mockApi.auth.logout()
    return http.post<void>('/auth/logout')
  },

  getProfile(): Promise<User> {
    if (USE_MOCK) return mockApi.auth.getProfile()
    return http
      .get<Record<string, unknown>>('/auth/me')
      .then((raw) => userFromMe(raw, storage.getTenantId()))
  },
}

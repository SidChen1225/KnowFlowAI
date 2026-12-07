import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import { authApi } from '@/api/modules/auth'
import { tenantApi } from '@/api/modules/tenant'
import { setMockContext } from '@/api/mock/context'
import type {
  AuthSession,
  LoginPayload,
  RegisterPayload,
  RoleCode,
  Tenant,
  User,
} from '@/types'
import { storage } from '@/utils/storage'
import { ROLE_MAP } from '@/constants'

export const useAuthStore = defineStore('auth', () => {
  const token = ref(storage.getToken())
  const refreshToken = ref(storage.getRefreshToken())
  const user = ref<User | null>(storage.getUser())
  const tenants = ref<Tenant[]>([])
  const currentTenantId = ref(storage.getTenantId() || user.value?.tenantId || '')
  const roleCode = ref<RoleCode>(storage.getRole() || user.value?.roleCode || 'ADMIN')
  const loading = ref(false)
  const initialized = ref(false)

  const isAuthenticated = computed(() => Boolean(token.value && user.value))
  const currentTenant = computed<Tenant | null>(
    () => tenants.value.find((tenant) => tenant.id === currentTenantId.value) || null,
  )
  const currentRole = computed(() => ROLE_MAP[roleCode.value])
  const roleLabel = computed(() =>
    roleCode.value === 'OWNER'
      ? '所有者'
      : roleCode.value === 'ADMIN'
        ? '管理员'
        : roleCode.value === 'KNOWLEDGE_MANAGER'
          ? '知识库管理员'
          : '成员',
  )

  function syncMockContext(): void {
    if (roleCode.value) {
      setMockContext({
        tenantId: currentTenantId.value,
        roleCode: roleCode.value,
        currentUserEmail: user.value?.email || 'lin.chen@starlight-tech.cn',
      })
    }
  }

  function persist(): void {
    storage.setToken(token.value)
    storage.setRefreshToken(refreshToken.value)
    storage.setUser(user.value)
    storage.setTenantId(currentTenantId.value)
    storage.setRole(roleCode.value)
    syncMockContext()
  }

  function applySession(session: AuthSession): void {
    token.value = session.accessToken
    refreshToken.value = session.refreshToken
    user.value = session.user
    tenants.value = session.tenants
    currentTenantId.value =
      session.currentTenantId ||
      session.tenants.find((tenant) => tenant.id === session.user.tenantId)?.id ||
      session.tenants[0]?.id ||
      ''
    roleCode.value = session.user.roleCode
    persist()
  }

  async function login(payload: LoginPayload): Promise<void> {
    loading.value = true
    try {
      const session = await authApi.login(payload)
      applySession(session)
      initialized.value = true
    } finally {
      loading.value = false
    }
  }

  async function register(payload: RegisterPayload): Promise<void> {
    loading.value = true
    try {
      const session = await authApi.register(payload)
      applySession(session)
      initialized.value = true
    } finally {
      loading.value = false
    }
  }

  async function bootstrap(): Promise<void> {
    if (initialized.value) return
    initialized.value = true
    if (!token.value) return
    syncMockContext()
    try {
      const profile = await authApi.getProfile()
      user.value = { ...profile, roleCode: roleCode.value }
      const list = await tenantApi.list()
      tenants.value = list
      if (!currentTenantId.value || !list.some((tenant) => tenant.id === currentTenantId.value)) {
        currentTenantId.value = list[0]?.id || ''
      }
      const current = list.find((tenant) => tenant.id === currentTenantId.value)
      if (current?.roleCode) roleCode.value = current.roleCode
      persist()
    } catch {
      clearSession()
    }
  }

  async function refreshProfile(): Promise<void> {
    const profile = await authApi.getProfile()
    user.value = profile
    storage.setUser(profile)
  }

  async function switchTenant(tenantId: string): Promise<Tenant> {
    if (tenantId === currentTenantId.value) {
      const existing = currentTenant.value
      if (existing) return existing
    }
    const tenant = await tenantApi.switchTenant(tenantId)
    currentTenantId.value = tenant.id
    if (tenant.roleCode) roleCode.value = tenant.roleCode
    if (user.value) {
      user.value = { ...user.value, tenantId: tenant.id, roleCode: roleCode.value }
    }
    persist()
    return tenant
  }

  function setSimulatedRole(role: RoleCode): void {
    roleCode.value = role
    persist()
  }

  function clearSession(): void {
    token.value = ''
    refreshToken.value = ''
    user.value = null
    tenants.value = []
    currentTenantId.value = ''
    roleCode.value = 'ADMIN'
    storage.clearAuth()
  }

  async function logout(): Promise<void> {
    try {
      if (token.value) await authApi.logout()
    } finally {
      clearSession()
    }
  }

  function hasRole(...roles: RoleCode[]): boolean {
    return roles.includes(roleCode.value)
  }

  return {
    token,
    refreshToken,
    user,
    tenants,
    currentTenantId,
    currentTenant,
    roleCode,
    currentRole,
    roleLabel,
    loading,
    isAuthenticated,
    login,
    register,
    bootstrap,
    refreshProfile,
    switchTenant,
    setSimulatedRole,
    clearSession,
    logout,
    hasRole,
  }
})

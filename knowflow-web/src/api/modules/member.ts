import { ROLES } from '@/constants'
import { USE_MOCK } from '@/config'
import type {
  InviteMemberPayload,
  Role,
  RoleCode,
  TenantMember,
} from '@/types'
import { memberFromRaw, roleCode } from '../adapters'
import { http } from '../request'
import { mockApi } from '../mock'

function toBackendRole(code: RoleCode): string {
  if (code === 'OWNER') return 'OWNER'
  if (code === 'KNOWLEDGE_MANAGER') return 'KNOWLEDGE_MANAGER'
  return code === 'MEMBER' ? 'MEMBER' : 'ADMIN'
}

export const memberApi = {
  list(): Promise<TenantMember[]> {
    if (USE_MOCK) return mockApi.member.list()
    return http
      .get<Record<string, unknown>[]>('/tenants/members')
      .then((rows) => rows.map(memberFromRaw))
  },

  roles(): Promise<Role[]> {
    if (USE_MOCK) return mockApi.member.roles()
    return Promise.resolve(ROLES)
  },

  invite(payload: InviteMemberPayload): Promise<TenantMember> {
    if (USE_MOCK) return mockApi.member.invite(payload)
    return http
      .post<Record<string, unknown>>('/tenants/members/invitations', {
        email: payload.email,
        role: toBackendRole(payload.roleCode),
      })
      .then((raw) => ({
        id: String(raw.id || ''),
        tenantId: '',
        userId: '',
        name: payload.name,
        email: payload.email,
        avatar: payload.name.slice(0, 1).toUpperCase(),
        department: payload.department,
        departmentId: '',
        roleCode: roleCode(raw.role || payload.roleCode),
        roleName: payload.roleCode,
        joinedAt: '',
        lastActiveAt: '',
        status: 'active' as const,
      }))
  },

  updateRole(id: string, role: RoleCode): Promise<TenantMember> {
    if (USE_MOCK) return mockApi.member.updateRole(id, role)
    return http
      .put<Record<string, unknown>>(`/tenants/members/${id}/role`, {
        role: toBackendRole(role),
      })
      .then(memberFromRaw)
  },

  updateDepartment(id: string, departmentId: string): Promise<TenantMember> {
    if (USE_MOCK) {
      return memberApi.list().then((rows) => {
        const member = rows.find((row) => row.id === id)
        if (!member) throw new Error('成员不存在')
        return { ...member, departmentId }
      })
    }
    return http
      .put<Record<string, unknown>>(`/tenants/members/${id}/department`, {
        departmentId: departmentId || null,
      })
      .then(memberFromRaw)
  },

  updateStatus(id: string, status: 'active' | 'disabled'): Promise<TenantMember> {
    if (USE_MOCK) return mockApi.member.toggleStatus(id)
    return http
      .put<Record<string, unknown>>(`/tenants/members/${id}/status`, {
        status: status === 'active' ? 'ACTIVE' : 'DISABLED',
      })
      .then(memberFromRaw)
  },

  toggleStatus(id: string): Promise<TenantMember> {
    if (USE_MOCK) return mockApi.member.toggleStatus(id)
    return Promise.reject(new Error('请使用 updateStatus 指定成员状态'))
  },

  remove(id: string): Promise<void> {
    if (USE_MOCK) return mockApi.member.remove(id)
    return http.delete<void>(`/tenants/members/${id}`)
  },
}

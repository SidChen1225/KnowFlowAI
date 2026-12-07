import { USE_MOCK } from '@/config'
import type { Department } from '@/types'
import { http } from '../request'

let mockDepartments: Department[] = [
  { id: '1', parentId: '', name: '产品研发部', sortOrder: 10, status: 'ACTIVE' },
  { id: '2', parentId: '', name: '客户成功部', sortOrder: 20, status: 'ACTIVE' },
]

export const departmentApi = {
  list(): Promise<Department[]> {
    if (USE_MOCK) return Promise.resolve([...mockDepartments])
    return http
      .get<Record<string, unknown>[]>('/tenants/departments')
      .then((rows) =>
        rows.map((raw) => ({
          id: String(raw.id || ''),
          parentId: raw.parentId ? String(raw.parentId) : '',
          name: String(raw.name || ''),
          sortOrder: Number(raw.sortOrder || 0),
          status: String(raw.status || 'ACTIVE') === 'ACTIVE' ? 'ACTIVE' : 'DISABLED',
        })),
      )
  },

  create(name: string, parentId?: string, sortOrder = 0): Promise<Department> {
    if (USE_MOCK) {
      const department: Department = {
        id: String(mockDepartments.length + 1),
        parentId: parentId || '',
        name,
        sortOrder,
        status: 'ACTIVE',
      }
      mockDepartments = [...mockDepartments, department]
      return Promise.resolve(department)
    }
    return http
      .post<Record<string, unknown>>('/tenants/departments', {
        name,
        parentId: parentId || null,
        sortOrder,
      })
      .then((raw) => ({
        id: String(raw.id || ''),
        parentId: raw.parentId ? String(raw.parentId) : '',
        name: String(raw.name || ''),
        sortOrder: Number(raw.sortOrder || 0),
        status: String(raw.status || 'ACTIVE') === 'ACTIVE' ? 'ACTIVE' : 'DISABLED',
      }))
  },
}

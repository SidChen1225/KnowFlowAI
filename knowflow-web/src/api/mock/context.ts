import type { RoleCode } from '@/types'

/**
 * Mock 服务端上下文。
 * 真实后端会从 JWT 中解析 tenant_id / user_id / role；
 * mock 模式用该对象模拟同样的服务端隔离行为。
 */
interface MockContext {
  tenantId: string
  roleCode: RoleCode
  currentUserEmail: string
}

const context: MockContext = {
  tenantId: 'tnt_xingchen_01',
  roleCode: 'ADMIN',
  currentUserEmail: 'lin.chen@starlight-tech.cn',
}

export function setMockContext(patch: Partial<MockContext>): void {
  Object.assign(context, patch)
}

export function getMockContext(): Readonly<MockContext> {
  return context
}

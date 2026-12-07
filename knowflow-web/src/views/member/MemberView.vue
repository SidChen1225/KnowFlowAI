<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  Building2,
  Check,
  KeyRound,
  RefreshCw,
  ShieldAlert,
  ShieldCheck,
  Trash2,
  UserCheck,
  UserCog,
  UserPlus,
  UserX,
  Users,
} from 'lucide-vue-next'
import PageHeader from '@/components/base/PageHeader.vue'
import EmptyState from '@/components/base/EmptyState.vue'
import InviteMemberDialog from '@/components/member/InviteMemberDialog.vue'
import DepartmentManageDialog from '@/components/member/DepartmentManageDialog.vue'
import { memberApi } from '@/api/modules/member'
import { departmentApi } from '@/api/modules/department'
import { getErrorMessage } from '@/api/errors'
import { ROLES, ROLE_MAP } from '@/constants'
import { useAuthStore } from '@/stores/auth'
import type { Department, RoleCode, TenantMember } from '@/types'

const auth = useAuthStore()

const loading = ref(true)
const errorText = ref('')
const members = ref<TenantMember[]>([])
const departments = ref<Department[]>([])
const showInvite = ref(false)
const showDepartments = ref(false)
const updatingRoleId = ref('')
const updatingStatusId = ref('')
const updatingDepartmentId = ref('')
const removingId = ref('')

const activeCount = computed(
  () => members.value.filter((member) => member.status === 'active').length,
)
const adminCount = computed(
  () => members.value.filter(
    (member) => member.roleCode === 'ADMIN' || member.roleCode === 'OWNER',
  ).length,
)
const canManage = computed(
  () => auth.roleCode === 'OWNER' || auth.roleCode === 'ADMIN',
)

function canManageMember(member: TenantMember): boolean {
  if (member.userId === auth.user?.id) return false
  if (auth.roleCode === 'OWNER') {
    return ['ADMIN', 'KNOWLEDGE_MANAGER', 'MEMBER'].includes(member.roleCode)
  }
  if (auth.roleCode === 'ADMIN') {
    return member.roleCode === 'KNOWLEDGE_MANAGER' || member.roleCode === 'MEMBER'
  }
  return false
}

function assignableRoles(member: TenantMember): RoleCode[] {
  if (!canManageMember(member)) return []
  if (auth.roleCode === 'OWNER') {
    return ['ADMIN', 'KNOWLEDGE_MANAGER', 'MEMBER']
  }
  return ['KNOWLEDGE_MANAGER', 'MEMBER']
}

async function loadMembers(): Promise<void> {
  loading.value = true
  errorText.value = ''
  try {
    members.value = await memberApi.list()
  } catch (error) {
    errorText.value = getErrorMessage(error, '成员列表加载失败')
  } finally {
    loading.value = false
  }
}

async function loadDepartments(): Promise<void> {
  try {
    departments.value = await departmentApi.list()
  } catch {
    departments.value = []
  }
}

function departmentName(member: TenantMember): string {
  return (
    departments.value.find((department) => department.id === member.departmentId)?.name ||
    member.department ||
    '未分配'
  )
}

async function changeDepartment(
  member: TenantMember,
  departmentId: string,
): Promise<void> {
  if (!canManageMember(member)) return
  updatingDepartmentId.value = member.id
  try {
    const updated = await memberApi.updateDepartment(member.id, departmentId)
    const index = members.value.findIndex((item) => item.id === member.id)
    if (index >= 0) members.value[index] = updated
    ElMessage.success(`已更新 ${member.name} 的所属部门`)
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '更新成员部门失败'))
  } finally {
    updatingDepartmentId.value = ''
  }
}

function switchRole(role: RoleCode): void {
  if (role === auth.roleCode) return
  auth.setSimulatedRole(role)
  ElMessage.info(`已切换前端权限视角为「${ROLE_MAP[role].nameZh}」，受限知识库已实时过滤`)
}

async function handleInvited(): Promise<void> {
  await loadMembers()
}

async function changeRole(member: TenantMember, roleCode: RoleCode): Promise<void> {
  if (!canManageMember(member) || roleCode === member.roleCode) return
  updatingRoleId.value = member.id
  try {
    const updated = await memberApi.updateRole(member.id, roleCode)
    const index = members.value.findIndex((item) => item.id === member.id)
    if (index >= 0) members.value[index] = updated
    ElMessage.success(`已将 ${member.name} 的角色更新为「${updated.roleName}」`)
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '更新成员角色失败'))
    await loadMembers()
  } finally {
    updatingRoleId.value = ''
  }
}

async function toggleStatus(member: TenantMember): Promise<void> {
  if (!canManageMember(member)) return
  const nextStatus = member.status === 'active' ? 'disabled' : 'active'
  if (nextStatus === 'disabled') {
    try {
      await ElMessageBox.confirm(
        `停用成员「${member.name}」后，其现有登录会话将立即失效，重新启用后需重新登录。`,
        '确认停用成员？',
        { confirmButtonText: '停用成员', cancelButtonText: '取消', type: 'warning' },
      )
    } catch {
      return
    }
  }
  updatingStatusId.value = member.id
  try {
    const updated = await memberApi.updateStatus(member.id, nextStatus)
    const index = members.value.findIndex((item) => item.id === member.id)
    if (index >= 0) members.value[index] = updated
    ElMessage.info(`成员 ${member.name} 状态已变更为「${updated.status === 'active' ? '正常' : '已禁用'}」`)
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '更新成员状态失败'))
  } finally {
    updatingStatusId.value = ''
  }
}

async function removeMember(member: TenantMember): Promise<void> {
  if (!canManageMember(member)) return
  try {
    await ElMessageBox.confirm(
      `移除成员「${member.name}」后，其将无法继续访问当前租户的知识库与问答记录。`,
      '确认移除成员？',
      { confirmButtonText: '移除成员', cancelButtonText: '取消', type: 'warning' },
    )
  } catch {
    return
  }
  removingId.value = member.id
  try {
    await memberApi.remove(member.id)
    members.value = members.value.filter((item) => item.id !== member.id)
    ElMessage.warning(`已从当前租户移除成员 ${member.name}`)
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '移除成员失败'))
  } finally {
    removingId.value = ''
  }
}

onMounted(() => {
  void loadMembers()
  void loadDepartments()
})
</script>

<template>
  <div class="page-container">
    <PageHeader
      title="成员与权限"
      subtitle="管理当前租户成员角色与知识库 ACL 访问隔离策略。前端角色视角切换仅用于演示，真实权限必须由后端校验。"
    >
      <template #actions>
        <button class="btn btn-secondary" @click="loadMembers">
          <RefreshCw :size="13" /> 刷新
        </button>
        <button v-if="canManage" class="btn btn-secondary" @click="showDepartments = true">
          <Building2 :size="13" /> 部门管理
        </button>
        <button v-if="canManage" class="btn btn-primary" @click="showInvite = true">
          <UserPlus :size="14" /> 邀请成员
        </button>
      </template>
    </PageHeader>

    <div class="member-summary">
      <div class="member-summary-card">
        <span class="summary-icon blue"><Users :size="15" /></span>
        <div><strong>{{ members.length }}</strong><span>租户成员</span></div>
      </div>
      <div class="member-summary-card">
        <span class="summary-icon green"><UserCheck :size="15" /></span>
        <div><strong>{{ activeCount }}</strong><span>正常状态</span></div>
      </div>
      <div class="member-summary-card">
        <span class="summary-icon amber"><ShieldCheck :size="15" /></span>
        <div><strong>{{ adminCount }}</strong><span>企业管理员</span></div>
      </div>
      <div class="member-summary-tenant">
        <span class="mono">tenant_id: {{ auth.currentTenantId }}</span>
        <span>{{ auth.currentTenant?.planName }} · {{ auth.currentTenant?.industry }}</span>
      </div>
    </div>

    <div class="member-top-grid" style="margin-top: 18px">
      <section class="card card-pad security-panel">
        <div class="panel-head">
          <h2 class="card-title">
            <ShieldCheck :size="14" style="color: var(--brand-600)" />
            多租户隔离与后端权限校验架构规范
          </h2>
          <span class="badge badge-green">Zero-Trust Backend</span>
        </div>
        <ul class="security-rules">
          <li>
            <strong>全表租户隔离：</strong>
            <code>knowledge_bases</code>、<code>documents</code>、<code>document_chunks</code>、
            <code>conversations</code> 均包含非空 <code>tenant_id</code> 字段与联合索引。
          </li>
          <li>
            <strong>服务端身份识别：</strong>
            后端只从已验签的 JWT / Session 提取 <code>ctx_tenant_id</code> 与
            <code>ctx_user_id</code>，严禁信任请求体中的 tenant_id 或 role 参数。
          </li>
          <li>
            <strong>向量检索强制过滤：</strong>
            pgvector 相似度查询强制拼接
            <code>WHERE tenant_id = :ctx_tenant_id AND kb_id IN (:authorized_kb_ids)</code>，
            彻底阻断跨租户越权。
          </li>
          <li>
            <strong>最小权限原则：</strong>
            知识库 ACL 在服务端二次校验，普通成员访问「仅管理员」库时返回 403，
            而不是仅依赖前端隐藏菜单。
          </li>
        </ul>
      </section>

      <section class="card role-simulator">
        <div class="panel-head">
          <h2 class="card-title">
            <UserCog :size="14" style="color: var(--brand-600)" />
            前端权限视角实时模拟
          </h2>
          <span class="badge badge-blue">仅演示</span>
        </div>
        <p class="role-simulator-desc">
          切换角色后，系统模拟后端 ACL 校验效果。例如切换为「普通成员」后，
          「仅管理员」机密知识库将自动隐藏且无法被问答检索。
        </p>
        <div class="role-list">
          <button
            v-for="role in ROLES"
            :key="role.code"
            class="role-simulator-item"
            :class="{ active: auth.roleCode === role.code }"
            @click="switchRole(role.code)"
          >
            <div class="role-simulator-copy">
              <strong>{{ role.nameZh }} <span class="mono">{{ role.name }}</span></strong>
              <span>{{ role.description }}</span>
              <small>{{ role.permissions.join(' · ') }}</small>
            </div>
            <Check v-if="auth.roleCode === role.code" :size="14" />
          </button>
        </div>
        <div class="role-warning">
          <ShieldAlert :size="11" />
          角色切换只影响前端数据过滤，不构成任何真实授权。
        </div>
      </section>
    </div>

    <section class="card table-card" style="margin-top: 18px">
      <div class="member-table-head">
        <div>
          <h2 class="card-title">租户成员</h2>
          <p class="card-subtitle">RBAC 角色变更会即时影响知识库访问范围</p>
        </div>
        <span class="badge badge-slate">{{ members.length }} 名成员</span>
      </div>

      <div v-if="loading" style="padding: 12px">
        <div v-for="index in 5" :key="index" class="skeleton" style="height: 50px; margin-bottom: 7px" />
      </div>

      <div v-else-if="errorText">
        <EmptyState title="成员加载失败" :description="errorText">
          <template #icon><ShieldAlert :size="22" /></template>
          <template #action>
            <button class="btn btn-primary" @click="loadMembers">
              <RefreshCw :size="13" /> 重新加载
            </button>
          </template>
        </EmptyState>
      </div>

      <div v-else-if="!members.length">
        <EmptyState title="暂无租户成员" description="邀请成员加入租户，共同维护企业知识库。">
          <template #icon><Users :size="22" /></template>
          <template #action>
            <button v-if="canManage" class="btn btn-primary" @click="showInvite = true">
              <UserPlus :size="13" /> 邀请成员
            </button>
          </template>
        </EmptyState>
      </div>

      <div v-else class="table-wrap">
        <table class="data-table">
          <thead>
            <tr>
              <th>成员信息 (user_id)</th>
              <th>所属部门</th>
              <th>权限角色 (RBAC)</th>
              <th>加入时间</th>
              <th>账号状态</th>
              <th style="text-align: right">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="member in members" :key="member.id">
              <td>
                <div class="member-cell">
                  <span class="member-avatar">{{ member.avatar }}</span>
                  <div>
                    <strong>
                      {{ member.name }}
                      <span class="mono member-id">({{ member.userId }})</span>
                    </strong>
                    <small>{{ member.email }}</small>
                  </div>
                </div>
              </td>
              <td>
                <el-select
                  v-if="canManageMember(member)"
                  :model-value="member.departmentId"
                  size="small"
                  clearable
                  placeholder="未分配"
                  style="width: 150px"
                  :disabled="updatingDepartmentId === member.id"
                  @change="(value: string) => changeDepartment(member, value || '')"
                >
                  <el-option
                    v-for="department in departments"
                    :key="department.id"
                    :value="department.id"
                    :label="department.name"
                  />
                </el-select>
                <span v-else>{{ departmentName(member) }}</span>
              </td>
              <td>
                <el-select
                  v-if="canManageMember(member)"
                  :model-value="member.roleCode"
                  size="small"
                  style="width: 178px"
                  :disabled="updatingRoleId === member.id"
                  @change="(value: RoleCode) => changeRole(member, value)"
                >
                  <el-option
                    v-for="roleCode in assignableRoles(member)"
                    :key="roleCode"
                    :value="roleCode"
                    :label="ROLE_MAP[roleCode]?.nameZh || roleCode"
                  />
                </el-select>
                <span v-else class="badge badge-slate">
                  {{ ROLE_MAP[member.roleCode]?.nameZh || member.roleCode }}
                </span>
              </td>
              <td>{{ member.joinedAt }}</td>
              <td>
                <span class="member-status" :class="member.status">
                  <span class="status-dot" />
                  {{ member.status === 'active' ? '正常' : '已禁用' }}
                </span>
                <span class="last-active">{{ member.lastActiveAt }}</span>
              </td>
              <td>
                <div class="member-actions">
                  <button
                    class="action-link"
                    :class="member.status === 'active' ? 'danger' : 'success'"
                    v-if="canManageMember(member)"
                    :disabled="updatingStatusId === member.id"
                    @click="toggleStatus(member)"
                  >
                    <UserX v-if="member.status === 'active'" :size="11" />
                    <UserCheck v-else :size="11" />
                    {{ member.status === 'active' ? '禁用' : '启用' }}
                  </button>
                  <button
                    v-if="canManageMember(member)"
                    class="icon-btn danger"
                    title="移除成员"
                    :disabled="removingId === member.id"
                    @click="removeMember(member)"
                  >
                    <Trash2 :size="12" />
                  </button>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>

    <div class="member-footer-note">
      <KeyRound :size="12" />
      当前登录账号：{{ auth.user?.email }} · 企业管理员数量至少保留 1 名，后端与 Mock 均会校验。
    </div>

    <InviteMemberDialog v-model="showInvite" @invited="handleInvited" />
    <DepartmentManageDialog
      v-model="showDepartments"
      @changed="loadDepartments"
    />
  </div>
</template>

<style scoped>
.member-summary {
  display: grid;
  grid-template-columns: repeat(3, minmax(130px, 1fr)) minmax(250px, 2fr);
  gap: 10px;
}
.member-summary-card {
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 10px;
  padding: 11px;
  display: flex;
  align-items: center;
  gap: 9px;
  box-shadow: var(--card-shadow);
}
.summary-icon {
  width: 30px;
  height: 30px;
  border-radius: 8px;
  display: flex;
  align-items: center;
  justify-content: center;
  flex: 0 0 30px;
}
.summary-icon.blue {
  background: var(--brand-50);
  color: var(--brand-600);
}
.summary-icon.green {
  background: var(--green-bg);
  color: var(--green);
}
.summary-icon.amber {
  background: var(--amber-bg);
  color: var(--amber);
}
.member-summary-card strong {
  display: block;
  font-size: 17px;
  line-height: 1;
  color: var(--ink-900);
}
.member-summary-card span {
  display: block;
  margin-top: 4px;
  font-size: 8px;
  color: var(--ink-400);
}
.member-summary-tenant {
  border: 1px dashed var(--line);
  background: #f8fafc;
  border-radius: 10px;
  padding: 11px 13px;
  display: flex;
  flex-direction: column;
  justify-content: center;
  gap: 4px;
  font-size: 8px;
  color: var(--ink-400);
}
.member-summary-tenant .mono {
  color: var(--brand-600);
  font-size: 9px;
}
.member-top-grid {
  display: grid;
  grid-template-columns: 1.15fr 0.85fr;
  gap: 18px;
  align-items: start;
}
.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 10px;
}
.panel-head .card-title {
  display: flex;
  align-items: center;
  gap: 5px;
}
.security-rules {
  display: flex;
  flex-direction: column;
  gap: 7px;
  padding: 0;
  margin: 0;
  list-style: none;
}
.security-rules li {
  position: relative;
  padding-left: 10px;
  font-size: 9px;
  line-height: 1.7;
  color: var(--ink-500);
}
.security-rules li::before {
  content: '•';
  position: absolute;
  left: 0;
  color: var(--brand-500);
}
.security-rules strong {
  color: var(--ink-700);
  font-weight: 600;
}
.security-rules code {
  font-family: 'JetBrains Mono', monospace;
  background: #f1f5f9;
  border-radius: 2px;
  padding: 0 3px;
  font-size: 7px;
  color: var(--ink-700);
}
.role-simulator {
  background: rgba(239, 246, 255, 0.45);
  border-color: var(--brand-200);
  padding: 16px;
}
.role-simulator-desc {
  font-size: 8px;
  line-height: 1.65;
  color: var(--ink-500);
  margin-bottom: 9px;
}
.role-list {
  display: flex;
  flex-direction: column;
  gap: 5px;
}
.role-simulator-item {
  width: 100%;
  border: 1px solid var(--line);
  border-radius: 8px;
  background: #fff;
  padding: 8px 9px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  text-align: left;
  transition: all 0.15s ease;
}
.role-simulator-item:hover {
  border-color: var(--brand-400);
}
.role-simulator-item.active {
  background: var(--brand-600);
  border-color: var(--brand-600);
  color: #fff;
}
.role-simulator-copy {
  min-width: 0;
}
.role-simulator-copy strong {
  display: block;
  font-size: 9px;
  font-weight: 600;
}
.role-simulator-copy strong .mono {
  font-size: 7px;
  font-weight: 400;
  opacity: 0.6;
}
.role-simulator-copy > span {
  display: block;
  margin-top: 2px;
  font-size: 8px;
  opacity: 0.7;
}
.role-simulator-copy small {
  display: block;
  margin-top: 3px;
  font-size: 7px;
  opacity: 0.55;
}
.role-warning {
  display: flex;
  align-items: center;
  gap: 4px;
  margin-top: 8px;
  font-size: 7px;
  color: #92400e;
}
.member-table-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 13px 16px;
  border-bottom: 1px solid var(--line-soft);
}
.member-cell {
  display: flex;
  align-items: center;
  gap: 8px;
}
.member-avatar {
  width: 29px;
  height: 29px;
  border-radius: 50%;
  background: var(--brand-100);
  color: var(--brand-700);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 9px;
  font-weight: 700;
  flex: 0 0 29px;
}
.member-cell strong {
  display: block;
  font-size: 9px;
  color: var(--ink-800);
}
.member-id {
  font-size: 7px;
  color: var(--ink-400);
  font-weight: 400;
}
.member-cell small {
  display: block;
  margin-top: 2px;
  font-size: 8px;
  color: var(--ink-400);
}
.member-status {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 8px;
  font-weight: 500;
  border-radius: 999px;
  padding: 2px 6px;
}
.member-status.active {
  color: #047857;
  background: var(--green-bg);
}
.member-status.disabled {
  color: #be123c;
  background: var(--rose-bg);
}
.status-dot {
  width: 4px;
  height: 4px;
  border-radius: 50%;
  background: currentColor;
}
.last-active {
  display: block;
  margin-top: 3px;
  font-size: 7px;
  color: var(--ink-400);
}
.member-actions {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 4px;
}
.action-link {
  border: 0;
  background: transparent;
  display: inline-flex;
  align-items: center;
  gap: 3px;
  font-size: 8px;
  font-weight: 500;
  border-radius: 4px;
  padding: 3px 5px;
}
.action-link.danger {
  color: #be123c;
}
.action-link.danger:hover {
  background: var(--rose-bg);
}
.action-link.success {
  color: #047857;
}
.action-link.success:hover {
  background: var(--green-bg);
}
.icon-btn.danger:hover {
  color: var(--rose);
  background: var(--rose-bg);
}
.member-footer-note {
  display: flex;
  align-items: center;
  gap: 5px;
  padding: 10px 2px;
  font-size: 8px;
  color: var(--ink-400);
}
@media (max-width: 1000px) {
  .member-top-grid {
    grid-template-columns: 1fr;
  }
  .member-summary {
    grid-template-columns: repeat(3, 1fr);
  }
  .member-summary-tenant {
    grid-column: 1 / -1;
  }
}
@media (max-width: 640px) {
  .member-summary {
    grid-template-columns: 1fr 1fr;
  }
  .member-summary-tenant {
    grid-column: 1 / -1;
  }
}
</style>

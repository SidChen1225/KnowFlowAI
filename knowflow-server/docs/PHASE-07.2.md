# Phase 7.2 实施报告：部门 ACL 前端闭环

> 日期：2026-12-06  
> 状态：已完成  
> 后端测试：110 个通过  
> 前端：type-check / build 通过  
> 真实浏览器 E2E 通过

---

## 1. 交付能力

| 能力 | 状态 |
| --- | --- |
| 成员部门分配接口 | ✅ |
| OWNER/ADMIN 部门管理入口 | ✅ |
| 部门创建/列表 UI | ✅ |
| 成员列表部门显示/分配 | ✅ |
| 知识库部门多选 | ✅ |
| 部门可见知识库访问控制 | ✅ |
| 跨租户/权限测试 | ✅ |
| 110 个后端测试 | ✅ |

---

## 2. 后端

### 新增接口

```text
PUT /api/v1/tenants/members/{memberId}/department
{
  "departmentId": 3
}
```

- `departmentId=null` 清除部门；
- 仅 OWNER/ADMIN；
- 目标必须是当前租户 ACTIVE 部门；
- 跨租户部门返回 400；
- 目标成员不存在返回 404；
- ADMIN 不能调整 OWNER/同级 ADMIN。

### 权限

```text
TenantPermission.MEMBER_DEPARTMENT = "member:department"
```

OWNER 全量；ADMIN 增加该权限；KM/MEMBER 没有。

### 复用接口

```text
GET  /api/v1/tenants/departments
POST /api/v1/tenants/departments
```

知识库创建/更新继续使用：

```json
{
  "visibility": "DEPARTMENT",
  "departmentIds": [3]
}
```

后端 `normalizeDepartments` 校验部门租户与状态；`KnowledgeAccessService` 在详情和检索时再次校验。

---

## 3. 前端

### 成员页

- 新增“部门管理”按钮，仅 OWNER/ADMIN 可见；
- 部门管理弹窗支持列表和创建；
- 成员行：
  - 有权限：部门下拉选择，可清空；
  - 无权限：显示部门名称或“未分配”。

### 知识库

- `KnowledgeFormDialog` 加载当前租户部门；
- 选择“仅指定部门”后显示“授权部门”多选；
- 编辑知识库回显 `departmentIds`；
- 非部门可见性提交空数组，避免残留授权。

### API 层

```text
src/api/modules/department.ts
src/api/modules/member.ts  updateDepartment
src/api/modules/knowledge.ts departmentIds
src/api/adapters.ts member/knowledge 映射
```

---

## 4. 测试

新增：

```text
DepartmentAclIntegrationTest（2 tests）
```

覆盖：

- 部门 A/B 成员分别访问部门知识库；
- 成员 A 可访问，成员 B 403；
- 成员 B 知识库列表 total=0；
- 成员不能调用部门分配接口（403）；
- 跨租户部门分配 400；
- OWNER 分配成员部门成功。

回归：

```text
Tests run: 110, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

前端：

```text
pnpm type-check  PASS
pnpm build       PASS（7.59s）
```

---

## 5. 真实浏览器 E2E

- OWNER 成员页显示“Quality Dept”；
- OWNER 打开部门管理，创建新部门成功；
- 知识库编辑/创建弹窗选择“仅指定部门”后出现“授权部门”；
- MEMBER 登录并切换到目标租户后，知识库列表只显示部门授权 KB；
- 页面无 4xx/5xx 资源响应，无 JS 错误。

截图：

```text
knowflow-server/docs/screenshots/phase72-department-kb.png
```

---

## 6. 主要文件

### 后端

```text
tenant/enums/TenantPermission.java
tenant/enums/TenantRole.java
tenant/mapper/SysTenantMemberMapper.java
member/dto/UpdateMemberDepartmentRequest.java
member/service/MemberService.java
member/controller/MemberController.java
```

### 前端

```text
src/types/index.ts
src/api/adapters.ts
src/api/modules/department.ts
src/api/modules/member.ts
src/api/modules/knowledge.ts
src/views/member/MemberView.vue
src/components/member/DepartmentManageDialog.vue
src/components/knowledge/KnowledgeFormDialog.vue
```

### 测试

```text
src/test/java/com/knowflow/department/DepartmentAclIntegrationTest.java
src/test/java/com/knowflow/member/MemberServiceTest.java
```

---

## 7. 已知边界

1. 成员只能归属一个部门，不支持多部门。
2. 部门管理仅支持列表和创建，不支持重命名、删除、层级树编辑。
3. 邀请成员时不能预分配部门，需加入后在成员页分配。
4. 部门 ACL 只影响知识库可见性，不影响 Chat 会话、用量等租户级数据。
5. API Key 仍只访问 `ALL` 知识库，不参与部门 ACL。
6. 未新增 V5，复用既有 `department_id` 与 `knowledge_base_department`。

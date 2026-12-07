# Phase 7.2 设计：部门 ACL 前端闭环

> 状态：已实现  
> 依赖：Phase 7.1（108 tests）  
> 目标：让部门从“只有后端字段”变成可配置、可分配、可在知识库中授权的完整闭环  
> 不包含：部门层级树 UI、部门重命名/删除、邀请时预分配部门

---

## 1. 范围

### 后端

- 成员部门分配接口：
  ```text
  PUT /api/v1/tenants/members/{memberId}/department
  { "departmentId": 12 | null }
  ```
- 新增权限 `member:department`，OWNER/ADMIN 可用；
- 校验部门属于当前租户且 ACTIVE；
- 部门列表/创建复用既有：
  ```text
  GET  /api/v1/tenants/departments
  POST /api/v1/tenants/departments
  ```
- 知识库 `departmentIds` 已存在，前端开始真实提交；
- 部门可见性继续由 `KnowledgeAccessService` 二次校验。

### 前端

- 成员列表显示部门名称；
- OWNER/ADMIN 可为成员选择/清除部门；
- 新增“部门管理”弹窗：列表 + 创建；
- 知识库创建/编辑：
  - 选择“仅指定部门”时显示部门多选；
  - 编辑时回显 `departmentIds`；
  - 非 DEPARTMENT 可见性提交空数组；
- 空部门、加载失败不阻塞页面。

### 不实现

- 部门重命名/删除；
- 部门树拖拽/层级选择器；
- 邀请时预分配部门；
- 多部门成员（当前一人一个 department_id）。

---

## 2. 权限模型

```text
department:read    OWNER/ADMIN/KM/MEMBER
department:create  OWNER/ADMIN
member:department  OWNER/ADMIN
```

后端仍以 Service 权限校验为最终边界，前端隐藏入口只是交互优化。

---

## 3. 数据与访问控制

当前表已存在：

```text
sys_tenant_member.department_id
knowledge_base_department
sys_department
```

无新迁移；不修改 V1–V4。

部门可见知识库的访问规则：

```text
OWNER/ADMIN -> 可见
成员 department_id 命中 knowledge_base_department -> 可见
其他成员 -> 403
跨租户 -> 404（隐藏）
```

---

## 4. 验收

- OWNER 可创建部门、分配成员部门；
- ADMIN 可分配 KM/MEMBER 的部门，不能操作 OWNER/同级 ADMIN；
- 成员不能调用部门分配接口；
- 部门可见 KB 只对对应部门成员可见；
- 知识库表单可回显并提交部门；
- 后端 110 tests、前端 type-check/build、浏览器 E2E 通过。

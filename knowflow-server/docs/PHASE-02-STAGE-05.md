# Phase 2 — 阶段 5 实施报告

> 日期：2026-12-05  
> 范围：TenantContext、X-Tenant-Id 校验、路径一致性、工作空间 CRUD/切换、/auth/me 当前工作空间  
> 状态：已完成，54 个测试、打包和真实 HTTP 验证通过  
> 不包含：成员管理、RBAC 写操作、邀请、部门（阶段 6/7）

---

## 1. 新增接口

| 方法 | 路径 | 需要 X-Tenant-Id | 说明 |
| --- | --- | --- | --- |
| POST | `/api/v1/tenants` | 否 | 创建工作空间，创建者 OWNER |
| GET | `/api/v1/tenants` | 否 | 我的可访问工作空间 |
| GET | `/api/v1/tenants/current` | 是 | 当前工作空间详情 |
| GET | `/api/v1/tenants/{tenantId}` | 是 | 详情，路径必须与 Header 一致 |
| PUT | `/api/v1/tenants/{tenantId}` | 是 | 修改名称，OWNER/ADMIN |
| POST | `/api/v1/tenants/switch` | 否 | 校验成员关系并返回角色权限 |

`GET /api/v1/auth/me` 现在会在合法 `X-Tenant-Id` 下返回：

```text
currentWorkspace
currentRole
permissions
```

---

## 2. TenantContext 与过滤器

新增：

```text
TenantContext
TenantContextHolder
TenantContextFilter
TenantPathConsistencyInterceptor
```

处理顺序：

```text
RequestIdFilter
  → JwtAuthenticationFilter
  → TenantContextFilter
  → AuthorizationFilter
  → TenantPathConsistencyInterceptor
  → Controller
```

### TenantContextFilter

- 读取 `X-Tenant-Id`；
- 必须已通过 JWT 认证；
- 查询 `sys_tenant_member(tenantId,userId)`，要求 ACTIVE；
- 查询 `sys_tenant`，要求 ACTIVE；
- 设置 TenantContext；
- 将 `ROLE_*` 和权限码注入当前 Authentication；
- 请求结束 `finally` 清理 ThreadLocal；
- 无效 Header 直接返回统一 403 JSON；
- 无 Header 时保持无上下文，由 Service/Interceptor 决定是否拒绝；
- 不继承 `InheritableThreadLocal`，异步任务必须显式携带 tenantId。

### 路径一致性

`TenantPathConsistencyInterceptor` 检查：

```text
pathVariables.tenantId == TenantContext.tenantId
```

不匹配返回 403，Controller 不执行。  
`/tenants/switch` 的 tenantId 在请求体，由 Service 校验。  
`/tenants` 列表/创建、认证接口、健康检查不消费 Header。

---

## 3. 工作空间业务

- 创建：任意已登录用户可创建，创建者自动成为 OWNER；
- 列表：只返回 ACTIVE 成员关系 + ACTIVE 企业的投影；
- 当前：必须存在校验通过的 TenantContext；
- 详情：路径 + Header 一致，且用户必须是有效成员；
- 修改：仅 OWNER/ADMIN，Service 重新加载成员关系后校验；
- 切换：只校验成员关系并返回 workspace/role/permissions，不重签 Token；
- `/auth/me`：有合法 Header 时填充当前工作空间、角色和权限。

所有租户写操作仍使用事务。

---

## 4. 文件清单

新增：

```text
knowflow-server/src/main/java/com/knowflow/tenant/context/TenantContext.java
knowflow-server/src/main/java/com/knowflow/tenant/context/TenantContextHolder.java
knowflow-server/src/main/java/com/knowflow/tenant/filter/TenantContextFilter.java
knowflow-server/src/main/java/com/knowflow/tenant/web/TenantPathConsistencyInterceptor.java
knowflow-server/src/main/java/com/knowflow/tenant/dto/TenantCreateRequest.java
knowflow-server/src/main/java/com/knowflow/tenant/dto/TenantUpdateRequest.java
knowflow-server/src/main/java/com/knowflow/tenant/dto/TenantSwitchRequest.java
knowflow-server/src/main/java/com/knowflow/tenant/vo/TenantDetailVO.java
knowflow-server/src/main/java/com/knowflow/tenant/service/TenantService.java
knowflow-server/src/main/java/com/knowflow/tenant/controller/TenantController.java

knowflow-server/src/test/java/com/knowflow/tenant/TenantIntegrationTest.java
knowflow-server/docs/PHASE-02-STAGE-05.md
```

修改：

```text
knowflow-server/src/main/java/com/knowflow/common/security/SecurityConfig.java
knowflow-server/src/main/java/com/knowflow/common/security/SecurityPaths.java
knowflow-server/src/main/java/com/knowflow/common/config/WebConfig.java
knowflow-server/src/main/java/com/knowflow/common/config/OpenApiConfig.java
knowflow-server/src/main/java/com/knowflow/auth/service/AuthService.java
knowflow-server/README.md
README.md
```

未修改 V1/V2/V3 迁移。

---

## 5. 测试结果

实际执行：

```text
mvn test
Tests run: 54, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

```text
mvn package
Tests run: 54, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

新增 5 个租户集成测试：

1. 创建/列表/当前/详情/修改工作空间；
2. 切换后 `/auth/me` 返回当前工作空间、角色、权限；
3. 无 Header、路径与 Header 不一致返回 403；
4. 用户不能切换到或访问另一个企业的工作空间；
5. 非法/不存在 X-Tenant-Id 返回 403。

原有 49 个认证、JWT、Refresh、V3、Mapper 测试全部保持通过。

---

## 6. 实际 HTTP 验证

真实 jar + 开发库：

```text
registerA=200 default=4
list1=1
createSecond=200 id=5 role=OWNER
list2=2
switch=200 role=OWNER
current=200 id=5 role=OWNER
meCurrent=200 current=5 role=OWNER
pathMismatch=403 {"code":403,"message":"路径租户与当前工作空间不一致","data":null}
pathMatch=200 id=5
rename=200 name=Renamed Workspace
switchForeign=403
pathForeign=403
```

验证完成后已删除两个 smoke 用户、企业、成员和 Refresh Token，
开发库认证表恢复为 0 行。后端进程已停止，Docker 基础设施保持运行。

---

## 7. 已知问题与边界

1. 成员管理、邀请、部门接口尚未实现（阶段 6/7）。
2. `TenantContextFilter` 已将角色/权限注入 Authentication，但还没有业务接口使用 `@PreAuthorize`。
3. Access Token 不绑定租户；每个租户请求仍依赖 Header + 数据库成员关系校验。
4. `/auth/me` 没有 Header 时 currentWorkspace/currentRole 为空，符合当前设计。
5. 并发租户权限缓存未引入；每次请求查询成员关系，保证正确性优先。
6. 租户切换不创建服务端 Session；前端后续请求必须携带 `X-Tenant-Id`。

---

## 8. 下一步（阶段 6）

- 成员列表；
- 角色修改/移除成员；
- Service 层角色校验与最后 OWNER 保护；
- 方法级权限；
- 跨租户成员越权测试。

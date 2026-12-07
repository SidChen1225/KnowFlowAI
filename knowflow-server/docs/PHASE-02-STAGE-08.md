# Phase 2 — 阶段 8 实施报告

> 日期：2026-12-05  
> 范围：全量测试、打包、Swagger/OpenAPI 校验、Postman 集合、文档与安全复查  
> 状态：已完成，68 个测试、打包、真实 Swagger 验证通过

---

## 1. 全量验证

实际执行：

```text
mvn test
Tests run: 68, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

```text
mvn package
Tests run: 68, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

新增 `OpenApiDocumentationTest`：

- 启动完整 Spring 上下文；
- 请求 `/v3/api-docs`；
- 校验 18 个 Phase 2 路径全部存在；
- 校验 `bearerAuth` 为 `http/bearer/JWT`。

---

## 2. Swagger / OpenAPI

真实 jar 启动后验证：

```text
openapi=3.1.0
title=KnowFlow AI API
version=v1
pathCount=18
bearer=http/bearer/JWT
swaggerUi=200
```

实际路径：

```text
/api/v1/system/health
/api/v1/system/info

/api/v1/auth/register
/api/v1/auth/login
/api/v1/auth/refresh
/api/v1/auth/logout
/api/v1/auth/me

/api/v1/tenants
/api/v1/tenants/current
/api/v1/tenants/switch
/api/v1/tenants/{tenantId}

/api/v1/tenants/members
/api/v1/tenants/members/{memberId}/role
/api/v1/tenants/members/{memberId}

/api/v1/tenants/members/invitations
/api/v1/tenants/members/invitations/accept
/api/v1/tenants/members/invitations/{invitationId}

/api/v1/tenants/departments
```

公开认证接口通过 `@SecurityRequirements` 覆盖全局 Bearer 要求；
受保护接口使用 `@SecurityRequirement("bearerAuth")`。

---

## 3. Postman 集合

新增：

```text
knowflow-server/docs/postman/KnowFlow-AI-Phase2.postman_collection.json
knowflow-server/docs/postman/README.md
```

集合包含 6 个文件夹、28 个请求：

| 文件夹 | 请求数 |
| --- | --- |
| System | 2 |
| Auth | 5 |
| Tenants | 6 |
| Members | 3 |
| Invitations | 4 |
| Departments | 2 |

集合变量：

```text
baseUrl, accessToken, refreshToken, tenantId,
username, email, password, targetEmail, targetRole,
memberId, invitationId, invitationToken, departmentId
```

注册/登录/刷新请求会自动保存 Token 和 tenantId；创建邀请会保存邀请 ID 与 Token；
成员列表和部门创建会保存对应 ID。

JSON 已通过 `ConvertFrom-Json` 结构校验。

---

## 4. 文档更新

- `API-CONVENTIONS.md` 从“规划草案”更新为 Phase 2 实际接口；
- 补充 Auth、Tenants、Members、Invitations、Departments 请求与 Header 规则；
- 更新权限矩阵为已实现规则；
- 更新安全要求：路径 tenantId 只做一致性校验，不能作为授权依据；
- 根 README、后端 README 更新到 Phase 2 完成；
- 新增 `PHASE-02-SUMMARY.md`；
- 新增 `PHASE-02-SECURITY-REVIEW.md`；
- 前端 Base URL 默认值/环境文件统一为 `/api/v1`，前端类型检查与生产构建通过。

---

## 5. 安全与租户隔离复查

覆盖：

- JWT 签名、过期、会话族、用户状态；
- Refresh Token 哈希、轮换、重放、并发；
- X-Tenant-Id 成员/企业状态校验；
- 路径 tenantId 与 Header 一致性；
- Service 层 RBAC 与方法级权限；
- 最后 OWNER 行锁；
- 邀请 Token 哈希、过期、邮箱匹配；
- 部门父节点跨租户校验；
- 跨租户 memberId / invitationId；
- 敏感字段不返回。

结论：

> 在 Phase 2 已实现范围内，未发现可直接跨租户访问或绕过角色限制的
> Critical/High 实现级问题。该结论来自代码与集成测试复查，不是正式渗透测试。

遗留风险：

1. Access/Refresh Token 存在浏览器存储，需防 XSS；后续评估 HttpOnly Cookie。
2. 无登录限流、密码找回、MFA。
3. 邀请 Token 在生产没有邮件投递渠道。
4. 无审计日志。
5. 每次认证/租户请求有数据库查询；Phase 3 可引入 Redis 缓存，但数据库仍是真源。
6. `knowflow.invitation.expose-token` 必须保持生产关闭。

---

## 6. 前端边界

Phase 2 只实现后端认证与多租户。前端当前仍默认 `VITE_USE_MOCK=true`，
用于知识库、文档、问答、应用、用量等尚未有后端接口的页面。

本阶段已将前端 Base URL 对齐为：

```dotenv
VITE_API_BASE_URL=http://localhost:8080/api/v1
VITE_USE_MOCK=true
```

并验证：

```text
pnpm type-check  ✅
pnpm build       ✅
```

但 Phase 2 后端只覆盖认证/工作空间/成员/邀请/部门；知识库等页面需要
Phase 3 后端接口完成后才能整体切换，不能只改 Base URL。

---

## 7. 变更文件

新增：

```text
knowflow-server/src/test/java/com/knowflow/common/config/OpenApiDocumentationTest.java
knowflow-server/docs/postman/KnowFlow-AI-Phase2.postman_collection.json
knowflow-server/docs/postman/README.md
knowflow-server/docs/PHASE-02-STAGE-08.md
knowflow-server/docs/PHASE-02-SUMMARY.md
knowflow-server/docs/PHASE-02-SECURITY-REVIEW.md
```

修改：

```text
knowflow-server/docs/API-CONVENTIONS.md
knowflow-server/README.md
README.md

knowflow-web/src/config/index.ts
knowflow-web/.env.development
knowflow-web/.env.example
knowflow-web/.env.production
knowflow-web/README.md
```

未修改 V1/V2/V3 迁移。

---

## 8. 验收结论

Phase 2 已完成：

- 注册/登录/Refresh/Logout/Me；
- JWT + 会话族 + 数据库状态校验；
- TenantContext、X-Tenant-Id、路径一致性；
- 工作空间 CRUD/切换；
- 成员/RBAC/最后 OWNER；
- 邀请创建/接受/取消；
- 部门列表/创建；
- 统一异常、Swagger、Postman、文档、68 个测试。

下一步进入 Phase 3：知识库、文档、七阶段处理流水线与 pgvector。

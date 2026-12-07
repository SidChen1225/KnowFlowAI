# Phase 2 总结：认证与多租户

> 完成日期：2026-12-05  
> 范围：Spring Security 6 + JWT + Refresh Token + 工作空间 + RBAC + 邀请 + 部门  
> 验证：68 个测试通过，`mvn package` 成功

---

## 1. 交付结果

| 能力 | 状态 |
| --- | --- |
| 注册、登录、退出、当前用户 | ✅ |
| Access Token JWT + Refresh Token 轮换 | ✅ |
| Refresh 并发单飞、重放检测、会话族撤销 | ✅ |
| X-Tenant-Id 服务端成员校验 | ✅ |
| 路径 tenantId 与 Header 一致性 | ✅ |
| 工作空间列表/创建/详情/改名/切换 | ✅ |
| 成员列表/角色修改/移除 | ✅ |
| 方法级 + Service 双层 RBAC | ✅ |
| 最后 OWNER 行锁保护 | ✅ |
| 邀请创建/列表/接受/取消 | ✅ |
| 邀请 Token 哈希、过期、邮箱匹配 | ✅ |
| 部门列表/创建、父节点跨租户校验 | ✅ |
| Swagger/OpenAPI | ✅ 18 个路径 |
| Postman 集合 | ✅ 28 个请求 |
| 全量测试 | ✅ 68 |

---

## 2. 核心安全模型

```text
JWT → userId + sessionId
  ↓
JwtAuthenticationFilter
  ↓ 检查用户 ACTIVE + Refresh 会话族 ACTIVE
TenantContextFilter
  ↓ 读取 X-Tenant-Id 候选值
  ↓ 查询 sys_tenant_member(tenantId,userId) ACTIVE
  ↓ 查询 sys_tenant ACTIVE
TenantContext + ROLE_* / permission authorities
  ↓
@PreAuthorize（方法级）
  ↓
Service 重新加载成员/目标/企业状态（权威校验）
  ↓
业务 SQL 只使用 TenantContext.tenantId
```

原则：

- JWT 不携带 tenant/roles；
- Header 只是候选，不能单独授权；
- 路径 tenantId 只用于一致性校验；
- 数据库是授权真源；
- 最后 OWNER 使用租户行锁；
- 邀请只存 Token 哈希；
- 不返回 password_hash、Token 哈希。

---

## 3. 接口清单

### Auth

```text
POST /api/v1/auth/register
POST /api/v1/auth/login
POST /api/v1/auth/refresh
POST /api/v1/auth/logout
GET  /api/v1/auth/me
```

### Tenants

```text
GET  /api/v1/tenants
POST /api/v1/tenants
GET  /api/v1/tenants/current
GET  /api/v1/tenants/{tenantId}
PUT  /api/v1/tenants/{tenantId}
POST /api/v1/tenants/switch
```

### Members

```text
GET    /api/v1/tenants/members
PUT    /api/v1/tenants/members/{memberId}/role
DELETE /api/v1/tenants/members/{memberId}
```

### Invitations

```text
POST   /api/v1/tenants/members/invitations
GET    /api/v1/tenants/members/invitations
POST   /api/v1/tenants/members/invitations/accept
DELETE /api/v1/tenants/members/invitations/{invitationId}
```

### Departments

```text
GET  /api/v1/tenants/departments
POST /api/v1/tenants/departments
```

---

## 4. 数据库

V1/V2/V3 已应用，Phase 2 未新增 V4：

- `sys_user`：用户名/邮箱小写唯一、BCrypt、状态；
- `sys_tenant`：企业、OWNER、状态；
- `sys_tenant_member`：成员、角色、状态、部门；
- `sys_refresh_token`：Token 哈希、会话族、轮换/撤销；
- `sys_tenant_invitation`：邮箱、角色、Token 哈希、过期、状态；
- `sys_department`：租户、父节点、名称、排序、状态；
- V3 部分唯一索引：同租户同邮箱只允许一个 PENDING 邀请。

---

## 5. 测试分布

```text
Auth / Refresh / JWT / Security       36
TenantContext / Workspace             5
Member / RBAC / Last OWNER            5
Invitation                            5
Department                            3
Persistence / Migration               6
Response / Role / OpenAPI             8
----------------------------------------
Total                                 68
```

关键覆盖：

- 匿名 401、无权限 403、登录失败统一提示；
- Refresh 并发、重放、旧 Token 失效；
- 缺失/非法/跨租户 X-Tenant-Id；
- 路径与 Header 不一致；
- ADMIN 不能管理 OWNER/同级；
- 最后 OWNER 409；
- 邀请过期/重复接受/邮箱不匹配；
- 部门重名/父节点跨租户；
- OpenAPI 路径与 Bearer Scheme。

---

## 6. 配置

```yaml
knowflow:
  security:
    jwt:
      secret: ${JWT_SECRET}
      access-ttl: 30m
      refresh-ttl: 7d
  invitation:
    expose-token: false
    ttl: 72h
```

开发环境 `application-dev.yml` 将 `expose-token` 设为 `true`，
仅用于没有邮件服务时的手工联调；生产必须保持 `false`。

---

## 7. 已知限制

1. 无邮件服务；邀请 Token 生产环境暂无投递渠道。
2. 无登录限流、密码找回、MFA。
3. Access/Refresh Token 存在浏览器存储，需防 XSS。
4. 无独立审计日志。
5. 每次认证/租户请求查询数据库；Redis 缓存留待 Phase 3。
6. 部门只有列表/创建。
7. 前端仍默认 Mock；Phase 2 后端只覆盖认证/租户域。

---

## 8. 下一阶段

Phase 3：

- 知识库 CRUD 与 ACL；
- 文档上传、解析、切片、Embedding、索引；
- pgvector 检索；
- 七阶段流水线状态；
- 前端知识库/文档页面真实接口对接。

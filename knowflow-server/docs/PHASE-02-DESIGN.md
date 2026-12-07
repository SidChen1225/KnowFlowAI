# Phase 2 — 用户认证与多租户系统设计

> 状态：技术方案已确认，进入分阶段实施  
> 前置约束：Java 21、Spring Boot 3.5.16、Spring Security 6、MyBatis-Plus、PostgreSQL 17 + pgvector、Redis、Flyway  
> 数据库版本：V1、V2 已执行，**不得修改**；本阶段只新增 V3。

---

## 1. 范围与不变量

本阶段实现：

- 注册、登录、JWT Access Token、Refresh Token 轮换、退出登录、当前用户信息
- 工作空间创建/查询/修改/切换
- `TenantContext` 与请求级租户授权
- OWNER / ADMIN / KNOWLEDGE_MANAGER / MEMBER 角色与权限
- 成员列表、角色修改、移除、最后 OWNER 保护
- 邀请创建/查询/接受/取消
- 部门列表/创建基础接口

本阶段不实现：

- 知识库、文档、Embedding、RAG、AI 应用
- 部门 ACL 的实际知识库过滤
- 邮件发送服务
- RabbitMQ
- 密码找回、MFA、登录审计报表

必须保持：

- 不修改 V1、V2。
- 不修改 Docker Compose 基础设施。
- 不升级 Spring Boot 或已有基础依赖。
- Controller 不承载业务规则。
- 所有接口使用 `ApiResponse`。
- 所有业务异常使用 `ErrorCode` + `BusinessException`。
- 密码、Refresh Token、邀请 Token 不明文落库或记录日志。

---

## 2. 现有数据库检查与 V3

### 2.1 现有可用结构

| 表 | 可用字段 | 结论 |
| --- | --- | --- |
| `sys_user` | email、password_hash、display_name、status、last_login_at | 缺 `username` |
| `sys_tenant` | name、slug、plan、status、owner_user_id | 可复用 |
| `sys_tenant_member` | tenant_id、user_id、role、status、department_id | 可复用 |
| `sys_refresh_token` | user_id、tenant_id、token_hash、expires_at、revoked_at | 缺会话族与轮换字段 |
| `sys_tenant_invitation` | email、role、token_hash、status、expires_at | 缺有效邀请唯一约束 |
| `sys_department` | tenant_id、parent_id、name、sort_order、status | 可复用 |

现有索引已覆盖邮箱小写唯一、成员 `(tenant_id,user_id)` 唯一、Token 哈希唯一、邀请 Token 唯一、部门租户内名称唯一。

### 2.2 V3 迁移内容

新增文件：

```text
src/main/resources/db/migration/V3__auth_security_and_username.sql
```

#### A. `sys_user.username`

兼容步骤：

1. 新增可空列 `username VARCHAR(50)`。
2. 已有用户回填 `user_<id>`（当前表为空，仍保留回填逻辑）。
3. `SET NOT NULL`。
4. 添加小写用户名格式检查。
5. 添加 `lower(username)` 唯一索引。

用户名由应用层 `trim + toLowerCase(Locale.ROOT)` 后保存，数据库校验只接受 `^[a-z0-9_]{3,32}$`。

邮箱不修改历史数据；应用层统一 `trim + toLowerCase(Locale.ROOT)`，邮箱查询使用 `lower(email)`，现有小写唯一索引已能保证大小写不重复。

#### B. `sys_refresh_token`

新增：

```text
family_id UUID NOT NULL
used_at TIMESTAMPTZ
revoked_reason VARCHAR(40)
replaced_by_token_id BIGINT
```

兼容步骤：

1. 新增可空 `family_id`。
2. 回填 `gen_random_uuid()`（每条旧记录独立成族）。
3. `SET NOT NULL`。
4. 新增 `replaced_by_token_id` 自关联外键。
5. 将 `tenant_id` 改为可空：Refresh Token 是用户级会话，不绑定工作空间。
6. 新增活跃族索引。

索引：

```sql
CREATE INDEX idx_refresh_token_family_active
    ON sys_refresh_token (family_id, expires_at)
    WHERE revoked_at IS NULL;
CREATE INDEX idx_refresh_token_replaced_by
    ON sys_refresh_token (replaced_by_token_id);
```

#### C. 邀请并发约束

1. 先把同一租户、同一邮箱的重复 `PENDING` 邀请标记为 `REVOKED`（保留最早一条）。
2. 再创建部分唯一索引：

```sql
CREATE UNIQUE INDEX uk_tenant_invitation_pending_email
    ON sys_tenant_invitation (tenant_id, lower(email))
    WHERE status = 'PENDING';
```

该迁移对已有数据安全，且不会破坏历史已接受/已撤销邀请。

---

## 3. 认证与会话设计

### 3.1 注册

`POST /api/v1/auth/register`

请求：

```json
{
  "username": "testuser",
  "email": "test@example.com",
  "password": "Test123456"
}
```

规则：

- `username`：3–32 位，字母/数字/下划线；统一小写保存。
- `email`：合法邮箱，统一小写保存。
- `password`：8–64 位，至少包含字母和数字；BCrypt cost 12。
- 用户名、邮箱分别由数据库唯一索引兜底。
- 单事务完成：
  1. 插入 `sys_user`；
  2. 插入默认 `sys_tenant`（名称 `<username> 的工作空间`，随机 slug）；
  3. 插入 `sys_tenant_member(role=OWNER,status=ACTIVE)`；
  4. 插入 Refresh Token 会话族；
  5. 签发 Access Token。
- 不接收角色、租户 ID、权限字段。
- 注册成功直接返回与登录一致的认证结果（已确认方案）。

### 3.2 登录

`POST /api/v1/auth/login`

- `account` 支持用户名或邮箱，大小写不敏感。
- 使用 `CustomUserDetailsService` + `AuthenticationManager` + BCrypt。
- 用户不存在、密码错误、用户停用都返回同一 401 提示，防止账号枚举。
- 登录成功更新 `last_login_at`。
- 返回 Access Token、Refresh Token、用户信息和可访问工作空间。
- 不返回 `password_hash`。

### 3.3 Access Token

JWT，JJWT 0.13.0：

```text
sub  = userId
jti  = token UUID
sid  = Refresh Token family_id
typ  = ACCESS
iss  = knowflow-server
aud  = knowflow-web
iat / exp
```

- 默认有效期 1800 秒。
- 密钥来自 `JWT_SECRET`，Base64，至少 32 字节；启动时校验，不在代码中提供生产默认值。
- 不包含 tenantId、角色、权限。
- 每次认证：
  1. 校验签名、类型、issuer、audience、过期时间；
  2. 查询用户状态；
  3. 校验 `sid` 对应的 Refresh Token 家族仍有效。
- 因此退出登录、Refresh 重放、会话族撤销后，既有 Access Token 立即失效。

### 3.4 Refresh Token

Refresh Token 是不透明随机值：

```text
SecureRandom 48 bytes
Base64URL 编码
数据库仅保存 SHA-256 十六进制摘要
```

- 默认有效期 30 天。
- 每次登录生成新的 `family_id`。
- 同一家族内轮换，旧 Token 永久保留为已使用记录，用于重放检测。
- 响应中只返回一次明文；数据库不可反推。

轮换状态：

| 字段 | 含义 |
| --- | --- |
| `family_id` | 会话族 |
| `used_at` | 已成功轮换时间 |
| `revoked_at` | 撤销时间 |
| `revoked_reason` | ROTATED / LOGOUT / REUSE_DETECTED / EXPIRED / ADMIN_REVOKED |
| `replaced_by_token_id` | 成功轮换出的新 Token |

### 3.5 并发刷新与单飞机制

#### 客户端单飞

前端必须：

1. 同一浏览器只允许一个 Refresh 请求在途；
2. 使用共享 Promise，而不是多个请求并发等待；
3. 收到新 Token 后原子替换旧 Token；
4. 页面初始化时先恢复 Token，再判断是否刷新。

#### 服务端单飞

刷新事务流程：

```text
1. 按 token_hash 查询 Token（不加锁），拿到 family_id
2. 对 family 最早的一条 Token 行执行 SELECT ... FOR UPDATE
   （稳定行锁，等价于 family 级互斥锁）
3. 再次按 token_hash 查询并锁定当前 Token
4. 校验状态、过期时间、用户状态
5. 旧 Token 标记 used_at + revoked_at + replaced_by
6. 插入同 family 的新 Token
7. 提交事务
```

- 同一 family 的并发刷新由稳定行锁串行化。
- 同一旧 Token 的两个并发请求：一个成功，另一个看到 `used_at`，判定为重放。
- 不同旧 Token 同族并发：后到者同样按重放规则处理。
- 重放处理在事务内撤销整个 family，并写 `REUSE_DETECTED`。

#### 网络重试策略

Refresh Token 轮换的响应丢失时，客户端无法知道服务端是否已经轮换。为避免把网络重试变成“重放攻击”，采用失败关闭策略：

| 失败类型 | 客户端策略 |
| --- | --- |
| DNS 失败、连接拒绝、明确未建立连接 | 可指数退避重试一次 |
| 连接建立后超时、连接被重置、响应读取失败 | **不自动重试**；清除本地会话并要求重新登录 |
| 服务端 4xx | 不重试；401 清除会话 |
| 429 | 按 `Retry-After` 重试，且仍受单飞约束 |
| 5xx | 不自动重试；清除会话，避免不确定的轮换状态 |

服务端不实现“宽限期重放”，因为需求明确旧 Token 重放必须撤销家族。客户端应把 Refresh 响应视为一次性结果，不能依赖重试恢复。

#### 家族撤销触发

- 退出登录：撤销整个 family。
- `used_at` 非空或 `revoked_at` 非空的旧 Token 再次使用：撤销整个 family。
- `sid` 家族不存在有效 Token：Access Token 失效。
- 并发刷新竞争失败：按重放处理并撤销。

### 3.6 退出登录

`POST /api/v1/auth/logout`

- 需要有效 Access Token。
- 从 `sid` 获取 family。
- 撤销 family 全部 Refresh Token，写 `LOGOUT`。
- 既有 Access Token 因家族无有效记录而立即无法通过认证。
- 不需要请求体传 Refresh Token，避免客户端遗漏或被伪造。

### 3.7 当前用户

`GET /api/v1/auth/me`

返回：

```text
用户 ID / username / email / status
可访问工作空间列表
当前工作空间（如果请求带合法 X-Tenant-Id）
当前工作空间角色与权限
```

当前工作空间仅在 Header 校验通过时返回；不带 Header 时 `currentWorkspace=null`。

---

## 4. 多租户上下文

### 4.1 选择方案：服务端校验的 Header 上下文

采用：

```http
X-Tenant-Id: 1001
```

流程：

```text
JWT -> userId
X-Tenant-Id -> 候选 tenantId
查询 sys_tenant_member(tenantId,userId,status=ACTIVE)
查询 sys_tenant.status
建立 TenantContext
```

Header 不是授权凭据，只是“候选工作空间”。没有成员关系、成员停用、租户非 ACTIVE 一律 403。

选择原因：

- Access Token 不携带租户，角色变更立即生效；
- 切换工作空间不重签 Token；
- 同一浏览器多标签页可使用不同工作空间；
- 每次请求都由数据库成员关系授权，不存在“改前端变量即可越权”。

### 4.2 免租户 Header 的接口

以下接口不要求 `X-Tenant-Id`：

| 接口 | 原因 |
| --- | --- |
| `POST /auth/register` | 注册时尚未有工作空间 |
| `POST /auth/login` | 登录是用户级操作 |
| `POST /auth/refresh` | Refresh Token 用户级会话 |
| `POST /auth/logout` | 使用 Access Token 的 `sid` |
| `GET /auth/me` | Header 可选；不带时返回用户与工作空间列表 |
| `GET /tenants` | 用户级“我的工作空间”列表 |
| `POST /tenants` | 用户创建新工作空间 |
| `POST /tenants/switch` | 请求体携带目标 tenantId |
| `POST /tenants/members/invitations/accept` | 邀请 Token 自身携带租户 |
| `/system/health`、Swagger、Actuator | 运维接口 |

其余 `/tenants/**`、成员、部门接口均必须带 Header。

### 4.3 路径 tenantId 与 Header 一致性

所有路径包含 `tenantId` 的多租户接口必须：

```text
Header X-Tenant-Id 必须存在
path tenantId == TenantContext.tenantId
```

通过 MVC `TenantPathConsistencyInterceptor` 统一校验，不依赖每个 Controller 手写。
不匹配返回 403，且不执行 Service。

例外：

- `POST /tenants/switch` 的 tenantId 在请求体，由 Service 校验；
- `POST /tenants/members/invitations/accept` 的租户来自邀请 Token。

### 4.4 切换工作空间

`POST /api/v1/tenants/switch`

请求：

```json
{ "tenantId": 1001 }
```

服务端：

1. 当前用户来自 SecurityContext；
2. 校验 `sys_tenant_member` 成员关系与状态；
3. 校验 `sys_tenant.status == ACTIVE`；
4. 返回 workspace、role、permissions；
5. 不签发新 Token；前端后续请求携带 Header。

该接口是“验证选择 + 返回上下文”，不是仅修改前端变量。其他任何请求仍会重新校验 Header。

### 4.5 ThreadLocal 与异步

- `TenantContextHolder` 使用普通 `ThreadLocal`。
- `TenantContextFilter` 在 `finally` 调用 `clear()`。
- 不使用 `InheritableThreadLocal` 自动传播。
- Phase 3 异步文档任务必须显式把 `tenantId` 写入任务记录，再由 Worker 重建上下文。

---

## 5. Spring Security 配置

- `SessionCreationPolicy.STATELESS`
- 关闭 formLogin、httpBasic、CSRF（Bearer，无 Cookie Session）
- `BCryptPasswordEncoder(12)`
- `@EnableMethodSecurity`
- 过滤器顺序：

```text
RequestIdFilter（现有，最高优先级）
→ JwtAuthenticationFilter
→ TenantContextFilter
→ AuthorizationFilter
→ Controller
```

- `RestAuthenticationEntryPoint`：401 统一 JSON
- `RestAccessDeniedHandler`：403 统一 JSON
- `CorsConfigurationSource` 由 Security 使用，允许源复用现有配置
- 不创建 `HttpSession`
- 不接受 `X-User-Id` 作为身份来源

JWT 密钥配置：

```yaml
knowflow:
  security:
    jwt:
      secret: ${JWT_SECRET}
      issuer: knowflow-server
      audience: knowflow-web
      access-token-ttl: 30m
      refresh-token-ttl: 30d
```

本地 `.env` 通过 `spring.config.import` 加载；生产使用环境变量。

---

## 6. RBAC 设计

### 6.1 权限矩阵

| 权限 | OWNER | ADMIN | KNOWLEDGE_MANAGER | MEMBER |
| --- | --- | --- | --- | --- |
| tenant:read | ✅ | ✅ | ✅ | ✅ |
| tenant:update | ✅ | ✅ | ❌ | ❌ |
| member:read | ✅ | ✅ | ✅ | ✅ |
| member:invite | ✅ | ✅ | ❌ | ❌ |
| member:role | ✅ | ✅ | ❌ | ❌ |
| member:remove | ✅ | ✅ | ❌ | ❌ |
| department:read | ✅ | ✅ | ✅ | ✅ |
| department:create | ✅ | ✅ | ❌ | ❌ |
| knowledge:read | ✅ | ✅ | ✅ | ✅ |
| knowledge:manage | ✅ | ✅ | ✅ | ❌ |
| document:manage | ✅ | ✅ | ✅ | ❌ |
| application:manage | ✅ | ✅ | ✅ | ❌ |
| usage:read | ✅ | ✅ | ✅ | 个人 |
| settings:manage | ✅ | ❌ | ❌ | ❌ |

### 6.2 双层校验

1. Controller/Service 方法使用 `@PreAuthorize` 做第一层接口权限。
2. Service 在事务内重新加载操作者成员关系、目标成员、租户状态，做第二层权威校验。

Service 层必须校验：

- 操作者确实是当前租户有效成员；
- 操作者角色允许该动作；
- 目标成员属于当前租户；
- 目标角色是否允许操作；
- 最后一个 OWNER 保护；
- 不能移除自己；
- ADMIN 不能修改/移除 OWNER；
- ADMIN 不能邀请 ADMIN/OWNER；
- 不能通过请求体伪造角色或租户。

### 6.3 最后 OWNER 并发保护

角色修改、移除成员、接受 OWNER 授予等写操作：

1. 事务开始；
2. `SELECT id FROM sys_tenant WHERE id = ? FOR UPDATE` 锁定租户；
3. 统计 `role=OWNER AND status=ACTIVE`；
4. 若操作会使 OWNER 数变为 0，抛出 409；
5. 提交。

锁租户行可串行化同一租户的所有 OWNER 变更，避免两个并发降级都通过计数。

### 6.4 角色规则

- OWNER：可修改租户、管理所有成员、授予/撤销 OWNER。
- ADMIN：可修改租户、管理 KM/MEMBER；不能管理 OWNER/ADMIN。
- KNOWLEDGE_MANAGER：管理知识库与文档，不管理成员。
- MEMBER：只读知识库与问答。

邀请角色：

- OWNER 可邀请 ADMIN / KNOWLEDGE_MANAGER / MEMBER。
- ADMIN 只能邀请 KNOWLEDGE_MANAGER / MEMBER。
- 任何角色不能邀请 OWNER。

---

## 7. 成员、邀请、部门

### 7.1 成员

- `GET /tenants/members`：当前租户成员列表。
- `PUT /tenants/members/{memberId}/role`。
- `DELETE /tenants/members/{memberId}`。
- 跨租户 `memberId` 按当前租户过滤，返回 404。
- 不允许移除自己。

### 7.2 邀请

- Token：32 bytes 随机值，SHA-256 入库。
- 默认 72 小时过期。
- 同一租户 + 邮箱只允许一个 PENDING。
- 接受要求登录邮箱匹配。
- 接受时锁定邀请行，校验租户、状态、过期时间。
- 已接受/已撤销/已过期不可复用。
- 当前无邮件服务，dev profile 通过 `knowflow.invitation.expose-token=true` 在创建响应中返回一次明文 Token；生产关闭。

### 7.3 部门

基础接口：

```text
GET  /tenants/departments
POST /tenants/departments
```

- 列表：租户成员可读。
- 创建：OWNER/ADMIN。
- 父部门必须属于同一租户。
- 本阶段不做部门 ACL 的实际资源过滤。

---

## 8. API 与响应

所有成功响应：

```json
{ "code": 200, "message": "success", "data": {} }
```

主要错误码：

| 场景 | HTTP/code |
| --- | --- |
| 参数错误 | 400 |
| 未认证/Token 无效/过期 | 401 |
| 无权限/非成员/租户停用/路径不一致 | 403 |
| 资源不存在/跨租户成员 | 404 |
| 重名、重复邀请、最后 OWNER | 409 |
| 邀请过期 | 422 |
| 服务端错误 | 500 |

分页本期成员/邀请/部门数量有限，先返回列表；后续如需分页再增加 `PageResponse`。

---

## 9. 测试策略

使用 Spring Boot Test + MockMvc + Spring Security Test + 真实 PostgreSQL 测试库：

- 测试库：`knowflow_test`（集成测试）、`knowflow_migration_test`（V3 兼容性测试）
- 由 `scripts/create-test-dbs.ps1` 在 Docker PostgreSQL 中创建，不接触开发库：

```powershell
cd knowflow-server
.\scripts\create-test-dbs.ps1
mvn test
```

- Flyway 在测试库中执行 V1–V3
- 测试使用真实 JWT 和真实 HTTP 层，不用 `@WithMockUser` 替代核心认证流程

> 说明：当前执行环境的进程无法打开 Windows Docker named pipe，因此不能使用
> Testcontainers；测试改为连接已启动 Docker PostgreSQL 的独立测试库。CI 若具备
> Docker socket，可替换为 Testcontainers，测试断言与业务代码不变。

覆盖：

1. 正常注册、重复用户名/邮箱
2. 登录成功、密码错误、用户停用
3. Access Token 有效/过期/类型错误
4. Refresh 轮换、重放、家族撤销
5. 并发 Refresh（单飞 + 行锁）
6. 退出登录后 Access/Refresh 均失效
7. 401/403 统一 JSON
8. 工作空间切换与跨租户拒绝
9. 路径 tenantId 与 Header 不一致
10. 成员角色变更、最后 OWNER 保护
11. 跨租户成员操作
12. 邀请过期、重复接受、邮箱不匹配
13. 部门基础接口

V3/Mapper 阶段先覆盖：

- V3 列、索引、外键存在；
- 从 V2 已有数据的数据库升级到 V3，验证用户名/家族 ID 回填、重复邀请清理；
- 用户名/邮箱大小写查询；
- 实体枚举映射；
- Refresh Token 家族字段与活跃族查询；
- 成员/租户/部门/邀请基础 Mapper。

---

## 10. 分阶段实施

| 阶段 | 内容 | 验证 |
| --- | --- | --- |
| 1 | V3 迁移、实体、Mapper | Flyway + Mapper 集成测试 |
| 2 | Security/JWT 骨架 | 匿名/401/403、Token 单元测试 |
| 3 | 注册/登录 | 事务、BCrypt、登录测试 |
| 4 | Refresh/Logout/Me | 轮换、并发、重放、退出测试 |
| 5 | TenantContext/切换 | Header、路径一致性、越权测试 |
| 6 | RBAC/成员 | 方法级 + Service 层、最后 OWNER |
| 7 | 邀请/部门 | 过期、邮箱匹配、重复接受 |
| 8 | 全量测试、Swagger、Postman、文档 | `mvn test` + `mvn package` |

每阶段完成后执行编译与测试，报告文件清单、关键说明、结果和风险，再进入下一阶段。

---

## 11. 已知风险与后续项

1. Refresh 响应丢失时无法安全自动重试，客户端必须失败关闭并重新登录；这是严格重放检测的必然取舍。
2. 每次认证请求增加用户 + 会话族数据库校验，Phase 3 可增加 Redis 缓存，但数据库仍是授权真源。
3. 当前无邮件服务，邀请 Token 仅在 dev profile 暴露一次。
4. 部门 ACL 只建基础数据，知识库可见性过滤在 Phase 3/6 接入。
5. 未实现密码找回、MFA、登录限流；后续安全阶段补充。
6. 访问令牌仍通过 JSON 返回，前端存储方式需避免 XSS；后续可评估 HttpOnly Cookie 方案。

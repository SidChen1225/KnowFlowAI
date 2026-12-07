# Phase 2 安全与租户隔离复查

> 日期：2026-12-05  
> 范围：认证、JWT/Refresh、TenantContext、RBAC、成员、邀请、部门  
> 性质：代码与集成测试复查，不是正式渗透测试

---

## 1. 结论

在 Phase 2 已实现范围内，未发现可直接跨租户访问或绕过角色限制的
Critical/High 实现级问题。

以下控制已落地并通过测试：

- JWT 签名/过期/会话族校验；
- 用户 ACTIVE 状态校验；
- Refresh Token 哈希、轮换、重放检测、并发单飞；
- X-Tenant-Id 成员关系与企业状态校验；
- 路径 tenantId 与 Header 一致性；
- 方法级权限 + Service 权威校验；
- 最后 OWNER 行锁；
- 邀请 Token 哈希、过期、邮箱匹配；
- 部门父节点跨租户校验；
- 敏感字段不返回。

---

## 2. 认证与会话

| 检查项 | 结果 |
| --- | --- |
| JWT 密钥来自环境变量，≥256 bit | ✅ |
| Access Token 含 `sub/jti/sid/token_type/iss/aud/iat/exp` | ✅ |
| Access Token 不含 tenant/roles | ✅ |
| 每次请求检查用户 ACTIVE + Refresh 会话族 ACTIVE | ✅ |
| Refresh Token 只存 SHA-256 | ✅ |
| Refresh 轮换使用行锁，旧 Token 立即失效 | ✅ |
| 重放撤销整个会话族 | ✅ |
| Logout 撤销会话族，旧 Access 立即失效 | ✅ |
| 登录失败统一提示，避免账号枚举 | ✅ |
| BCrypt cost 12 | ✅ |
| 密码/Token 不写日志 | ✅ 代码审查 |

---

## 3. 租户隔离

### 请求链路

```text
JWT userId
  → X-Tenant-Id 候选
  → sys_tenant_member(tenantId,userId,ACTIVE)
  → sys_tenant(ACTIVE)
  → TenantContext
  → Service 再次校验
```

### 覆盖点

| 场景 | 结果 |
| --- | --- |
| 无 Header 访问租户资源 | 403 |
| 非法/不存在 tenantId | 403 |
| 非成员 tenantId | 403 |
| 成员被禁用 | 403 |
| 企业被停用 | 403 |
| 路径 tenantId 与 Header 不一致 | 403 |
| 跨租户 memberId | 404 |
| 跨租户 invitationId | 404 |
| 跨租户部门 parentId | 400 |
| 切换工作空间 | 校验成员关系，不重签 Token |

### 例外路径

以下路径不消费 `X-Tenant-Id`：

- 注册/登录/Refresh/Logout；
- `GET/POST /tenants`；
- `POST /tenants/switch`；
- `POST /tenants/members/invitations/accept`；
- 健康检查/Swagger/Actuator。

这些路径要么是用户级，要么由请求体/邀请 Token 确定目标租户，并在 Service 重新校验。

---

## 4. RBAC

- `TenantContextFilter` 从数据库角色注入 `ROLE_*` 与权限码；
- `@PreAuthorize` 做第一层拦截；
- `MemberService` / `InvitationService` / `DepartmentService` 重新加载成员关系；
- ADMIN 不能管理 OWNER/ADMIN，不能授予 ADMIN；
- 不能修改自己或移除自己；
- 最后 OWNER 使用 `sys_tenant ... FOR UPDATE` + 活跃 OWNER 计数；
- 跨租户目标返回 404。

---

## 5. 邀请与部门

### 邀请

- 48 字节安全随机 Token；
- 数据库只存 SHA-256；
- 默认 72 小时过期；
- 同租户同邮箱仅一个 PENDING；
- 接受时校验状态、过期、邮箱、企业状态、是否已是成员；
- 取消只允许 PENDING；
- 列表不返回 Token/Token 哈希。

### 部门

- 所有成员可读；
- OWNER/ADMIN 可创建；
- 父部门必须同租户且 ACTIVE；
- 名称大小写不敏感唯一；
- 不返回其他租户部门。

---

## 6. 数据暴露

| 数据 | 处理 |
| --- | --- |
| password_hash | 不查询/不返回 |
| Refresh Token 原文 | 仅签发时返回 |
| Refresh Token 哈希 | 不返回 |
| 邀请 Token 原文 | 仅 dev/test 创建响应一次 |
| 邀请 Token 哈希 | 不返回 |
| 成员列表 | 仅必要用户字段 |
| 错误信息 | 不返回堆栈/绝对路径 |
| 跨租户资源 | 404，避免存在性泄露 |

---

## 7. 配置检查

- `JWT_SECRET` 无默认值，缺失即启动失败；
- 生产 `application-prod.yml` 要求数据库/Redis 环境变量；
- 生产 Swagger 关闭；
- 生产邀请 Token 默认不暴露；
- CORS 允许来源来自配置；
- 无状态 Bearer，不使用 Cookie Session；
- Actuator 仅 health/info。

---

## 8. 遗留风险

| 风险 | 级别 | 建议 |
| --- | --- | --- |
| Token 存在浏览器存储，XSS 可窃取 | 中 | 评估 HttpOnly Cookie / CSP / 短 TTL |
| 无登录限流 | 中 | 增加 IP/账号维度限流与锁定 |
| 无密码找回/MFA | 中 | 后续安全阶段 |
| 邀请 Token 生产无投递渠道 | 中 | 接入邮件服务 |
| 无审计日志 | 中 | 记录角色/邀请/登录安全事件 |
| 每次请求查询数据库 | 低 | Phase 3 加 Redis 缓存，数据库仍为真源 |
| dev 暴露邀请 Token | 低 | 生产配置必须为 false |
| 无正式渗透测试 | 中 | 上线前安排 |

---

## 9. 验证证据

- `mvn test`：68 个测试全部通过；
- `OpenApiDocumentationTest`：18 个路径 + Bearer Scheme；
- `SecurityIntegrationTest`：匿名/401/403；
- `RefreshTokenConcurrencyIntegrationTest`：并发轮换；
- `RefreshTokenIntegrationTest`：重放/旧 Token/过期；
- `TenantIntegrationTest`：Header/路径/跨租户；
- `MemberIntegrationTest` / `MemberServiceTest`：RBAC/最后 OWNER；
- `InvitationIntegrationTest`：过期/重复/邮箱；
- `DepartmentIntegrationTest`：重名/跨租户父节点；
- 真实 HTTP smoke：阶段 4–7 均完成并清理数据。

# Phase 7.1 设计：API Key 认证、角色修正、租户参数注入与成员启停

> 状态：已实现（详见 `PHASE-07.1.md`）  
> 基线：Phase 6 已完成，95 个后端测试通过，前端 type-check/build 与真实浏览器 E2E 通过  
> 约束：不修改 V1/V2/V3；新增数据库变更使用 V4；不升级 Spring Boot；不破坏 JWT/Refresh/SSE/多租户

---

## 1. 范围

### 本期实现

1. API Key 外部认证与权限范围；
2. OWNER / ADMIN / KNOWLEDGE_MANAGER / MEMBER 独立角色；
3. 租户 topK / chunkSize / chunkOverlap 真正注入；
4. 成员启用/停用；
5. 后端/前端测试与 Phase 6 回归。

### 不实现

- 生产部署、HTTPS、WAF；
- API Key 的管理界面重构；
- 部门级知识库 UI；
- OAuth/SSO；
- 已处理文档自动重新切片。

---

## 2. API Key 认证设计

### 2.1 数据库

新增 `V4__phase7_api_key_auth.sql`：

```sql
ALTER TABLE tenant_api_key
    ADD COLUMN scopes VARCHAR(255) NOT NULL
        DEFAULT 'chat:use,knowledge:read';

ALTER TABLE tenant_api_key
    ADD COLUMN call_count BIGINT NOT NULL DEFAULT 0;
```

- `last_used_at`、`expires_at`、`revoked_at` 复用 V2；
- 不保存明文 Key；
- `scopes` 使用逗号分隔的权限码，避免 PostgreSQL 数组与 MyBatis 类型处理的额外复杂度；
- 现有 Key 默认获得 `chat:use,knowledge:read`。

### 2.2 Key 格式

```text
Authorization: Bearer kf_<opaque-token>
```

- 创建时生成 `kf_` + 48 bytes Base64URL；
- 数据库只保存 SHA-256；
- `key_prefix` 用于界面展示；
- 前缀 `kf_` 与 JWT（`eyJ...`）明确区分。

### 2.3 认证 Filter

新增 `ApiKeyAuthenticationFilter`：

- `JwtAuthenticationFilter` 遇到 `Bearer kf_...` 直接放行给 API Key Filter；
- API Key Filter 位于 `TenantContextFilter` 之后、授权 Filter 之前；
- 校验：
  1. Key 哈希存在；
  2. `revoked_at IS NULL`；
  3. `expires_at IS NULL OR expires_at > now()`；
  4. Key 所属租户 `ACTIVE`；
  5. Key 创建者用户 `ACTIVE`；
  6. 若请求带 `X-Tenant-Id`，必须等于 Key 的 `tenant_id`，否则 403；
- 认证成功后：
  - 使用 Key 创建者构造 `CustomUserDetails`，兼容现有 Controller 的 principal 类型；
  - 构造 `TenantContext(apiKeyId, tenantId, userId, MEMBER, scopes)`；
  - authorities 只包含 Key scopes，不包含角色权限；
  - 更新 `last_used_at`、`call_count = call_count + 1`；
  - 请求结束清理 `TenantContextHolder`。

### 2.4 外部端点白名单

API Key 仅允许数据面只读/问答：

| 方法 | 路径 | 必需 scope |
| --- | --- | --- |
| POST | `/chat/stream` | `chat:use` + `knowledge:read` |
| GET | `/knowledge-bases` | `knowledge:read` |
| GET | `/knowledge-bases/{id}` | `knowledge:read` |
| GET | `/knowledge-bases/{id}/documents` | `knowledge:read` |
| GET | `/documents/{id}` | `knowledge:read` |
| GET | `/documents/{id}/status` | `knowledge:read` |

- `/auth/**`、`/tenants/**`、`/settings/**`、`/usage/**`、`/members/**`、`/dashboard/**` 不允许 API Key；
- 上传、删除、重试、应用管理、用量管理均拒绝；
- `ChatController` 增加 `knowledge:read` 要求；
- `KnowledgeAccessService.requireActor` 对 `apiKeyId != null` 返回 `MEMBER` 角色、无部门；
  - 只可读 `ALL` 可见知识库；
  - 不能通过 Key 获得 OWNER/ADMIN 角色；
  - `ADMIN` 可见知识库默认不可被 Key 读取，后续如需支持需增加 scope/ACL 规则。

### 2.5 Key 权限范围

允许的 scope 先限定为：

```text
chat:use
knowledge:read
```

- 创建 Key 请求可选 `scopes`，默认两者；
- 空列表拒绝；
- 非白名单 scope 返回 400；
- 列表回显 scopes 与 callCount；
- 完整 secret 只在创建响应出现一次。

### 2.6 即时失效

每次请求都查数据库，不做缓存；吊销/过期/停用立即生效。
`call_count` 是累计认证成功次数，不是计费数据。

---

## 3. 角色映射修正

### 3.1 前端

- `RoleCode` 增加 `OWNER`；
- `ROLES` 增加 `OWNER`：
  - 显示名：所有者
  - ADMIN：管理员
  - KNOWLEDGE_MANAGER：知识库管理员
  - MEMBER：普通成员
- `ROLE_MAP` 完整支持四角色；
- `adapters.roleCode` 不再把 OWNER 折叠为 ADMIN；
- `authStore.roleLabel` 增加所有者；
- `MemberView`：
  - `canManage` 改为 OWNER/ADMIN；
  - 管理员统计包含 OWNER 与 ADMIN；
  - 角色显示来自后端真实值；
- `InviteMemberDialog` 不允许邀请 OWNER（后端也不允许）；
- `memberApi.toBackendRole` 保留 OWNER，不再统一映射 ADMIN；
- 所有 `auth.roleCode !== 'MEMBER'` 的管理判断仍成立。

### 3.2 后端

- `TenantRole` 已保留四角色，不改变存储值；
- `OWNER` 仍拥有全部权限；
- ADMIN 仍不能管理 OWNER/同级 ADMIN；
- 增加 `/auth/me`、成员列表、角色更新回归测试；
- 前端角色值只影响展示/隐藏，不替代后端校验。

---

## 4. 租户模型参数注入

### 4.1 配置读取

新增 `TenantModelConfigService`：

```java
record TenantModelConfig(
    int topK,
    int chunkSize,
    int chunkOverlap
) {}
```

- 从 `tenant_setting` 的 `models` JSON 读取；
- 只使用 `TenantContextHolder.require().tenantId()`；
- 参数校验：
  - `topK` 1..20；
  - `chunkSize` 128..2048；
  - `chunkOverlap` 0..chunkSize-1；
- 缺失/非法时回退系统默认；
- Settings 保存时继续做同样的强校验；
- 不提供按请求 tenantId 读取的入口。

### 4.2 topK

- `ChatStreamService` 读取当前租户配置；
- `RagRetriever.retrieve(..., int topK)` 使用传入值；
- 不再直接读取 `KnowFlowProperties.chat.topK`；
- `pipelineTrace.sqlFilter` 记录实际 topK；
- 默认值仍为 5。

### 4.3 chunkSize / chunkOverlap

- `DocumentPipelineService` 对新任务读取当前租户配置；
- `TextChunker.chunk(parsed, tenantChunkSize, tenantOverlap, maxChunks)`；
- 已处理文档不自动重新切片；
- 显式 `reindex` 属于用户动作，可重新按当前租户配置切片（需在文档说明）；
- KB 的 `chunkSize/chunkOverlap` 字段保留为创建时元数据/展示，不再作为新文档的默认来源（如果确认采用“租户配置优先”）。

### 4.4 多租户

- 文档任务使用 `document_task.tenant_id`；
- Chat 使用 `TenantContext.tenantId()`；
- 禁止 Controller 接收任意 tenantId 读取设置；
- 租户配置测试覆盖两个租户不同 topK/chunkSize。

---

## 5. 成员启停

### 5.1 权限与接口

新增权限：

```text
member:status
```

- OWNER：全部；
- ADMIN：增加 `member:status`；
- KM/MEMBER：不可操作。

接口：

```text
PUT /api/v1/tenants/members/{memberId}/status
{
  "status": "ACTIVE" | "DISABLED"
}
```

### 5.2 规则

- 所有查询带 `tenant_id`；
- 目标成员必须属于当前租户，否则 404；
- 不允许停用自己；
- OWNER/ADMIN 才能操作；
- ADMIN 不能操作 OWNER/同级 ADMIN；
- 停用最后一个有效 OWNER 返回 409；
- 使用 `sys_tenant ... FOR UPDATE` 串行化 owner 数量变化；
- 重复设置相同状态幂等返回。

### 5.3 Token 失效策略

停用成员时：

1. 更新 `sys_tenant_member.status = DISABLED`；
2. 撤销该用户全部有效 Refresh Token family（当前 token 表无 tenant 维度，只能全局撤销）；
3. JWT Filter 的 `existsActiveFamily` 失败，现有 Access Token 立即失效；
4. 即使旧 Access Token 仍能通过验签，`TenantContextFilter` 的 ACTIVE 成员校验也会拒绝该租户；
5. 重新启用不会恢复旧 Token，用户需重新登录。

这是“严格全局失效”策略；如果后续需要“仅失效当前租户”，需要给 Refresh Token 增加 tenant_id 或改为会话表。

### 5.4 前端

- `memberApi.toggleStatus` 真实调用 PUT；
- `MemberView` 在停用前二次确认；
- 停用后列表显示“已禁用”；
- 成员启停不依赖 Mock；
- 角色显示为四角色。

---

## 6. 数据库迁移

只新增：

```text
knowflow-server/src/main/resources/db/migration/V4__phase7_api_key_auth.sql
```

内容：

```sql
ALTER TABLE tenant_api_key
    ADD COLUMN scopes VARCHAR(255) NOT NULL
        DEFAULT 'chat:use,knowledge:read';

ALTER TABLE tenant_api_key
    ADD COLUMN call_count BIGINT NOT NULL DEFAULT 0;
```

无成员表变更，无 V1/V2/V3 修改。

---

## 7. 文件清单

### 后端新增

```text
common/security/ApiKeyAuthenticationFilter.java
settings/enums/ApiKeyScope.java
settings/service/TenantModelConfigService.java
member/dto/UpdateMemberStatusRequest.java
src/test/java/.../ApiKeyAuthIntegrationTest.java
src/test/java/.../TenantModelConfigIntegrationTest.java
src/test/java/.../MemberStatusIntegrationTest.java
```

### 后端修改

```text
db/migration/V4__phase7_api_key_auth.sql
common/security/SecurityConfig.java
common/security/JwtAuthenticationFilter.java
common/security/CustomUserDetails.java（如需要 API Key 构造）
tenant/context/TenantContext.java
tenant/filter/TenantContextFilter.java
tenant/enums/TenantPermission.java
tenant/enums/TenantRole.java
tenant/mapper/SysTenantMemberMapper.java
auth/mapper/SysRefreshTokenMapper.java
settings/entity/TenantApiKey.java
settings/mapper/TenantApiKeyMapper.java
settings/dto/CreateApiKeyRequest.java
settings/vo/ApiKeyVO.java
settings/vo/CreatedApiKeyVO.java
settings/service/SettingsService.java
knowledge/service/KnowledgeAccessService.java
chat/controller/ChatController.java
chat/rag/RagRetriever.java
chat/service/ChatStreamService.java
document/service/DocumentPipelineService.java
member/controller/MemberController.java
member/service/MemberService.java
```

### 前端修改

```text
src/types/index.ts
src/constants/index.ts
src/api/adapters.ts
src/stores/auth.ts
src/api/modules/member.ts
src/api/modules/settings.ts（如回显 scopes/callCount）
src/views/member/MemberView.vue
src/components/member/InviteMemberDialog.vue
src/views/settings/SettingsView.vue（如展示 scopes/callCount）
```

---

## 8. 测试计划

### 后端

API Key：

- 有效 Key 调 `/chat/stream` 或 `/knowledge-bases` 成功；
- 无效 Key 401；
- 过期 Key 401；
- 吊销后立即 401；
- `X-Tenant-Id` 指向其他租户 403；
- 缺少 scope 403；
- `call_count/last_used_at` 增长；
- 普通 JWT 登录不受影响。

角色：

- `/auth/me` OWNER 显示 OWNER；
- 前端 OWNER 显示“所有者”；
- OWNER 可管理，ADMIN 不能管理 OWNER；
- 四角色枚举与权限矩阵回归。

租户参数：

- 租户 A topK=1，租户 B topK=5，检索 trace 不同；
- 租户 A chunkSize=128，租户 B chunkSize=512，新文档 chunk 数不同；
- overlap 非法回退/400；
- 已处理文档不因设置变化自动重切。

成员：

- ADMIN/OWNER 可停用普通成员；
- MEMBER 停用 403；
- 跨租户 404；
- 停用最后一个 OWNER 409；
- 停用自己 409；
- 停用后 Refresh Token 撤销、Access Token 失效；
- 重新启用需重新登录。

### 前端

- `pnpm type-check`；
- `pnpm build`；
- 浏览器 E2E：
  - OWNER 登录显示“所有者”；
  - 成员列表显示真实角色；
  - 停用/启用真实调用 API；
  - 无 Mock 请求混入；
  - 设置/聊天/知识库回归。

### 回归

- Phase 2–6 的 95 个测试保持通过；
- 现有 SSE、Refresh Token、JWT、多租户测试保持通过。

---

## 9. 风险与已知边界

1. 当前 Refresh Token 表没有 tenant_id，停用成员会全局撤销该用户 Refresh Token；这是安全优先策略。
2. API Key 默认只能访问 `ALL` 可见知识库；`ADMIN`/部门可见库不开放，避免 Key 绕过 ACL。
3. API Key scope 只开放 `chat:use`、`knowledge:read`，写操作不开放。
4. `reindex` 是显式动作，可能按新配置重新切片；不自动触发。
5. 前端只做角色展示与 API 调用，权限仍由后端强制校验。
6. 不新增 API Key 管理 UI 的复杂 scope 编辑器，仅在创建时使用默认 scope 或现有表单扩展。
7. 生产部署、HTTPS、审计和限流不在本期。

---

## 10. 已确认决策

1. 租户配置优先；新文档使用 `tenant_setting.models` 的 `chunkSize/chunkOverlap`，KB 字段保留为创建时元数据。
2. 停用成员时撤销该用户全部 Refresh Token，旧 Access Token 立即失效；重新启用需重新登录。
3. API Key 仅开放 `chat:use + knowledge:read`，仅 Chat/知识库/文档只读端点。
4. 本期前端使用默认两个 scope，创建接口支持 scopes，列表展示即可。

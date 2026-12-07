# Phase 7.1 实施报告：API Key、角色、租户参数与成员启停

> 日期：2026-12-06  
> 状态：已完成  
> 后端测试：108 个通过  
> 前端：type-check/build 通过，真实浏览器 E2E 通过  
> 数据库：V4 迁移（V1/V2/V3 未修改）

---

## 1. 交付能力

| 能力 | 状态 |
| --- | --- |
| API Key 外部认证 | ✅ |
| API Key scope | ✅ `chat:use` / `knowledge:read` |
| API Key 吊销/过期即时失效 | ✅ |
| API Key 租户隔离与 `X-Tenant-Id` 防绕过 | ✅ |
| API Key 调用次数/最近使用 | ✅ |
| OWNER 独立角色 | ✅ |
| OWNER 前端显示“所有者” | ✅ |
| 租户 topK 注入 Chat | ✅ |
| 租户 chunkSize/chunkOverlap 注入新文档 | ✅ |
| 成员启用/停用 | ✅ |
| 停用成员旧 Token 失效 | ✅ |
| 最后一个 OWNER 保护 | ✅ |
| API Key 过期时间与状态 | ✅ |
| 成员停用联动撤销当前租户 API Key | ✅ |
| OWNER/ADMIN 操作入口过滤 | ✅ |
| 租户 rerankScoreThreshold 注入 | ✅ |
| 完整 Security Filter Chain 测试 | ✅ |
| 108 个后端测试 | ✅ |
| Phase 6 回归 | ✅ |

---

## 2. API Key 认证

### 2.1 使用方式

```http
Authorization: Bearer kf_<opaque-token>
```

- 不需要 `X-Tenant-Id`；
- 如果携带 `X-Tenant-Id`，必须等于 Key 所属租户，否则 403；
- JWT 与 API Key 可共存，JWT 行为不变。

### 2.2 允许端点

```text
POST /api/v1/chat/stream
GET  /api/v1/knowledge-bases
GET  /api/v1/knowledge-bases/{id}
GET  /api/v1/knowledge-bases/{id}/documents
GET  /api/v1/documents/{id}
GET  /api/v1/documents/{id}/status
```

其他管理端点（`/auth`、`/tenants`、`/settings`、`/usage`、`/members`、
`/dashboard`、上传/删除/重试）拒绝。

### 2.3 Scope

```text
chat:use
knowledge:read
```

- 默认创建两个 scope；
- 创建接口支持 `scopes` 数组；
- 仅白名单 scope 可写入；
- `POST /chat/stream` 需要两个 scope；
- 知识库/文档只读需要 `knowledge:read`。

### 2.4 安全约束

- 数据库只保存 SHA-256，不保存明文；
- 每次请求查询 Key 状态，吊销/过期立即生效；
- Key 创建者用户或租户停用时拒绝；
- API Key 不继承创建者的 OWNER/ADMIN 角色；
- `KnowledgeAccessService` 对 API Key 使用 `MEMBER` ACL（只能读 `ALL` 可见知识库）；
- `call_count` 和 `last_used_at` 每次认证成功更新；
- `expiresAt` 可选，留空表示永不过期；
- 列表状态：`ACTIVE / EXPIRED / REVOKED`；
- 成员停用时撤销该用户在当前租户创建的 Key，其他租户 Key 不受影响。

---

## 3. 角色修正

前端四角色：

| code | 显示 |
| --- | --- |
| OWNER | 所有者 |
| ADMIN | 管理员 |
| KNOWLEDGE_MANAGER | 知识库管理员 |
| MEMBER | 成员 |

- `RoleCode` 增加 OWNER；
- `ROLES/ROLE_MAP` 完整四角色；
- adapter 不再把 OWNER 折叠为 ADMIN；
- `MemberView` 管理判断：OWNER/ADMIN；
- 邀请成员不提供 OWNER；
- 后端权限矩阵不变，OWNER 仍拥有全部权限；
- `/auth/me` 返回真实 OWNER。

---

## 4. 租户模型参数

新增 `TenantModelConfigService`：

- 只从可信 `TenantContext` 读取当前租户；
- 文档 worker 使用数据库 `document_task.tenant_id` 的 `forTenant()`；
- `topK` 1..20；
- `chunkSize` 128..2048；
- `chunkOverlap` 0..chunkSize-1；
- `rerankScoreThreshold` 0..1；
- 缺失/非法回退默认值。

注入：

- `RagRetriever.retrieve(..., topK)`；
- `pipelineTrace.sqlFilter` 显示实际 topK；
- `DocumentPipelineService` 对新文档使用租户 chunkSize/overlap；
- `ChatStreamService` 将租户 `rerankScoreThreshold` 传给 `RerankService`；
- 已处理文档不自动重新切片。

---

## 5. 成员启停

```text
PUT /api/v1/tenants/members/{memberId}/status
{ "status": "ACTIVE" | "DISABLED" }
```

规则：

- 仅 OWNER/ADMIN；
- ADMIN 不能操作 OWNER/同级 ADMIN；
- 不能操作自己；
- 跨租户 404；
- 停用最后一个有效 OWNER 409；
- 停用后撤销该用户全部 Refresh Token；
- 同一事务撤销该用户在当前租户创建的 API Key；
- 其他租户创建的 API Key 不受影响；
- JWT Filter 的 active-family 校验使旧 Access Token 立即失效；
- 重新启用不恢复旧 Token/API Key，需重新登录并重建 Key。

---

## 6. 数据库迁移

新增：

```text
knowflow-server/src/main/resources/db/migration/V4__phase7_api_key_auth.sql
```

```sql
ALTER TABLE tenant_api_key
    ADD COLUMN scopes VARCHAR(255) NOT NULL
        DEFAULT 'chat:use,knowledge:read';

ALTER TABLE tenant_api_key
    ADD COLUMN call_count BIGINT NOT NULL DEFAULT 0;
```

未修改 V1/V2/V3，无新表。

API Key 的 `expires_at` 来自 V2 既有字段，本次不新增 V5。

---

## 7. 核心修改文件

### 后端

```text
common/security/ApiKeyAuthenticationFilter.java
common/security/SecurityConfig.java
common/security/JwtAuthenticationFilter.java
tenant/context/TenantContext.java
tenant/filter/TenantContextFilter.java
tenant/enums/TenantPermission.java
tenant/enums/TenantRole.java
tenant/mapper/SysTenantMemberMapper.java
auth/mapper/SysRefreshTokenMapper.java
settings/entity/TenantApiKey.java
settings/enums/ApiKeyScope.java
settings/mapper/TenantApiKeyMapper.java
settings/dto/CreateApiKeyRequest.java
settings/vo/ApiKeyVO.java
settings/vo/CreatedApiKeyVO.java
settings/service/SettingsService.java
settings/service/TenantModelConfigService.java
knowledge/service/KnowledgeAccessService.java
chat/controller/ChatController.java
chat/rag/RagRetriever.java
chat/service/ChatStreamService.java
document/service/DocumentPipelineService.java
member/controller/MemberController.java
member/service/MemberService.java
member/dto/UpdateMemberStatusRequest.java
```

### 前端

```text
src/types/index.ts
src/constants/index.ts
src/api/adapters.ts
src/stores/auth.ts
src/api/modules/member.ts
src/views/member/MemberView.vue
src/components/member/InviteMemberDialog.vue
src/views/settings/SettingsView.vue
```

### 测试

```text
ApiKeyAuthIntegrationTest.java
TenantModelConfigIntegrationTest.java
MemberStatusIntegrationTest.java
MemberServiceTest.java（最后一个 OWNER）
SettingsIntegrationTest.java（OWNER 展示）
OpenApiDocumentationTest.java（成员状态路径）
```

---

## 8. 测试结果

```text
mvn test
Tests run: 108, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS

mvn package
BUILD SUCCESS

pnpm type-check
✔ vue-tsc --noEmit

pnpm build
✔ built in 7.50s
```

新增覆盖：

- API Key 有效/无效/过期/吊销；
- API Key tenant 伪造 403；
- scope 不足 403；
- 管理端点拒绝；
- 完整 Security Filter Chain（非单 Filter 测试）；
- `call_count/last_used_at`；
- API Key 过期时间校验、EXPIRED 状态；
- 两租户不同 topK/chunkSize；
- 两租户不同 rerank threshold；
- 成员停用及旧 Token 失效；
- 成员停用撤销当前租户 API Key，其他租户 Key 保持有效；
- 成员权限/跨租户；
- 新登录后租户成员无效返回 403；
- 最后一个 OWNER 保护（服务层单测）；
- OWNER 后端展示。

---

## 9. 真实浏览器 E2E

- OWNER 登录显示“所有者”；
- 成员列表显示 OWNER / MEMBER 独立角色；
- 管理员停用成员，确认弹窗，列表显示“已禁用”；
- OWNER 显示“所有者”，ADMIN 仅显示 KM/MEMBER 操作入口；
- API Key 创建弹窗有过期时间选择，列表显示过期时间与 ACTIVE/EXPIRED/REVOKED；
- 无 JS 错误、无 4xx/5xx 资源响应；
- 停用后旧成员 Token 访问返回 401（Refresh family 已撤销）；
- 成员重新登录后访问该租户返回 403（成员状态非 ACTIVE）；
- API Key `GET /knowledge-bases` 返回 200；
- API Key 列表显示 scope 与调用次数。

截图：

```text
knowflow-server/docs/screenshots/phase71-members.png
knowflow-server/docs/screenshots/phase71-closure-members.png
```

---

## 10. 已知边界

1. API Key 只开放数据面只读/问答；写操作不开放。
2. API Key 只能访问 `ALL` 可见知识库；`ADMIN`/部门 ACL 库不开放。
3. 停用成员会撤销该用户所有租户的 Refresh Token，因为当前 Refresh Token 表没有 tenant_id；API Key 只撤销当前租户。
4. 成员重新启用不会恢复旧会话，需要重新登录。
5. `reindex` 是显式动作，可能按当前租户配置重新切片；不自动触发。
6. 前端不提供复杂 scope 编辑器，创建时使用默认两 scope。
7. 生产部署、HTTPS、审计、限流不在本期。

---

## 11. Phase 6 回归

- Phase 6 的 95 个测试全部保留并通过；
- 新增 13 个测试后总数 108；
- 登录、Refresh、知识库、文档、Chat SSE、应用、用量、设置、Dashboard 真实流程保持；
- V4 迁移在开发库和测试库均成功应用。

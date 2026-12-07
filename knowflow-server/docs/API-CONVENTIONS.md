# KnowFlow AI — API 统一约定与路由

> 当前实际开放：Phase 2–8 的系统、认证、工作空间、成员/RBAC、部门、知识库、文档、RAG/Chat、应用、用量、Settings、Dashboard 与 API Key 接口。  
> 文档任务内部通过 RabbitMQ 传递元数据，HTTP API 契约不变。
> 前端默认使用真实 API（`VITE_USE_MOCK=false`）。

---

## 1. 基础约定

```text
Base URL:  http://localhost:8080/api/v1
Encoding:  UTF-8
Content:   application/json（上传为 multipart/form-data，问答流为 text/event-stream）
分页:      page 从 1 开始，size 默认 10，最大 200
时间:      ISO-8601，如 2026-12-05T11:31:43+08:00
```

生产环境前端配置应使用：

```dotenv
VITE_API_BASE_URL=http://localhost:8080/api/v1
```

> 前端默认使用真实 API；联调时 Base URL 必须为 `/api/v1`。
> 所有已实现页面均已接入真实接口，Mock 仅保留为离线演示模式。

---

## 2. 统一响应

### 成功

```json
{
  "code": 200,
  "message": "success",
  "data": {}
}
```

### 失败

```json
{
  "code": 403,
  "message": "无权访问该知识库",
  "data": null
}
```

HTTP 状态与 `code` 保持一致。客户端应同时处理：
- HTTP 状态用于网络层/监控；
- `code` 用于业务分支；
- `message` 可用于友好提示（仍需前端兜底）。

### 校验失败

```json
{
  "code": 400,
  "message": "请求参数校验失败",
  "data": {
    "email": "请输入有效的邮箱地址",
    "password": "密码至少 8 位"
  }
}
```

---

## 3. 统一分页

```json
{
  "code": 200,
  "message": "success",
  "data": {
    "records": [],
    "total": 0,
    "page": 1,
    "size": 10
  }
}
```

对应 Java：`PageResponse<T>`。

---

## 4. 请求头

| Header | 说明 |
| --- | --- |
| `Authorization` | Phase 2 启用：`Bearer <accessToken>` |
| `X-Tenant-Id` | 当前工作空间 ID；后端必须校验用户属于该租户，不能直接信任 |
| `X-Request-Id` | 可选；客户端可传 8–64 位安全字符，否则服务端生成 |
| `Content-Type` | JSON / multipart / SSE 按接口 |

响应头会返回 `X-Request-Id`，日志使用同一 ID 关联。

### 租户上下文安全规则

1. 后端从 JWT 得到 `userId`。
2. 从 `X-Tenant-Id` 得到候选租户 ID。
3. 查询 `sys_tenant_member` 验证 `(tenantId, userId, status=ACTIVE)`。
4. 把验证后的 `TenantContext` 放入请求作用域。
5. 所有业务 SQL 使用 `TenantContext.tenantId`，绝不使用请求体中的 tenantId。
6. 切换工作空间只是改变该 Header；服务端每次都重新授权。

---

## 5. 错误码

| code | 含义 |
| --- | --- |
| 200 | 成功 |
| 400 | 参数错误 / 校验失败 |
| 401 | 未登录或 Token 失效 |
| 403 | 无权限 / 非租户成员 / ACL 拒绝 |
| 404 | 资源不存在（同时避免泄露跨租户资源是否存在） |
| 405 | 方法不支持 |
| 409 | 状态冲突 / 重复资源 |
| 413 | 上传超过限制 |
| 422 | 语义无法处理（例如知识库维度不匹配） |
| 429 | 限流 |
| 500 | 内部错误 |
| 503 | 依赖不可用 / 服务降级 |

---

## 6. Phase 2/3/4/5/6/7.1 实际接口

所有业务接口位于 `/api/v1`，成功/失败均使用统一响应体。  
`Authorization: Bearer <accessToken>` 用于登录接口；租户接口还必须携带
`X-Tenant-Id`，由服务端校验成员关系。

### Auth

| 方法 | 路径 | 请求 | 说明 |
| --- | --- | --- | --- |
| POST | `/auth/register` | `{username,email,password}` | 创建用户、默认工作空间、OWNER，返回 Token |
| POST | `/auth/login` | `{account,password}` | 用户名或邮箱登录 |
| POST | `/auth/refresh` | `{refreshToken}` | 轮换 Refresh Token |
| POST | `/auth/logout` | 无 | 需 Bearer；撤销当前会话族 |
| GET | `/auth/me` | 无 | 用户、工作空间；可选 `X-Tenant-Id` 填充当前工作空间 |

注册约束：用户名 3–32 位字母/数字/下划线；密码 8–64 位且同时包含字母和数字。  
登录失败统一返回 401，不区分账号不存在或密码错误。

### Tenants

| 方法 | 路径 | Header | 说明 |
| --- | --- | --- | --- |
| GET | `/tenants` | 无 | 我的工作空间 |
| POST | `/tenants` | 无 | 创建工作空间，创建者 OWNER |
| GET | `/tenants/current` | X-Tenant-Id | 当前工作空间 |
| GET | `/tenants/{tenantId}` | X-Tenant-Id | 详情；路径必须与 Header 一致 |
| PUT | `/tenants/{tenantId}` | X-Tenant-Id | 修改名称；OWNER/ADMIN |
| POST | `/tenants/switch` | 无 | Body `{tenantId}`；校验成员关系，不重签 Token |

`/tenants`、`/tenants/switch` 是 Header 例外；其余租户路径必须携带
`X-Tenant-Id`，且路径中的 tenantId 必须与 Header 相同。

### Members / RBAC

| 方法 | 路径 | 权限 |
| --- | --- | --- |
| GET | `/tenants/members` | `member:read` |
| PUT | `/tenants/members/{memberId}/role` | `member:role` |
| PUT | `/tenants/members/{memberId}/status` | `member:status` |
| PUT | `/tenants/members/{memberId}/department` | `member:department` |
| DELETE | `/tenants/members/{memberId}` | `member:remove` |

部门分配请求：

```json
{
  "departmentId": 12
}
```

`departmentId=null` 清除部门。部门必须属于当前租户且为 ACTIVE。

规则：

- ADMIN 不能管理 OWNER/ADMIN，不能授予 ADMIN；
- 不能修改自己的角色或移除自己；
- 最后一个 OWNER 不能降级/移除；
- 跨租户 memberId 返回 404。

### Invitations

| 方法 | 路径 | Header | 权限 |
| --- | --- | --- | --- |
| POST | `/tenants/members/invitations` | X-Tenant-Id | `member:invite` |
| GET | `/tenants/members/invitations` | X-Tenant-Id | `member:invite` |
| POST | `/tenants/members/invitations/accept` | 无 | 登录用户 + Token |
| DELETE | `/tenants/members/invitations/{invitationId}` | X-Tenant-Id | `member:invite` |

邀请 Token 只存 SHA-256，默认 72 小时过期。开发/测试环境
`knowflow.invitation.expose-token=true` 时创建响应返回一次 `invitationToken`；
生产默认关闭，列表永远不返回 Token。

### Departments

| 方法 | 路径 | 权限 |
| --- | --- | --- |
| GET | `/tenants/departments` | `department:read` |
| POST | `/tenants/departments` | `department:create` |

知识库 DEPARTMENT ACL：

- ALL：所有有效成员；
- DEPARTMENT：成员 `department_id` 命中 `knowledge_base_department`；
- ADMIN/OWNER：跨部门读取；
- KNOWLEDGE_MANAGER：仍受部门 ACL 限制；
- API Key：无部门上下文，只能读取 ALL；
- 知识库/文档/RAG SQL 同时限制 `tenant_id`。

创建请求：

```json
{
  "name": "Engineering",
  "parentId": null,
  "sortOrder": 1
}
```

### Knowledge & Documents（Phase 3）

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| GET | `/knowledge-bases` | `knowledge:read` + ACL | 分页/搜索/排序 |
| POST | `/knowledge-bases` | `knowledge:manage` | 创建；Embedding 维度由服务端锁定 |
| GET | `/knowledge-bases/{id}` | `knowledge:read` + ACL | 详情 |
| PUT | `/knowledge-bases/{id}` | `knowledge:manage` + ACL | 修改名称/描述/可见性/部门 |
| DELETE | `/knowledge-bases/{id}` | OWNER/ADMIN | 有处理中文档返回 409 |
| POST | `/knowledge-bases/{id}/reindex` | OWNER/ADMIN | 重建文档任务 |
| GET | `/knowledge-bases/embedding-models` | `knowledge:read` | 当前部署模型 |
| GET | `/knowledge-bases/{id}/documents` | `knowledge:read` + ACL | 文档分页 |
| POST | `/knowledge-bases/{id}/documents` | `document:manage` + ACL | multipart 上传，异步处理 |
| GET | `/documents/{id}` | `knowledge:read` + ACL | 文档详情 |
| GET | `/documents/{id}/status` | `knowledge:read` + ACL | 状态轮询 |
| POST | `/documents/{id}/retry` | `document:manage` + ACL | 仅 FAILED |
| DELETE | `/documents/{id}` | `document:manage` + ACL | 处理中返回 409 |

ACL：

- OWNER/ADMIN 可读租户内全部知识库；
- `ALL`：所有有效成员；
- `DEPARTMENT`：成员部门在 `knowledge_base_department` 中；
- `ADMIN`：仅 OWNER/ADMIN；
- MEMBER 只读；KM/ADMIN/OWNER 可管理文档。

上传限制：

- PDF / DOCX / DOC / TXT；
- 单文件 ≤ 50MB；
- 校验扩展名与 MIME；
- 文件名只做展示，`storage_key` 由服务端生成；
- 上传返回 PENDING，由数据库任务 Worker 异步处理。

七阶段：

```text
UPLOAD → SAVE → PARSE → CHUNK → EMBEDDING → INDEX → DONE
```

### Chat / RAG（Phase 4）

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/chat/conversations` | 当前用户 ACTIVE 会话 |
| POST | `/chat/conversations` | 新建空会话 |
| GET | `/chat/conversations/{conversationId}` | 会话与消息/引用 |
| DELETE | `/chat/conversations/{conversationId}` | 删除会话 |
| DELETE | `/chat/conversations/{conversationId}/messages` | 清空消息 |
| POST | `/chat/stream` | SSE RAG 问答 |

问答请求：

```json
{
  "conversationId": 12,
  "question": "退款政策是什么？",
  "kbIds": [1, 2],
  "rerankEnabled": false
}
```

- `conversationId` 可空，自动创建；
- `kbIds` 未传/null 时检索当前用户全部可读知识库；
- `kbIds: []` 是显式空范围，返回 400，不解释为“全部可读”；
- 指定不可读 KB 返回 403；
- SSE citations 包含 `knowledgeBaseId/docId/docName/kbName/page/vectorScore/rerankScore/snippet`；
- Phase 4 忽略 `rerankEnabled`；
- 会话只允许 `tenant_id + user_id` 本人访问，跨用户 404。

SSE：

```text
event: meta      data: {"conversationId":...,"messageId":...,"pipelineTrace":{...}}
event: token     data: {"content":"..."}
event: citations data: [{...}]
event: done      data: {"messageId":"...","isMock":false}
event: error     data: {"code":"...","message":"..."}
```

开发环境 `local-hash` 无语义，检索使用 pg_trgm lexical 回退；
生产使用 pgvector cosine。回答默认 `local-extractive`，生产配置
`CHAT_PROVIDER=openai` 接入 OpenAI-compatible `/chat/completions`。

### Applications（Phase 5）

| 方法 | 路径 | 权限 |
| --- | --- | --- |
| GET | `/applications` | 成员看已发布；管理者看全部 |
| POST | `/applications` | `application:manage` |
| GET | `/applications/{applicationId}` | 已发布或管理者 |
| PUT | `/applications/{applicationId}` | `application:manage` |
| PATCH | `/applications/{applicationId}/publish` | `application:manage` |
| DELETE | `/applications/{applicationId}` | OWNER/ADMIN |

- 名称租户内大小写不敏感唯一；
- 发布前必须绑定至少一个知识库；
- 绑定 KB 必须同租户且当前用户可读；
- 未发布应用普通成员不可见；
- Chat 可选 `applicationId`，应用级 systemPrompt、llmModel、rerankModel 生效。

### Usage（Phase 5）

```text
GET /api/v1/usage/stats?range=7d|30d|month|quarter
```

- `usage:read`：OWNER/ADMIN/KNOWLEDGE_MANAGER；
- 租户汇总；
- 记录 CHAT / EMBEDDING / RERANK 原始明细；
- 返回 kpis/trend/modelDistribution/memberRanking/quota；
- 当前 `ai_usage_record` 无 KB 字段，`kbRanking` 返回空数组，不伪造数据。

### Rerank（Phase 5）

- `local-lexical`：开发/测试 token 重叠重排；
- OpenAI-compatible `/rerank`：生产；
- 应用 `rerankModel` 非空或请求 `rerankEnabled=true` 时启用；
- `chat_source.relevance_score` 保存最终分数；
- SSE citations 同时返回 vectorScore/rerankScore。

### Settings（Phase 6）

| 方法 | 路径 | 权限 |
| --- | --- | --- |
| GET | `/settings/models` | `chat:use` |
| PUT | `/settings/models` | OWNER/ADMIN |
| GET | `/settings/api-keys` | OWNER/ADMIN |
| POST | `/settings/api-keys` | OWNER/ADMIN |
| DELETE | `/settings/api-keys/{id}` | OWNER/ADMIN |
| GET | `/settings/notifications` | `chat:use` |
| PUT | `/settings/notifications` | OWNER/ADMIN |

- 模型/通知配置写入 `tenant_setting` JSONB；
- API Key 只存 SHA-256，完整值仅创建响应返回一次；
- API Key 认证过滤器见 Phase 7.1；scope 使用 `chat:use/knowledge:read`；
- Chat 读取租户 `llmModel`，应用级配置优先；
- `llmTemperature` / `llmMaxTokens` 每次 Chat 从 `tenant_setting` 解析并注入 Provider；
- 参数范围 `0..2` / `1..32768`；非法历史值回退 `knowflow.chat.temperature/max-tokens`；
- `topK` 注入 Chat 检索，`chunkSize/chunkOverlap` 注入新文档切片；
- `rerankScoreThreshold` 注入 Rerank；
- 租户配置优先于知识库创建时的切片元数据；
- 已处理文档不自动重新切片，显式 reindex 除外。

### API Key 外部认证（Phase 7.1）

```http
Authorization: Bearer kf_<opaque-token>
```

- 不需要 `X-Tenant-Id`；若携带必须等于 Key 所属租户，否则 403；
- 允许端点仅：
  - `POST /chat/stream`
  - `GET /knowledge-bases`
  - `GET /knowledge-bases/{id}`
  - `GET /knowledge-bases/{id}/documents`
  - `GET /documents/{id}`
  - `GET /documents/{id}/status`
- scope：`chat:use`、`knowledge:read`；
- `POST /chat/stream` 只要求 `chat:use`；
- 知识库/文档读取要求 `knowledge:read`；
- 创建时 scopes 必填，至少一个合法值；NULL/空数组/未知 scope 返回 400；
- 数据库中的 NULL/空白/未知/部分非法 scope 在认证时 fail-closed，返回 401；
- Key 合法但缺少当前接口 scope 返回 403；
- API Key 不继承 OWNER/ADMIN 权限，只走 MEMBER ACL；
- 吊销/过期即时生效；
- `expiresAt` 可选，留空表示永不过期；
- 状态：`ACTIVE / EXPIRED / REVOKED`；
- `call_count`、`last_used_at` 在 `tenant_api_key` 记录；
- 成员停用/移除只撤销其在当前租户创建的 Key。

### 成员启停（Phase 7.1）

```text
PUT /api/v1/tenants/members/{memberId}/status
{"status":"ACTIVE"|"DISABLED"}
```

- 权限：OWNER/ADMIN，ADMIN 不能操作 OWNER/同级 ADMIN；
- 不能操作自己；
- 停用最后一个有效 OWNER 409；
- 停用会撤销该用户全部 Refresh Token，旧 Access Token 立即失效；
- 停用会撤销该用户在当前租户创建的 API Key，其他租户 Key 不受影响；
- 移除成员会撤销其当前租户 API Key，但不会全局撤销 Refresh Token；
- 被移除租户的 JWT 请求由 TenantContextFilter 返回 403，其他租户会话保持有效；
- 重新启用/重新加入不恢复已撤销的 API Key。

### Dashboard（Phase 6）

```text
GET /api/v1/dashboard/stats
```

- 当前租户 KB/文档/可检索/处理中/失败/会话/chunk 计数；
- 7 天用量趋势；
- 最近知识库/文档/会话；
- 当前 LLM/Rerank 模型；
- 所有统计按 TenantContext 过滤。

### 注册扩展（Phase 6）

`POST /auth/register` 新增可选：

```json
{
  "companyName": "星辰智能科技有限公司",
  "displayName": "林晨"
}
```

分别写入 `sys_tenant.name`、`sys_user.display_name`，不新增数据库列。

### GET `/api/v1/system/health`

权限：公开（Phase 2 后建议仅内网/监控访问）

校验 PostgreSQL、Redis、pgvector 与向量列维度：

```json
{
  "code": 200,
  "message": "success",
  "data": {
    "status": "UP",
    "database": "UP",
    "redis": "UP",
    "vectorExtension": "0.8.7",
    "embeddingColumn": "vector(768)",
    "embeddingDimension": 768,
    "checkedAt": "2026-12-05T11:31:43+08:00"
  }
}
```

依赖不可用时返回 HTTP 503，`data.status=DOWN`。

### GET `/api/v1/system/info`

权限：公开（仅开发/内网建议开放）

```json
{
  "code": 200,
  "message": "success",
  "data": {
    "name": "knowflow-server",
    "version": "0.1.0-SNAPSHOT",
    "javaVersion": "21.0.13.1+2-LTS",
    "environment": "dev",
    "activeProfiles": ["dev"],
    "embeddingDimension": 768,
    "serverTime": "2026-12-05T11:31:43+08:00"
  }
}
```

### 运维端点

| 路径 | 说明 |
| --- | --- |
| `/actuator/health` | Spring Boot 健康检查 |
| `/v3/api-docs` | OpenAPI JSON |
| `/swagger-ui.html` | Swagger UI（prod 关闭） |

---

## 7. 后续阶段

Phase 7.1 已完成：API Key 认证/过期/联动撤销、租户 RAG 参数注入、
成员启停、OWNER/ADMIN 入口过滤。

Phase 7.2 已完成：部门管理 UI、成员部门分配、知识库部门 ACL 选择器。

后续规划：部门层级/重命名/删除、SSE 刷新重试、生产 CORS/HTTPS/审计/限流、
API Key 审计明细与 IP 白名单。

---

## 8. 权限矩阵

| 操作 | OWNER | ADMIN | KNOWLEDGE_MANAGER | MEMBER |
| --- | --- | --- | --- | --- |
| 查看工作空间/成员/部门 | ✅ | ✅ | ✅ | ✅ |
| 修改企业信息 | ✅ | ✅ | ❌ | ❌ |
| 创建部门 | ✅ | ✅ | ❌ | ❌ |
| 分配成员部门（Phase 7.2） | ✅ | ✅ | ❌ | ❌ |
| 邀请 KM/MEMBER | ✅ | ✅ | ❌ | ❌ |
| 邀请 ADMIN | ✅ | ❌ | ❌ | ❌ |
| 修改 KM/MEMBER 角色 | ✅ | ✅ | ❌ | ❌ |
| 修改 OWNER/ADMIN 角色 | ✅ | ❌ | ❌ | ❌ |
| 移除 KM/MEMBER | ✅ | ✅ | ❌ | ❌ |
| 移除 OWNER/ADMIN | OWNER 可移除其他 OWNER/ADMIN | ❌ | ❌ | ❌ |
| 创建/删除知识库（Phase 3） | ✅ | ✅ | 创建/编辑 | ❌ |
| 上传/重试文档（Phase 3） | ✅ | ✅ | ✅ | ❌ |
| 使用知识库问答（Phase 4） | 按 ACL | 按 ACL | 按 ACL | 按 ACL |
| 创建/修改 AI 应用（Phase 5） | ✅ | ✅ | ✅ | ❌ |
| 查看已发布 AI 应用（Phase 5） | ✅ | ✅ | ✅ | ✅ |
| 查看用量（Phase 5） | ✅ | ✅ | ✅ | ❌ |
| 查看 Dashboard（Phase 6） | ✅ | ✅ | ✅ | ✅ |
| 修改模型/通知（Phase 6） | ✅ | ✅ | ❌ | ❌ |
| API Key 管理（Phase 6） | ✅ | ✅ | ❌ | ❌ |
| 成员启停（Phase 7.1） | ✅ | ✅ | ❌ | ❌ |
| API Key 外部只读/问答（Phase 7.1） | Key scope | Key scope | Key scope | Key scope |

数据库的唯一最低约束：租户至少有一个 OWNER；不能移除/降级最后一个 OWNER（Phase 2 事务校验）。

---

## 9. 安全要求

- JWT 密钥 ≥ 256 bit，来自环境变量，不写入仓库。
- BCrypt cost 10–12；不记录密码、Token、API Key。
- 登录失败使用统一提示，避免邮箱枚举。
- Refresh Token 和邀请 Token 只存哈希；轮换/接受后旧值立即失效。
- 所有租户级查询使用 `TenantContext`；路径中的 tenantId 只用于一致性校验，不能作为授权依据。
- 外部 API Key 只显示掩码；完整值只在创建响应出现一次。
- 邀请 Token 只在 dev/test 的创建响应出现一次；生产必须通过邮件等安全渠道投递。
- 上传与解析失败信息不回显服务器绝对路径。
- Phase 5 SSE 必须设置超时、断开清理、并发限制。

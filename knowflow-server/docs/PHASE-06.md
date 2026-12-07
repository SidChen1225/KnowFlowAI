# Phase 6 实施报告：前后端真实联调与设置收尾

> 日期：2026-12-06  
> 状态：已完成，95 个后端测试通过，前端 type-check/build 通过，真实浏览器 E2E 通过  
> 前端默认模式：`VITE_USE_MOCK=false`

---

## 1. 交付能力

| 能力 | 状态 |
| --- | --- |
| 注册写入企业名称/管理员显示名 | ✅ |
| Settings 模型/通知/API Key 后端 | ✅ |
| Dashboard 聚合后端 | ✅ |
| Axios Refresh Token 单飞队列 | ✅ |
| Auth/Tenant/Member 真实 API | ✅ |
| Knowledge/Document 真实 API | ✅ |
| Chat SSE + 历史会话真实 API | ✅ |
| Application/Usage 真实 API | ✅ |
| Settings/Dashboard 页面真实数据 | ✅ |
| 浏览器 E2E（登录、10 个路由、聊天） | ✅ |

---

## 2. 后端新增

### Settings

```text
GET  /api/v1/settings/models
PUT  /api/v1/settings/models
GET  /api/v1/settings/api-keys
POST /api/v1/settings/api-keys
DELETE /api/v1/settings/api-keys/{id}
GET  /api/v1/settings/notifications
PUT  /api/v1/settings/notifications
```

- 模型/通知配置存储于 `tenant_setting` JSONB；
- API Key 使用 `tenant_api_key`，只存 SHA-256，完整 Key 仅创建响应返回一次；
- 模型/通知更新：OWNER/ADMIN；成员只读模型与通知；
- Chat 读取租户 `llmModel`/`rerankModel`（应用级配置优先）。

### Dashboard

```text
GET /api/v1/dashboard/stats
```

- KB/文档/可检索/处理中/失败/会话/chunk 计数；
- 7 天趋势；
- 最近 KB/文档/会话；
- 当前 LLM/Rerank 模型。

### 注册

```json
{
  "username": "lin_chen",
  "email": "lin.chen@company.com",
  "password": "...",
  "companyName": "星辰智能科技有限公司",
  "displayName": "林晨"
}
```

`companyName` 写入 `sys_tenant.name`，`displayName` 写入 `sys_user.display_name`；不新增数据库列。

---

## 3. 前端适配

新增 `src/api/adapters.ts`，负责后端 DTO → 页面模型：

- `AuthResultVO` → `AuthSession`
- `WorkspaceVO` → `Tenant`
- `UserInfoVO/MeVO` → `User`
- `MemberVO` → `TenantMember`
- `KnowledgeBaseVO` → `KnowledgeBase`
- `DocumentVO/DocumentStatusVO` → `DocumentFile`
- `ConversationVO/DetailVO` → `Conversation`
- `ApplicationVO` → `AiApplication`
- `UsageStatsVO` → `UsageStats`
- `ModelSettingsVO/ApiKeyVO` → 前端设置类型
- `DashboardStatsVO` → `DashboardStats`

真实接口路径已切换：

```text
/tenants
/tenants/switch
/tenants/members
/knowledge-bases
/knowledge-bases/{id}/documents
/documents/{id}
/chat/...
/applications
/usage/stats
/settings/*
/dashboard/stats
```

### Refresh 单飞

- 401 且非登录/注册/刷新请求 → 进入单飞刷新；
- 只发起一个 `/auth/refresh`；
- 成功后重放原请求；
- 刷新失败清空会话并触发 `knowflow:unauthorized`；
- 修复响应拦截器重复 `.data` 导致真实接口返回 `undefined` 的问题。

---

## 4. 真实浏览器 E2E

使用 headless Chrome + CDP，连接：
- Spring Boot `http://localhost:8080/api/v1`
- Vite `http://localhost:5173`
- 真实 PostgreSQL/Redis/pgvector

种子数据：

```text
kbId=5, documentId=5, applicationId=2
```

结果：

```text
LOGIN /dashboard，token 写入 localStorage，租户 18
/dashboard     ✅ 真实 KB=1、文档=1、chunk=1
/knowledge     ✅ 真实知识库
/documents     ✅ 7 阶段完成
/chat          ✅ 真实 SSE 回答 + 1 处引用
/applications  ✅ 已发布应用
/usage         ✅ CHAT/EMBEDDING/RERANK 统计
/members       ✅ 真实成员
/settings/models        ✅
/settings/apikeys       ✅
/settings/notifications ✅
BAD_RESPONSES []
JS_ERRORS []
```

聊天验证：

```text
POST /chat/stream -> 200
问题：退款政策是什么？
回答：根据知识库资料，Refund policy... [1]
引用：refund-policy.txt
```

截图：

```text
knowflow-server/docs/screenshots/phase6-dashboard.png
knowflow-server/docs/screenshots/phase6-chat.png
```

---

## 5. 测试与构建

后端：

```text
mvn test
Tests run: 95, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS

mvn package
BUILD SUCCESS
```

前端：

```text
pnpm type-check
✔ vue-tsc --noEmit

pnpm build
✔ built in 7.48s
```

OpenAPI 已覆盖 39 个路径。

---

## 6. 新增/修改文件

后端新增：

```text
com/knowflow/settings/...
com/knowflow/dashboard/...

src/test/java/com/knowflow/settings/SettingsIntegrationTest.java

docs/PHASE-06-DESIGN.md
docs/PHASE-06.md
docs/postman/KnowFlow-AI-Phase6.postman_collection.json
```

前端新增/修改：

```text
src/api/adapters.ts
src/api/request.ts
src/api/modules/auth.ts
src/api/modules/tenant.ts
src/api/modules/member.ts
src/api/modules/knowledge.ts
src/api/modules/document.ts
src/api/modules/chat.ts
src/api/modules/application.ts
src/api/modules/usage.ts
src/api/modules/settings.ts
src/api/modules/dashboard.ts
src/stores/auth.ts
src/types/index.ts
src/components/knowledge/KnowledgeFormDialog.vue
.env.development
.env.example
```

---

## 7. 已知边界

1. 前端 OWNER 映射为 ADMIN；后端仍保留 OWNER 权限，API Key/设置写操作由 OWNER/ADMIN 授权。
2. API Key 目前是“创建/吊销/掩码展示”的元数据能力，尚未接入 API Key 认证过滤器；生产接入需 Phase 7 增加 `ApiKeyAuthenticationFilter`。（Phase 7.1 已完成）
3. Settings 的 `topK/chunkSize/chunkOverlap` 已存储并回显，但 Chat 检索 topK 仍使用部署配置；后续需将租户 RAG 参数注入检索器。（Phase 7.1 已完成）
4. 模型 Provider 的 Base URL/Key 仍由环境变量控制；Settings 只切换租户模型名，不保存供应商密钥。
5. 成员启停接口尚未实现，前端真实模式点击启停会提示暂不支持。（Phase 7.1 已完成）
6. 部门级知识库 UI 暂无部门选择器，当前真实创建会提交空部门列表；部门 ACL 需后续补 UI。
7. Dashboard 的“AI 问答次数”统计 CHAT 记录，文档 Embedding 不计入问答次数。
8. Mock 模式仍保留，可离线演示；生产构建默认关闭。

---

## 8. 下一步

Phase 7 建议：

- API Key 认证过滤器与外部接入；
- 租户 RAG 参数（topK/chunk）真正注入检索与切片；
- 部门选择器与部门 ACL UI；
- 成员启停；
- 刷新 Token 的 SSE 重试；
- 生产 CORS/HTTPS/审计/限流；
- 最终部署与回归。

# Phase 6 设计：前后端真实联调与设置收尾

> 状态：已确认并实现（详见 `PHASE-06.md`）  
> 依赖：Phase 5 已完成（93 个测试）  
> 目标：前端从 Mock 切换到真实 API；补齐设置与 Dashboard 后端接口；端到端验证  
> 不包含：OAuth、邮件服务、计费

---

## 1. 范围

### 后端补充

- 注册支持可选 `companyName` / `displayName`（现有 `tenant.name`、`user.display_name`）；
- Settings：
  - `GET/PUT /settings/models`
  - `GET/POST/DELETE /settings/api-keys`
  - `GET/PUT /settings/notifications`
- Dashboard：
  - `GET /dashboard/stats`
- 与前端现有页面字段对齐的 VO。

### 前端

- Axios Refresh Token 单飞队列；
- Auth/Tenant/Member/Knowledge/Document/Chat/Application/Usage/Settings/Dashboard 真实 API 适配；
- `VITE_USE_MOCK=false` 时全部走真实接口；
- UI 类型保持，新增 `api/adapters` 做后端 DTO → 页面模型映射；
- 登录、注册、切换租户、知识库、上传、聊天 SSE、应用、用量、设置、Dashboard E2E。

### 不实现

- 第三方 OAuth / SSO；
- 邮件邀请投递；
- 计费；
- 页面视觉重做。

---

## 2. 后端补充设计

### 2.1 注册扩展

```json
{
  "username": "lin_chen",
  "email": "lin.chen@company.com",
  "password": "...",
  "companyName": "星辰智能科技有限公司",
  "displayName": "林晨"
}
```

- `companyName` 可空，空则沿用当前默认 `<username> 的工作空间`；
- `displayName` 可空，空则用 username；
- 不新增数据库字段。

### 2.2 Settings

`tenant_setting` JSONB 存储：

```text
models       -> {llmModel,llmEndpoint,llmTemperature,llmMaxTokens,rerankEnabled,rerankModel,rerankScoreThreshold,topK,chunkSize,chunkOverlap}
notifications -> {pipelineFailure,securityAlert,weeklyDigest,productUpdate}
```

- 模型选项由后端配置生成只读列表；
- 不返回任何 API Key；
- `PUT` 只允许 ADMIN/OWNER；
- `GET` 成员可读；
- API Keys 使用 `tenant_api_key`：
  - `kf_` + 32 bytes 随机；
  - SHA-256 入库；
  - 只在创建响应返回一次完整值；
  - 列表只返回 prefix/masked；
  - 删除置 revoked_at。

### 2.3 Dashboard

`GET /dashboard/stats` 聚合：

- 知识库数/文档数/可检索文档数/处理中/失败；
- 会话数、消息数；
- chunk 总数；
- 当前 LLM/Rerank 配置；
- 7 天使用趋势；
- 最近知识库/文档/会话。

全部按 TenantContext 过滤；不做跨租户缓存。

---

## 3. 前端适配

### 3.1 Refresh 单飞

- 401 且非刷新请求 → 进入刷新队列；
- 只允许一个 `/auth/refresh`；
- 成功后重放队列；
- 失败清空会话并跳登录；
- 刷新请求本身 401 不递归；
- 网络错误/超时按失败关闭，不无限重试。

### 3.2 Auth

- `authApi.login` 发送 `{account,email?}` → 后端 `{account,password}`；
- `register` 发送 `{username,email,password,companyName,displayName}`；
- 适配 `AuthResultVO` → `AuthSession`：
  - `userInfo` → `User`
  - `workspaces` → `Tenant[]`
  - 首个 workspace 为当前租户
  - `OWNER` 在 UI 映射为 `ADMIN`（Phase 6 不扩展前端角色枚举；后端仍保留 OWNER 权限）
- `/auth/me` 返回当前 workspace/role/permissions；
- 切换租户调用 `/tenants/switch`，更新 storage 的 tenantId。

### 3.3 Member / Invitation

- `GET /tenants/members` → `TenantMember[]`；
- `PUT /tenants/members/{id}/role` 使用 `{role}`；
- `DELETE` 移除；
- 邀请创建使用 `{email,role}`，前端 `InviteMemberDialog` 的姓名/部门字段不提交（后端邀请只按邮箱）；
- 邀请列表/取消可选接入。

### 3.4 Knowledge / Document

- 路径改为 `/knowledge-bases`；
- 适配 `KnowledgeBaseVO` → `KnowledgeBase`：
  - `visibility` → `permission`
  - `status` → `READY/BUILDING`
  - 缺失字段给稳定默认值
- 文档：
  - 上传 `POST /knowledge-bases/{kbId}/documents`；
  - 列表 `GET /knowledge-bases/{kbId}/documents`；
  - 状态轮询 `/documents/{id}/status`；
  - 后端 stage → 前端 7 阶段；
  - 失败信息映射；
  - 删除/重试。

### 3.5 Chat

- 路径已匹配；
- 适配 ConversationVO/MessageVO/Citations；
- SSE `meta/token/citations/done/error` 已匹配；
- `applicationId` 可选；
- 历史消息 citations 使用 chat_source 快照。

### 3.6 Applications / Usage

- `ApplicationVO` → `AiApplication`：
  - boundKbIds/Names
  - llm/rerank
  - calls/monthlyCalls 暂为 0（后端无统计字段）
- Usage：
  - `UsageStatsVO` 已接近前端结构；
  - `kbRanking` 空数组；
  - KPI/trend/model/member 直接映射。

### 3.7 Settings / Dashboard

- Settings 三个 tab 接真实接口；
- Dashboard 接 `/dashboard/stats`；
- 租户信息继续使用 Tenant API；
- 安全/账单 tab 保持静态说明。

---

## 4. 页面兼容策略

- 不改变现有页面组件结构；
- API 层负责补齐/转换字段；
- 缺失字段使用 `'' / 0 / [] / false`，避免 undefined；
- 对真实模式显示“真实 API”标识，Mock 模式仍可离线演示；
- 真实模式错误使用统一 `ApiError` 提示。

---

## 5. E2E 验证

1. 注册企业 → 自动登录 → Dashboard；
2. 切换租户；
3. 创建知识库；
4. 上传 TXT → 轮询七阶段 → 文档可检索；
5. Chat 提问 → SSE token/citations/done；
6. 创建/发布 AI 应用 → 绑定应用聊天；
7. 用量页显示 CHAT/EMBEDDING/RERANK；
8. 设置页保存模型、创建/吊销 API Key；
9. 成员列表/邀请；
10. 退出后旧 Token 401。

---

## 6. 测试

- 后端：Settings/Dashboard 集成测试；
- 前端：`pnpm type-check` + `pnpm build`；
- 实际 E2E：dev server + backend + PostgreSQL/Redis；
- 回归：Phase 2–5 93 个测试保持通过。

---

## 7. 分阶段实施

| 阶段 | 内容 |
| --- | --- |
| 1 | 注册扩展 + Settings 后端 |
| 2 | Dashboard 后端 |
| 3 | 前端 Request/Refresh/Auth 适配 |
| 4 | 知识库/文档/成员/邀请适配 |
| 5 | Chat/应用/用量适配 |
| 6 | Settings/Dashboard 页面 |
| 7 | E2E、构建、文档、Postman |

---

## 8. 已确认决策

1. 本期补齐 Settings 与 Dashboard 后端；
2. 前端一次切换全部已实现模块；
3. OWNER 在 UI 映射为 ADMIN，后端保留 OWNER 权限；
4. 注册接口新增可选 `companyName/displayName`。

实现结果见 `PHASE-06.md`。

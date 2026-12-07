# KnowFlow AI · 企业级智能知识库 SaaS 前端

基于 Vue 3 + TypeScript + Vite + Element Plus 重构的企业级 AI 知识库工作台。
原型中的视觉语言、信息架构、多租户与 7 阶段文档流水线交互被保留，同时将页面拆分为可维护的组件、路由、Pinia Store 与可切换 Mock/真实后端的 API 层。

> 后端 Phase 7.1 已提供认证、租户、成员启停、知识库、文档、RAG、应用、用量、设置、Dashboard 与 API Key 外部认证。
> 前端默认走真实后端；Mock 仍保留用于离线演示，切换 `VITE_USE_MOCK=true` 即可。

---

## 1. 功能概览

| 模块 | 能力 |
| --- | --- |
| 认证 | 登录、租户注册、退出、Token 持久化、路由守卫、表单校验 |
| 多租户 | 租户切换、租户上下文展示、租户级数据隔离提示 |
| 工作台 | KPI、14 日问答趋势（ECharts）、知识库概览、流水线状态、最近文档/会话、快捷入口 |
| 知识库 | 列表检索/排序、创建、编辑、删除、Embedding 维度锁定、重建索引入口、详情页 |
| 文档管理 | PDF/DOCX/DOC/TXT 多文件上传、拖拽上传、7 阶段流水线轮询、失败诊断、断点重试、删除 |
| AI 问答 | 会话列表/新建/删除/清空、多知识库范围选择、SSE 流式输出、停止生成、RAG 链路轨迹、引用来源、Prompt 检查器、Mock 明确标识 |
| AI 应用 | 创建/编辑/删除、LLM 与 Rerank 独立编排、发布/草稿、关联知识库、跳转测试 |
| 使用量 | 时间范围切换、调用/Token/成本 KPI、趋势图与模型分布图（ECharts）、成员/知识库排行、配额卡片 |
| 成员与权限 | 成员列表、邀请、角色修改、启用/禁用、移除、四级 RBAC（OWNER/ADMIN/KM/MEMBER）说明、前端角色视角模拟 |
| 系统设置 | LLM / Rerank / Embedding 模型注册表、切片参数、API Keys（掩码/一次性完整密钥）、租户信息、通知偏好、安全合规说明、版本规划 |
| 通用状态 | 加载骨架、空数据、错误重试、操作成功/失败反馈、删除二次确认、移动端侧边栏 |

所有页面均为独立 Vue 组件，未使用 iframe，也没有将原型 HTML 直接嵌入。

---

## 2. 技术栈

- Vue 3.5（Composition API + `<script setup lang="ts">`）
- TypeScript 5.7
- Vite 6
- Element Plus（表单、弹窗、抽屉、下拉、消息反馈）
- Vue Router 4
- Pinia 2
- Axios（拦截器、Token、统一异常、上传进度）
- ECharts 5
- SSE（真实后端使用 `fetch` 流式解析；Mock 模式模拟相同事件协议）
- Lucide Vue Next

---

## 3. 启动

要求 Node.js **20.19+**（推荐 22 LTS）与 pnpm 9+。

```bash
cd knowflow-web

# 安装依赖（pnpm-workspace.yaml 已声明 esbuild / vue-demi 的构建许可）
pnpm install

# 开发模式
pnpm dev
# http://localhost:5173
```

### 真实后端

启动 Spring Boot、PostgreSQL/Redis 后：

```bash
cd knowflow-web
pnpm dev
```

登录/注册页使用真实后端账号；注册会写入企业名称与管理员显示名。
默认真实模式见 `.env.development` 的 `VITE_USE_MOCK=false`。

### Mock 演示账号（仅 `VITE_USE_MOCK=true`）

| 邮箱 | 密码 | 说明 |
| --- | --- | --- |
| `lin.chen@starlight-tech.cn` | `Knowflow2026` | 星辰智能科技有限公司 · Admin |
| `mingyuan.gu@yunfan-data.com` | `Knowflow2026` | 云帆数科企业服务集团 · Admin |

注册页可创建新的租户与管理员账号。Mock 账号校验较弱（密码不少于 6 位即可），仅用于演示，不能用于生产。

### 质量检查

```bash
pnpm type-check   # vue-tsc --noEmit
pnpm build        # 类型检查 + 生产构建
pnpm preview      # 预览 dist
```

---

## 4. Mock / 真实后端切换

统一配置位于 `.env.development` / `.env.production`：

```dotenv
VITE_API_BASE_URL=http://localhost:8080/api/v1
VITE_USE_MOCK=false
VITE_MOCK_DELAY=420
```

- `VITE_USE_MOCK=false`：调用 `src/api/request.ts` 与真实后端；默认模式。
- `VITE_USE_MOCK=true`：调用 `src/api/mock/*`，不请求网络，用于离线演示。
- 真实模式已覆盖认证、租户、成员、知识库、文档、Chat SSE、应用、用量、设置与 Dashboard。
- Axios 401 使用 Refresh Token 单飞刷新，刷新失败清空会话并跳转登录。
- 开发/生产分别读取对应 `.env` 文件；也可以复制 `.env.example` 到 `.env.local` 覆盖。
- 不要在生产环境保留 Mock 模式与演示账号提示。

Mock 数据会持久化到浏览器 `localStorage` 的 `knowflow_mock_db_v1`，刷新后保留 CRUD 结果。
需要恢复初始数据时，在 DevTools 执行：

```js
localStorage.removeItem('knowflow_mock_db_v1')
location.reload()
```

---

## 5. 目录结构

```text
knowflow-web/
├── public/
│   └── favicon.svg
├── src/
│   ├── api/
│   │   ├── mock/               # Mock 数据库、上下文、服务实现
│   │   ├── modules/            # auth/tenant/knowledge/document/chat/application/member/usage/settings/dashboard
│   │   ├── errors.ts
│   │   ├── index.ts
│   │   └── request.ts          # Axios 实例、Token、租户头、异常统一处理、上传
│   ├── assets/styles/          # 设计系统、Element Plus 覆盖、响应式布局
│   ├── components/
│   │   ├── application/        # AI 应用表单弹窗
│   │   ├── auth/               # 登录/注册品牌面板与布局
│   │   ├── base/               # PageHeader、PipelineBadge、空状态等
│   │   ├── chat/               # 引用来源卡片
│   │   ├── document/           # 上传弹窗、文档详情抽屉
│   │   ├── knowledge/          # 知识库表单弹窗
│   │   └── member/             # 邀请成员弹窗
│   ├── composables/useECharts.ts
│   ├── config/
│   ├── constants/
│   ├── layouts/                # AppLayout / AppSidebar / AppHeader
│   ├── router/
│   ├── stores/                 # auth / app
│   ├── types/
│   ├── utils/
│   ├── views/
│   │   ├── auth/
│   │   ├── dashboard/
│   │   ├── knowledge/
│   │   ├── document/
│   │   ├── chat/
│   │   ├── application/
│   │   ├── usage/
│   │   ├── member/
│   │   ├── settings/
│   │   └── NotFoundView.vue
│   ├── App.vue
│   ├── env.d.ts
│   └── main.ts
├── .env.development
├── .env.example
├── .env.production
├── package.json
├── pnpm-workspace.yaml
├── tsconfig.json
├── vite.config.ts
└── README.md
```

---

## 6. 路由

| 路径 | 页面 |
| --- | --- |
| `/login` | 登录 |
| `/register` | 初始化企业租户 |
| `/dashboard` | 工作台 |
| `/knowledge` | 知识库列表 |
| `/knowledge/:id` | 知识库详情 |
| `/documents` | 文档管理 |
| `/chat/:conversationId?` | AI 智能问答 |
| `/applications` | AI 应用管理 |
| `/usage` | 使用量统计 |
| `/members` | 成员与权限 |
| `/settings/:section?` | 系统设置（`models` / `apikeys` / `enterprise` / `notifications` / `security` / `billing`） |

路由守卫在 `src/router/index.ts`：未登录访问受保护路由会跳转登录并携带 `redirect`；已登录访问登录/注册页会回到 Dashboard。

---

## 7. 后端接口约定

前端约定的基础地址为 `http://localhost:8080/api`。
各模块位于 `src/api/modules/`，切换真实后端时**页面组件无需修改**，仅需保证以下路径与结构一致；如 Spring Boot 路径不同，只调整对应 module 文件即可。

### 7.1 统一响应体

```json
{
  "code": 0,
  "message": "success",
  "data": {},
  "requestId": "optional"
}
```

`src/api/request.ts` 会自动解包 `data`，兼容 `code = 0` 或 `200`；非成功状态抛出 `ApiError`，页面通过 `getErrorMessage(error)` 展示。
认证头：`Authorization: Bearer <token>`；同时携带 `X-Tenant-Id` 作为上下文提示。

> **安全边界：** `X-Tenant-Id` 仅用于切换提示。Spring Boot 必须从已验签 JWT 中解析 `tenant_id`、`user_id`、角色，并校验用户是否属于该租户，绝不能信任前端传入的租户或角色。

### 7.2 接口清单

| 模块 | 方法与路径 | 说明 |
| --- | --- | --- |
| auth | `POST /auth/login` | 登录，返回 `AuthSession` |
|  | `POST /auth/register` | 创建租户与管理员 |
|  | `POST /auth/logout` | 退出 |
|  | `GET /auth/me` | 当前用户 |
| tenant | `GET /tenant/list` | 当前用户可访问租户 |
|  | `GET /tenant/current` | 当前租户 |
|  | `POST /tenant/switch` | 请求体 `{ tenantId }`；建议返回新 Token/租户上下文 |
|  | `PUT /tenant/current` | 更新租户基础信息 |
| knowledge | `GET /knowledge` | 查询参数 `keyword/sortBy/page/pageSize` |
|  | `GET/POST /knowledge`、`GET/PUT/DELETE /knowledge/{id}` | CRUD |
|  | `POST /knowledge/{id}/reindex` | 重建向量索引 |
|  | `GET /knowledge/embedding-models` | Embedding 模型注册表 |
| document | `GET /documents` | 查询 `keyword/kbId/stageState/type` |
|  | `GET /documents/{id}`、`DELETE /documents/{id}` | 详情/删除 |
|  | `POST /documents/upload` | `multipart/form-data`：`file`、`kbId`、`simulateFailure` |
|  | `POST /documents/{id}/retry` | 从失败步骤断点重试 |
|  | `GET /documents/{id}/status` | 轮询解析状态 |
| chat | `GET/POST /chat/conversations` | 会话列表/新建 |
|  | `GET/DELETE /chat/conversations/{id}` | 会话详情/删除 |
|  | `DELETE /chat/conversations/{id}/messages` | 清空消息 |
|  | `GET /chat/suggestions` | 推荐问题 |
|  | `POST /chat/stream` | SSE 流式问答 |
| application | `GET/POST /applications`、`PUT/DELETE /applications/{id}` | 应用 CRUD |
|  | `PATCH /applications/{id}/publish` | 发布/草稿切换 |
| member | `GET /members`、`GET /roles` | 成员与角色 |
|  | `POST /members/invite` | 邀请 |
|  | `PATCH /members/{id}/role`、`PATCH /members/{id}/status`、`DELETE /members/{id}` | 角色/状态/移除 |
| usage | `GET /usage/stats?range=7d\|30d\|month\|quarter` | Token 与调用统计 |
| settings | `GET/PUT /settings/models` | 模型与检索参数 |
|  | `GET/POST /settings/api-keys`、`DELETE /settings/api-keys/{id}` | 平台 API Key（`Bearer kf_...`，数据面只读/问答） |
|  | `GET/PUT /settings/notifications` | 通知偏好 |
| dashboard | `GET /dashboard/stats` | 工作台聚合数据 |

### 7.3 SSE 事件协议

请求：

```http
POST /api/chat/stream
Authorization: Bearer <token>
Content-Type: application/json
Accept: text/event-stream
```

```json
{
  "conversationId": "conv-1",
  "question": "公司的产品质量异常处理流程是什么？",
  "kbIds": ["kb-1", "kb-2"],
  "rerankEnabled": true
}
```

响应示例：

```text
event: meta
data: {"conversationId":"conv-1","messageId":"m-2","pipelineTrace":{...}}

event: token
data: {"content":"根据知识库中的"}

event: citations
data: [{"index":1,"docName":"《产品质量异常管理规范》","page":"第 8 页",...}]

event: done
data: {"messageId":"m-2","isMock":false}
```

`src/api/modules/chat.ts` 同时兼容“事件名在 `event:` 中”与“事件类型放在 JSON `type` 字段中”两种写法。异常时发送：

```text
event: error
data: {"code":"CHAT_STREAM_ERROR","message":"..."}
```

SSE 接口不返回普通 JSON envelope，必须使用 `text/event-stream`。

---

## 8. Mock 设计

- **租户隔离**：Mock 服务会基于 `getMockContext()` 的 `tenantId`/`roleCode` 过滤知识库、文档、会话、应用、成员。
- **角色过滤**：OWNER、ADMIN、KNOWLEDGE_MANAGER、MEMBER 独立展示；切换为普通成员后，`ADMIN` 权限知识库不会返回，也不会进入检索范围。
- **7 阶段流水线**：上传后后台定时推进阶段；失败可断点重试；文档列表在存在 running 文档时自动轮询状态。
- **SSE**：模拟 `meta → token → citations → done`，逐字输出；所有回答会明确标记 `Mock 模拟回答`。
- **持久化**：Mock 数据库写入 `localStorage`；完整 API Secret 不会持久化，只在创建响应中返回一次。
- **不伪造真实模型**：Mock 内容来自种子知识库与模板组合，界面上明确标识，不宣称是真实 LLM 输出。

---

## 9. 分阶段交付说明

### 第一阶段：工程基础 + 认证 + 工作台

- Vite/Vue3/TS 工程、Element Plus、Router、Pinia、Axios、ECharts、Lucide。
- 设计系统与响应式主布局、侧边栏、顶部导航、租户切换、通知、用户菜单。
- 登录、注册、Dashboard KPI/趋势图/流水线概览。
- API 基础层、Mock/真实后端切换、Token 拦截与异常处理。
- 路由守卫与认证 Store。

### 第二阶段：知识库 + 文档 + AI 问答

- 知识库列表/详情/CRUD、Embedding 维度锁定、ACL 提示。
- 文档列表、多文件拖拽上传、格式/大小校验、7 阶段状态轮询、失败详情、断点重试、删除。
- Chat 会话 CRUD、SSE 流式输出、停止生成、引用来源、RAG 轨迹、Prompt 检查器、知识库范围选择。
- 移动端适配、加载/空数据/错误状态补全。

### 第三阶段：AI 应用 + 统计 + 成员权限 + 系统设置

- AI 应用 CRUD、LLM/Rerank 编排、发布状态。
- ECharts 趋势/模型分布、KPI、成员与知识库排行、配额卡片。
- 成员邀请/角色/状态/移除、角色视角模拟、RBAC 架构说明。
- 模型配置、API Keys、租户信息、通知偏好、安全合规、版本规划。

---

## 10. 安全与生产注意事项

1. **前端不保存 AI API Key**：模型密钥由后端 KMS/密钥服务托管；前端只展示网关地址和平台 API Key 的掩码。
2. **平台 API Key 只在创建时返回一次完整值**，之后仅展示 `maskedSecret`。
3. **JWT 与租户隔离**：前端展示的逻辑不是安全边界，后端必须对每次请求重新鉴权并强制注入 `tenant_id`。
4. **角色模拟**：成员页的“切换角色视角”只用于 UI 演示，不产生真实权限。
5. **生产部署**：保持 `VITE_USE_MOCK=false`，删除/替换演示账号提示，给后端配置 CORS 与 HTTPS，并补充审计日志、CSRF/CSP 策略。
6. **上传安全**：前端仅做第一层格式/大小校验，后端仍需校验 MIME、文件头、病毒扫描、对象存储路径与租户配额。
7. **Prompt 注入与越权**：RAG 上下文需由后端按 ACL 组装，不能信任前端传入的 `kbIds`；服务端要再次校验可访问知识库。
8. **SSE 断线**：当前前端支持 `AbortController` 停止生成；生产环境建议增加自动重连、Last-Event-ID 与限流。

---

## 11. 已验证

在 Chrome 1440×900 与 390×844 下完成冒烟测试：

- 登录 → 工作台 → 知识库 → 详情 → 文档 → 问答 → 应用 → 统计 → 成员 → 设置 → 404。
- 知识库创建/删除。
- 文档上传后自动轮询，第 1 → 7 阶段完成并变为可检索。
- 问答新会话 SSE 流式输出，生成 2 条引用来源。
- 成员邀请、API Key 生成、租户切换、角色切换。
- 注册新租户后刷新仍保持登录与租户上下文。
- `pnpm type-check` 通过。
- `pnpm build` 通过。
- 浏览器 Console 无运行时报错。

---

## 12. 与原型的关系

- 保留：深色品牌登录面板、蓝白企业 SaaS 配色、240px 侧边栏、60px 顶栏、7 阶段流水线语言、知识库/文档/QA/成员/设置的信息架构。
- 重构：Tailwind 原型 + 原生 DOM 渲染 → Vue 组件树；内联 `onclick` → Router/Store/API 模块；静态数组 → 类型化 Mock 服务；单 HTML → 可独立构建的前端工程。
- 未使用 iframe，也没有把原始 HTML 塞进组件。

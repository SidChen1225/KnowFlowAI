# KnowFlow AI — 系统架构与运行说明

> 当前代码基线：Phase 8 RabbitMQ 文档任务集成 / 138 个后端测试通过  
> 本文只描述当前工作区实际实现的功能；未实现能力明确列在“已知限制”。

---

## 1. 项目简介

KnowFlow AI 是一个多租户企业知识库与 RAG 问答平台：

- 用户注册后拥有独立租户；
- 租户内支持成员、角色、部门；
- 知识库支持全员、部门、管理员可见；
- 文档上传后异步解析、切片、Embedding、pgvector 入库；
- Chat 基于可访问知识库做向量/词法检索、Rerank、Prompt 组装和流式回答；
- 支持 JWT 用户认证和租户 API Key 外部接入；
- 所有业务数据强制带 `tenant_id`，跨租户不可见。

---

## 2. 技术栈

| 层 | 技术 |
| --- | --- |
| 后端 | Java 21、Spring Boot 3.5.16、Spring Framework 6.2.19 |
| 安全 | Spring Security、JJWT 0.13.0、JWT + Refresh Token |
| 数据 | MyBatis-Plus 3.5.19、Flyway 11.7.2 |
| 数据库 | PostgreSQL 17.12、pgvector 0.8.7、pg_trgm |
| 缓存 | Redis 7.4.12 |
| 消息 | RabbitMQ 4.1（Management） |
| 文档 | PDFBox 3.0.5、Apache POI 5.4.1 |
| API | SpringDoc OpenAPI 2.10.1 |
| 前端 | Vue 3、TypeScript、Vite 6、Element Plus、ECharts |
| 测试 | JUnit 5、Spring Boot Test、MockMvc、真实 PostgreSQL |

未使用 Spring AI、Kafka 或外部工作流引擎。RabbitMQ 只负责文档任务消息传递，
PostgreSQL `document_task` 仍是任务状态权威来源。

---

## 3. 系统架构

```mermaid
flowchart LR
    Browser[Vue 3 SPA] -->|Axios / fetch SSE| API[Spring Boot /api/v1]
    API --> SEC[Security Filters]
    SEC --> JWT[JWT Filter]
    SEC --> TENANT[TenantContextFilter]
    SEC --> KEY[API Key Filter]
    JWT --> CTRL[Controllers]
    TENANT --> CTRL
    KEY --> CTRL
    CTRL --> SVC[Services]
    SVC --> MAP[MyBatis Mappers]
    MAP --> PG[(PostgreSQL 17 + pgvector)]
    SVC --> REDIS[(Redis)]
    SVC --> STORE[Local Storage]
    SVC --> MQ[(RabbitMQ)]
    MQ --> CONSUMER[DocumentTaskConsumer]
    CONSUMER --> PIPELINE[DocumentPipelineService]
    PIPELINE --> SVC
    SVC --> PROVIDER[Chat / Embedding / Rerank Providers]
    PROVIDER --> LOCAL[Local providers]
    PROVIDER --> OPENAI[OpenAI-compatible HTTP]
```

请求链：

```text
Controller -> Service -> Mapper -> PostgreSQL
                      -> Provider（本地/兼容 HTTP）
Dispatcher -> RabbitMQ -> DocumentTaskConsumer -> DocumentPipelineService
           -> Parser -> Chunker -> Embedding -> pgvector
database 模式：DocumentTaskWorker -> DocumentPipelineService（降级保留）
```

---

## 4. 模块目录

```text
knowflow-server/
├── common/       # 统一响应、异常、安全、配置、存储
├── auth/         # 注册、登录、Access/Refresh Token
├── user/         # 用户
├── tenant/       # 租户、成员、部门、邀请、角色
├── member/       # 成员管理、部门分配
├── knowledge/    # 知识库、部门 ACL
├── document/     # 上传、解析、切片、任务、Worker
├── chat/         # 会话、消息、引用、SSE、RAG
├── rerank/       # 本地/HTTP Rerank
├── embedding/    # 本地/HTTP Embedding
├── application/  # AI 应用
├── usage/        # 用量记录与统计
├── settings/     # 模型/API Key/通知配置
├── dashboard/    # Dashboard 聚合
├── storage/      # 本地文件存储
└── system/       # 健康检查与系统信息
```

前端：

```text
knowflow-web/src/
├── api/          # Axios、Refresh 单飞、SSE、Mock
├── components/   # 通用/业务组件
├── views/        # Dashboard、Knowledge、Document、Chat、Settings 等
├── stores/       # auth 等 Pinia Store
├── router/       # 路由与守卫
├── types/        # DTO/页面模型
└── utils/        # storage 等
```

---

## 5. 多租户模型

- 租户：`sys_tenant`
- 成员关系：`sys_tenant_member`，包含 `tenant_id`、`user_id`、`role`、`department_id`
- 租户业务表：`tenant_id NOT NULL`
- 请求租户来源：
  - JWT 用户：`X-Tenant-Id` 仅作为候选，后端重新查询成员关系；
  - API Key：Key 所属租户，前端 Header 只能一致或拒绝；
- 前端提交的 `userId/tenantId/role` 不作为授权依据。

---

## 6. JWT 与 Refresh Token

### Access Token

```text
sub   = userId
sid   = refresh family id
jti   = token id
type  = ACCESS
iss/aud/iat/exp
```

不包含 tenant/role；每次请求重新加载用户状态和 active family，再通过 `TenantContextFilter` 加载成员角色。

### Refresh Token

- 48 字节 `SecureRandom`，只存 SHA-256；
- 轮换时旧 Token 标记 `ROTATED`，新 Token 同 family；
- 重放旧 Token 撤销整个 family；
- family root 行锁保证并发刷新只有一个赢家；
- Logout 撤销当前 family；
- 成员停用全局撤销该用户 Refresh Token（当前表无 tenant_id）。

---

## 7. API Key 与 Scope

```http
Authorization: Bearer kf_<opaque-token>
```

- 48 字节随机，SHA-256 入库；
- 完整 Key 只在创建响应返回一次；
- 支持 `expiresAt`、`revokedAt`、`lastUsedAt`、`callCount`；
- 创建时 scopes 必填；
- 允许 scope：
  - `chat:use`
  - `knowledge:read`
- `POST /chat/stream` 只要求 `chat:use`；
- 知识库/文档读取要求 `knowledge:read`；
- NULL/空白/未知 stored scope → 401；
- 合法但缺少当前接口 scope → 403；
- 创建者全局停用、租户成员移除/停用、租户停用 → 401；
- API Key 不继承 OWNER/ADMIN/部门权限，只能读取 ALL 知识库。

---

## 8. 文档处理流程

```text
上传
 -> 校验扩展名/MIME/大小
 -> 本地存储 + SHA-256
 -> document(PENDING)
 -> document_task(PENDING)
 -> Dispatcher 扫描 published_at IS NULL
 -> RabbitMQ（持久化消息）
 -> DocumentTaskConsumer
 -> 条件 claim（status + tenant + available_at）
 -> PARSE
 -> CHUNK（租户 chunkSize/chunkOverlap）
 -> EMBEDDING
 -> pgvector INDEX
 -> COMPLETED
 -> ACK
```

- 任务领取使用 `FOR UPDATE SKIP LOCKED` + 条件 UPDATE；
- `lock_version` 作为 fencing token；
- Publisher Confirm 成功后才写 `published_at`；
- 失败有 `attempts` 业务退避和 `publish_attempts` 投递退避；
- stale lock 可恢复，恢复后 `published_at=NULL`，Dispatcher 重投；
- 重试/重建先删除旧 chunk；
- `document_chunk` 有 `(document_id, chunk_index)` 唯一约束；
- 文档删除级联 chunk；
- `PROCESSING_TRANSPORT=database` 时保留原数据库 Worker，rabbit 模式禁用数据库 Worker。

---

## 9. RAG 与 SSE

```text
ChatController
 -> ChatStreamService.start
 -> KnowledgeAccessService.requireActor
 -> RagRetriever（tenant + ACL 可读 KB）
 -> pgvector / pg_trgm
 -> RerankService
 -> ChatPromptBuilder
 -> ChatProvider
 -> StreamingResponseBody
```

SSE：

```text
meta
citations
token...
done
error
```

`kbIds` 未传 = 全部可读知识库；`kbIds: []` = 400；指定不可读 KB = 403。

---

## 10. 部门 ACL 权限矩阵

| 角色 | ALL | DEPARTMENT | ADMIN |
| --- | --- | --- | --- |
| OWNER | 允许 | 允许 | 允许 |
| ADMIN | 允许 | 允许 | 允许 |
| KNOWLEDGE_MANAGER | 允许 | 仅本部门 | 拒绝 |
| MEMBER | 允许 | 仅本部门 | 拒绝 |
| API Key | 允许 | 拒绝 | 拒绝 |

写操作还叠加角色权限：`knowledge:manage`、`document:manage`、`application:manage` 等。

---

## 11. 本地环境要求

- JDK 21
- Maven 3.9+
- Docker Desktop / Docker Compose
- Node.js 20+ / pnpm
- Chrome（可选，浏览器 E2E）

---

## 12. 本地启动

```powershell
cd knowflow-server
Copy-Item .env.example .env
# 修改 JWT_SECRET 等本地值
docker compose up -d --wait
mvn spring-boot:run
```

```powershell
cd knowflow-web
pnpm install
pnpm dev
```

默认：

```text
Backend  http://localhost:8080
Frontend http://localhost:5173
Swagger  http://localhost:8080/swagger-ui.html
Health   http://localhost:8080/api/v1/system/health
```

---

## 13. 关键配置

后端环境变量见 `knowflow-server/.env.example` 与 `application.yml`：

```text
DB_URL / DB_USERNAME / DB_PASSWORD
REDIS_HOST / REDIS_PORT / REDIS_PASSWORD / REDIS_DATABASE
JWT_SECRET（Base64，>=32 bytes）
JWT_ACCESS_TTL / JWT_REFRESH_TTL
EMBEDDING_PROVIDER / EMBEDDING_BASE_URL / EMBEDDING_API_KEY / EMBEDDING_MODEL
CHAT_PROVIDER / CHAT_BASE_URL / CHAT_API_KEY / CHAT_MODEL
RERANK_PROVIDER / RERANK_BASE_URL / RERANK_API_KEY / RERANK_MODEL
RABBITMQ_HOST / RABBITMQ_PORT / RABBITMQ_USER / RABBITMQ_PASSWORD / RABBITMQ_VHOST
PROCESSING_TRANSPORT=database|rabbit
CORS_ALLOWED_ORIGINS
FILE_STORAGE_ROOT
INVITATION_EXPOSE_TOKEN（仅开发）
```

前端：

```dotenv
VITE_API_BASE_URL=http://localhost:8080/api/v1
VITE_USE_MOCK=false
```

生产环境必须：

- 使用真实 JWT Secret；
- 关闭 `INVITATION_EXPOSE_TOKEN`；
- 配置真实 CORS；
- 使用真实 HTTPS；
- 如接入真实模型，配置对应 API Key；
- 不要把模型 Key 写入前端。

---

## 14. 测试

```powershell
cd knowflow-server
mvn clean test
mvn -DskipTests package

cd ../knowflow-web
pnpm type-check
pnpm build
```

集成测试使用真实 PostgreSQL `knowflow_test`、`knowflow_migration_test`，
Rabbit 测试使用 `knowflow_rabbit_test` 和真实 `knowflow-rabbitmq` 容器。

---

## 15. 已知限制

明确未实现或未在本环境验证：

- 真实 OpenAI-compatible LLM/Embedding/Rerank 的端到端生产验证；
- 邮件发送、密码重置、邮箱验证、MFA、SSO；
- 计费/支付/套餐配额强制执行；
- API Key 审计明细、IP 白名单、Key 轮换；
- S3/对象存储、OCR、文档去重/版本；
- RabbitMQ 单节点，无 TLS/quorum queue/多节点高可用；
- 任务采用 at-least-once，允许重复消息（Consumer 条件领取去重）；
- Kafka 未引入；
- 前端正式组件单测；
- 生产级限流、WAF、审计日志、监控告警；
- 跨租户 Chat 指定 KB 当前返回 403（详情接口为 404），安全但不完全统一；
- Refresh Token 无 tenant_id，成员移除只依赖 TenantContext 的 403，不按租户撤销刷新令牌；
- API Key `chat:use` 的 Chat 内 RAG 可获取 ALL 知识库引用；
- 未实现文档下载接口。

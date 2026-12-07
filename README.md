# KnowFlow AI

企业级多租户 AI 知识库与 RAG 问答平台，包含 Vue 3 前端和 Spring Boot 后端。

> 当前代码基线：Phase 8 RabbitMQ 文档任务集成，后端 **138 tests** 通过。  
> 本文只描述已经实现的功能；未实现能力见“已知限制”。

---

## 1. 产品功能

- 多租户工作空间与切换；
- 注册、登录、JWT、Refresh Token 轮换；
- 成员管理、OWNER/ADMIN/KNOWLEDGE_MANAGER/MEMBER 角色；
- 部门管理、成员部门分配；
- 知识库 ALL / DEPARTMENT / ADMIN 可见性；
- PDF / DOCX / DOC / TXT 上传、解析、切片、Embedding、pgvector 入库；
- 七阶段文档处理流水线与失败重试；
- RAG 检索、Rerank、SSE 流式问答、引用来源；
- AI 应用创建、绑定知识库、发布；
- 用量记录与统计；
- Settings：模型、租户 LLM 参数、API Key、通知；
- Dashboard；
- API Key 外部认证、scopes、过期、吊销。

---

## 2. 技术栈

| 层 | 技术 |
| --- | --- |
| 后端 | Java 21、Spring Boot 3.5.16 |
| 安全 | Spring Security、JJWT 0.13.0 |
| 数据 | MyBatis-Plus 3.5.19、Flyway 11.7.2 |
| 数据库 | PostgreSQL 17.12、pgvector 0.8.7、pg_trgm |
| 缓存 | Redis 7.4.12 |
| 消息 | RabbitMQ 4.1（Management） |
| 文档 | PDFBox 3.0.5、Apache POI 5.4.1 |
| API | SpringDoc OpenAPI 2.10.1 |
| 前端 | Vue 3、TypeScript、Vite 6、Element Plus、ECharts |
| 测试 | JUnit 5、MockMvc、真实 PostgreSQL、真实 RabbitMQ |

未使用 Spring AI、Kafka。RabbitMQ 只承担文档任务消息传递，PostgreSQL 仍是任务状态权威来源。

---

## 3. 系统架构

```mermaid
flowchart LR
    WEB[Vue 3 SPA] --> API[Spring Boot /api/v1]
    API --> SEC[Security Filters]
    SEC --> SVC[Services]
    SVC --> MAP[MyBatis Mappers]
    MAP --> PG[(PostgreSQL + pgvector)]
    SVC --> REDIS[(Redis)]
    SVC --> FS[Local Storage]
    SVC --> MQ[(RabbitMQ)]
    MQ --> CONSUMER[DocumentTaskConsumer]
    CONSUMER --> SVC
    SVC --> LLM[Chat / Embedding / Rerank Providers]
```

详细说明：

- [系统架构与运行说明](knowflow-server/docs/ARCHITECTURE.md)
- [数据库设计](knowflow-server/docs/DATABASE-DESIGN.md)
- [API 约定](knowflow-server/docs/API-CONVENTIONS.md)

---

## 4. 模块目录

```text
knowflow-server/src/main/java/com/knowflow/
├── common/       # 响应、异常、安全、配置、存储
├── auth/         # 认证与 Refresh Token
├── tenant/       # 租户、成员、部门、邀请、角色
├── member/       # 成员管理
├── knowledge/    # 知识库与部门 ACL
├── document/     # 上传、解析、切片、任务、Worker
├── chat/         # 会话、RAG、SSE、引用
├── rerank/       # Rerank
├── embedding/    # Embedding
├── application/  # AI 应用
├── usage/        # 用量
├── settings/     # 模型/API Key/通知
└── dashboard/    # Dashboard

knowflow-web/src/
├── api/          # Axios、Refresh 单飞、SSE、Mock
├── views/        # 页面
├── components/   # 组件
├── stores/       # Pinia
├── router/       # 路由
└── types/        # 类型
```

---

## 5. 安全与租户模型

- 所有租户业务表带 `tenant_id`；
- JWT 不携带可信 tenant/role，服务端每次重新加载成员关系；
- `X-Tenant-Id` 只是候选，必须与服务端成员关系匹配；
- API Key 的租户来自 Key 元数据，不信任前端 Header；
- 密码 BCrypt；
- Access Token 短时有效，Refresh Token 轮换 + 重放检测 + family 撤销；
- API Key 只存 SHA-256，完整值只返回一次；
- API Key Scope：`chat:use`、`knowledge:read`；异常 Scope fail-closed；
- 成员移除/停用撤销当前租户 API Key；移除不影响其他租户。

部门 ACL：

| 角色 | ALL | DEPARTMENT | ADMIN |
| --- | --- | --- | --- |
| OWNER | 允许 | 允许 | 允许 |
| ADMIN | 允许 | 允许 | 允许 |
| KNOWLEDGE_MANAGER | 允许 | 仅本部门 | 拒绝 |
| MEMBER | 允许 | 仅本部门 | 拒绝 |
| API Key | 允许 | 拒绝 | 拒绝 |

---

## 6. 文档处理与 RAG

```text
上传 -> 本地存储 + SHA-256
     -> document/document_task
     -> Worker: PARSE -> CHUNK -> EMBEDDING -> INDEX
     -> COMPLETED

Chat -> 可读 KB ACL -> pgvector/pg_trgm -> Rerank
     -> Prompt -> ChatProvider -> SSE
```

- 租户配置的 `chunkSize/chunkOverlap` 影响新文档切片；
- `topK`、`rerankScoreThreshold` 影响检索；
- `llmTemperature/llmMaxTokens` 每次请求注入 Provider；
- RAG SQL 同时限制 `tenant_id` 和可访问 `knowledge_base_id`；
- SSE：`meta/citations/token/done/error`。

---

## 7. 本地启动

### 后端

```powershell
cd knowflow-server
Copy-Item .env.example .env
# 修改 JWT_SECRET 等本地值
docker compose up -d --wait
mvn spring-boot:run
```

### 前端

```powershell
cd knowflow-web
pnpm install
pnpm dev
```

默认地址：

```text
Frontend http://localhost:5173
Backend  http://localhost:8080
Swagger  http://localhost:8080/swagger-ui.html
Health   http://localhost:8080/api/v1/system/health
```

---

## 8. 配置

后端关键环境变量：

```text
DB_URL / DB_USERNAME / DB_PASSWORD
REDIS_HOST / REDIS_PORT / REDIS_PASSWORD
JWT_SECRET（Base64，解码后 >= 32 bytes）
JWT_ACCESS_TTL / JWT_REFRESH_TTL
EMBEDDING_PROVIDER / EMBEDDING_BASE_URL / EMBEDDING_API_KEY
CHAT_PROVIDER / CHAT_BASE_URL / CHAT_API_KEY
RERANK_PROVIDER / RERANK_BASE_URL / RERANK_API_KEY
CORS_ALLOWED_ORIGINS
FILE_STORAGE_ROOT
INVITATION_EXPOSE_TOKEN（仅开发）
```

前端：

```dotenv
VITE_API_BASE_URL=http://localhost:8080/api/v1
VITE_USE_MOCK=false
```

生产构建必须显式设置 `VITE_USE_MOCK=false`，并替换 API 地址。

---

## 9. 测试

```powershell
cd knowflow-server
docker compose up -d --wait
.\scripts\create-test-dbs.ps1
mvn clean test
mvn -DskipTests package

cd ../knowflow-web
pnpm type-check
pnpm build
```

测试使用真实 PostgreSQL + RabbitMQ：

```text
knowflow_test
knowflow_migration_test
knowflow_rabbit_test
knowflow-rabbitmq
```

---

## 10. 已知限制

- 真实 OpenAI-compatible LLM/Embedding/Rerank 尚未在本环境完成生产级联调；
- 未实现邮件发送、密码重置、MFA、SSO、支付/计费；
- 未实现 API Key 审计明细、IP 白名单、Key 轮换；
- 未实现 S3/对象存储、OCR、文档去重/版本；
- RabbitMQ 当前为单节点，未配置 TLS、quorum queue 或多节点高可用；
- 文档任务采用 at-least-once + 数据库幂等，允许重复消息；
- Kafka 未引入；
- 前端没有正式组件单测；
- 未实现生产限流、WAF、审计日志、监控告警；
- 跨租户 Chat 指定 KB 返回 403，详情接口返回 404，安全但状态语义不完全统一；
- Refresh Token 无 tenant_id，成员移除依赖 TenantContext 的 403，不按租户撤销刷新令牌；
- API Key `chat:use` 的 Chat/RAG 可获取 ALL 知识库引用；
- 没有文档下载接口。

---

## 11. 文档索引

- [架构与运行说明](knowflow-server/docs/ARCHITECTURE.md)
- [数据库设计](knowflow-server/docs/DATABASE-DESIGN.md)
- [API 约定](knowflow-server/docs/API-CONVENTIONS.md)
- [后端 README](knowflow-server/README.md)
- [Phase 7.4.1 实施报告](knowflow-server/docs/PHASE-07.4.1.md)
- [Phase 7.4.2 实施报告](knowflow-server/docs/PHASE-07.4.2.md)
- [Phase 7.4.3 实施报告](knowflow-server/docs/PHASE-07.4.3.md)
- [Phase 7.4.4 实施报告](knowflow-server/docs/PHASE-07.4.4.md)
- [Phase 8 RabbitMQ 实施报告](knowflow-server/docs/PHASE-08-RABBITMQ.md)
- [全部阶段文档](knowflow-server/docs)

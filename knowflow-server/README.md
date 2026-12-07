# KnowFlow AI — Backend

企业级 AI 智能知识库 SaaS 后端。配套前端位于 `../knowflow-web`。

> **当前进度：Phase 8「RabbitMQ 文档任务集成与可靠性改造」已完成。**
> 138 个测试通过；PostgreSQL 任务权威状态、Dispatcher、RabbitMQ Consumer、Publisher Confirm、DLQ、fencing 与恢复链路均已落地。

---

## 1. Phase 1 已交付

- Java 21 + Spring Boot 3.5.16 工程，Maven 可编译、可打包
- PostgreSQL 17 + pgvector 0.8.7（Docker）
- Redis 7.4（Docker，宿主机 6380，避免与本机已有 Redis 冲突）
- MyBatis-Plus 分页 / 防全表更新 / 乐观锁插件
- Flyway 完整数据库结构（19 张业务表 + `flyway_schema_history`，V1–V5）
- pgvector 维度与 `EMBEDDING_DIMENSION` 启动校验
- 统一响应 `{code,message,data}`、统一分页 `{records,total,page,size}`
- 全局异常处理、RequestId、UTF-8 日志关联
- SpringDoc OpenAPI + Swagger UI
- CORS（默认允许 `http://localhost:5173`）
- 系统健康/运行信息接口
- Docker Compose、PowerShell 启停与验证脚本
- 单元测试 + 实际启动验证

Phase 1 不包含注册、登录、JWT、租户或 RAG 业务代码，相关包仅预留了说明性 `package-info.java`。

---

## 2. 环境要求

| 工具 | 版本 |
| --- | --- |
| JDK | 21（LTS） |
| Maven | 3.9+ |
| Docker Desktop | 支持 `docker compose` |
| PowerShell | 5.1+ / 7+ |

确认 Java：

```powershell
java -version
# openjdk version "21.x"
```

如果系统默认 Java 不是 21，请在 IDEA 中为项目指定 JDK 21，或在当前 PowerShell 临时设置：

```powershell
$env:JAVA_HOME="C:\path\to\jdk-21"
$env:Path="$env:JAVA_HOME\bin;$env:Path"
```

---

## 3. 启动基础设施

```powershell
cd knowflow-server

# 首次执行：如没有 .env，会从 .env.example 复制
.\scripts\start-infra.ps1

# 验证 PostgreSQL / pgvector / Redis
.\scripts\verify-infra.ps1
```

`docker-compose.yml` 启动：

- `postgres`：`pgvector/pgvector:pg17` → `127.0.0.1:5432`
- `redis`：`redis:7.4-alpine` → `127.0.0.1:6380`
- `rabbitmq`：`rabbitmq:4.1-management` → `127.0.0.1:5672`、管理后台 `15672`

数据保存在命名卷 `knowflow_pgdata`、`knowflow_redisdata`、`knowflow_rabbitmqdata`。

> 当前机器 6379 已被其他项目的 Redis 占用，因此本项目 Redis 宿主机端口使用 **6380**。如你的 6379 空闲，可修改 `.env` 的 `REDIS_HOST_PORT` 与 `application-dev.yml` 的 `REDIS_PORT`。

停止：

```powershell
.\scripts\stop-infra.ps1

# 连数据卷一起删除（危险）
.\scripts\stop-infra.ps1 -RemoveVolumes
```

---

## 4. 启动后端

```powershell
cd knowflow-server

# 推荐在 IDEA 中运行 KnowFlowApplication
# 或命令行：
mvn spring-boot:run

# 如使用 Maven Wrapper：
.\mvnw.cmd spring-boot:run
```

默认读取 `dev` profile，连接：

- PostgreSQL：`jdbc:postgresql://localhost:5432/knowflow`
- Redis：`localhost:6380`，database `1`

首次启动时 Flyway 自动执行 `V1__init_schema.sql`、`V2__departments_invitations_and_api_keys.sql`、
`V3__auth_security_and_username.sql`、`V4__phase7_api_key_auth.sql`、`V5__document_task_rabbitmq.sql`，
创建 pgvector 扩展、全部表、部门 ACL、邀请/平台 API Key、用户名、Refresh Token 会话族、
API Key scopes/call_count，以及文档任务投递/fencing 字段。

### 验证地址

| 地址 | 说明 |
| --- | --- |
| `http://localhost:8080/api/v1/system/health` | DB / Redis / pgvector 健康状态 |
| `http://localhost:8080/api/v1/system/info` | 版本、Java、Profile、向量维度 |
| `http://localhost:8080/swagger-ui.html` | Swagger UI |
| `http://localhost:8080/v3/api-docs` | OpenAPI JSON |
| `http://localhost:8080/actuator/health` | Actuator 健康检查 |

健康检查期望返回：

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
    "embeddingDimension": 768
  }
}
```

---

## 5. 关键配置

`src/main/resources/application-dev.yml` 和 `.env` 中的本地开发凭据必须一致。

| 环境变量 | 默认值（dev） | 说明 |
| --- | --- | --- |
| `DB_URL` | `jdbc:postgresql://localhost:5432/knowflow` | JDBC URL |
| `DB_USERNAME` | `knowflow` | 数据库用户 |
| `DB_PASSWORD` | `knowflow_pg_dev_2026` | 本地开发密码，生产必须覆盖 |
| `REDIS_HOST` | `localhost` | Redis 地址 |
| `REDIS_PORT` | `6380` | 宿主机映射端口 |
| `REDIS_PASSWORD` | `knowflow_redis_dev_2026` | 本地开发密码 |
| `REDIS_DATABASE` | `1` | Redis DB |
| `JWT_SECRET` | 无默认值 | Base64，解码后至少 32 字节；缺失或过短启动失败 |
| `EMBEDDING_DIMENSION` | `768` | 必须与 Embedding 模型输出一致 |
| `CORS_ALLOWED_ORIGINS` | `http://localhost:5173` | 允许的前端源 |
| `SPRING_PROFILES_ACTIVE` | `dev` | 运行 Profile |
| `TEST_DB_URL` | `jdbc:postgresql://localhost:5432/knowflow_test` | 集成测试库 |
| `TEST_DB_USERNAME` | `knowflow` | 测试库用户 |
| `TEST_DB_PASSWORD` | `knowflow_pg_dev_2026` | 测试库密码 |
| `RABBITMQ_HOST` | `localhost` | RabbitMQ 地址 |
| `RABBITMQ_PORT` | `5672` | AMQP 端口 |
| `RABBITMQ_USER` | `knowflow` | RabbitMQ 用户 |
| `RABBITMQ_PASSWORD` | 无默认值 | 本地 `.env` 配置 |
| `RABBITMQ_VHOST` | `/` | RabbitMQ vhost |
| `RABBITMQ_MANAGEMENT_PORT` | `15672` | 管理后台端口 |
| `PROCESSING_TRANSPORT` | `rabbit` | `database` 或 `rabbit` |

生产托管 PostgreSQL 若禁止应用账号 `CREATE EXTENSION`，需由 DBA 预先安装 `vector` 和 `pg_trgm`，
或为 Flyway 配置独立高权限迁移账号。

`.env` 已被 `.gitignore` 忽略。`.env.example` 仅含本地开发占位值。
**JWT_SECRET 只允许来自后端环境变量或本地 `.env`（已被 Git 忽略），绝不进入前端或 Git。
Gemini API Key 在 Phase 4 通过同样方式注入。**

---

## 6. 工程结构

```text
knowflow-server/
├── .env.example
├── .mvn/wrapper/
├── docker-compose.yml
├── mvnw / mvnw.cmd
├── pom.xml
├── scripts/
│   ├── start-infra.ps1
│   ├── stop-infra.ps1
│   ├── verify-infra.ps1
│   └── create-test-dbs.ps1
├── docs/
│   ├── PHASE-01.md
│   ├── PHASE-02-DESIGN.md
│   ├── DATABASE-DESIGN.md
│   └── API-CONVENTIONS.md
└── src/
    ├── main/java/com/knowflow/
    │   ├── KnowFlowApplication.java
    │   ├── common/
    │   │   ├── config/          # MyBatis-Plus、Redis、CORS、OpenAPI、维度校验
    │   │   ├── entity/          # BaseEntity 审计字段
    │   │   ├── exception/       # ErrorCode、BusinessException、全局异常处理
    │   │   ├── response/        # ApiResponse、PageResponse
    │   │   ├── mybatis/         # UUID TypeHandler
    │   │   ├── security/        # Spring Security、JWT、401/403
    │   │   ├── utils/
    │   │   └── web/             # RequestIdFilter
    │   ├── system/              # Phase 1 健康/信息接口
    │   ├── auth/                # 注册/登录、Refresh Token 会话族
    │   ├── tenant/              # 租户/成员/部门实体、枚举、Mapper
    │   ├── user/                # 用户实体与 Mapper
    │   ├── knowledge/           # 知识库与部门 ACL
    │   ├── document/            # 上传/解析/切片/任务/Worker
    │   ├── chat/                # 会话/RAG/SSE/引用
    │   ├── rerank/              # Rerank Provider
    │   ├── embedding/           # Embedding Provider
    │   ├── application/         # AI 应用
    │   ├── usage/               # 用量
    │   ├── settings/            # 模型/API Key/通知
    │   ├── dashboard/           # Dashboard
    │   ├── member/              # 成员管理
    │   └── storage/             # 本地文件存储
    └── main/resources/
        ├── application.yml
        ├── application-dev.yml
        ├── application-prod.yml
        └── db/migration/
            ├── V1__init_schema.sql
            ├── V2__departments_invitations_and_api_keys.sql
            ├── V3__auth_security_and_username.sql
            └── V4__phase7_api_key_auth.sql
```

分层约定：`Controller → Service → Mapper → PostgreSQL`。Chat 链路为
`ChatStreamService → RagRetriever → RerankService → ChatProvider → SSE`；
文档链路为 `DocumentTaskWorker → DocumentPipelineService → Parser/Chunker/Embedding → pgvector`。

---

## 7. 添加依赖或迁移数据库

测试前先创建独立测试库（不会接触开发库 `knowflow`）：

```powershell
.\scripts\create-test-dbs.ps1
```

```powershell
# 编译 + 单元/集成测试
mvn test

# 打包
mvn -DskipTests package

# 启动 jar
java -jar target/knowflow-server-0.1.0-SNAPSHOT.jar
```

集成测试使用：

- `knowflow_test`：V1–V3、实体枚举、Mapper
- `knowflow_migration_test`：从 V2 已有数据升级到 V3 的兼容性测试

测试库连接可通过 `TEST_DB_URL`、`TEST_DB_USERNAME`、`TEST_DB_PASSWORD` 覆盖。

Flyway 只追加迁移，不修改已应用文件：

```text
src/main/resources/db/migration/
├── V1__init_schema.sql      # 已应用
├── V2__departments_invitations_and_api_keys.sql # 已应用
├── V3__auth_security_and_username.sql # 已应用
└── V4__phase7_api_key_auth.sql # 已应用
```

查看数据库：

```powershell
docker compose exec -T postgres psql -U knowflow -d knowflow
# 或
docker compose exec -T postgres psql -U knowflow -d knowflow -c "\dt"
```

---

## 8. 文档

- [第一阶段设计与技术决策](docs/PHASE-01.md)
- [第二阶段完整设计](docs/PHASE-02-DESIGN.md)
- [第二阶段阶段 1 报告](docs/PHASE-02-STAGE-01.md)
- [第二阶段阶段 2 报告](docs/PHASE-02-STAGE-02.md)
- [第二阶段阶段 3 报告](docs/PHASE-02-STAGE-03.md)
- [第二阶段阶段 4 报告](docs/PHASE-02-STAGE-04.md)
- [第二阶段阶段 5 报告](docs/PHASE-02-STAGE-05.md)
- [第二阶段阶段 6 报告](docs/PHASE-02-STAGE-06.md)
- [第二阶段阶段 7 报告](docs/PHASE-02-STAGE-07.md)
- [第二阶段阶段 8 报告](docs/PHASE-02-STAGE-08.md)
- [Phase 2 总结](docs/PHASE-02-SUMMARY.md)
- [Phase 2 安全与租户隔离复查](docs/PHASE-02-SECURITY-REVIEW.md)
- [Phase 2 Postman 集合](docs/postman/README.md)
- [Phase 3 设计](docs/PHASE-03-DESIGN.md)
- [Phase 3 实施报告](docs/PHASE-03.md)
- [Phase 3 Postman 集合](docs/postman/KnowFlow-AI-Phase3.postman_collection.json)
- [Phase 4 设计](docs/PHASE-04-DESIGN.md)
- [Phase 4 实施报告](docs/PHASE-04.md)
- [Phase 4 Postman 集合](docs/postman/KnowFlow-AI-Phase4.postman_collection.json)
- [Phase 5 设计](docs/PHASE-05-DESIGN.md)
- [Phase 5 实施报告](docs/PHASE-05.md)
- [Phase 5 Postman 集合](docs/postman/KnowFlow-AI-Phase5.postman_collection.json)
- [Phase 6 设计](docs/PHASE-06-DESIGN.md)
- [Phase 6 实施报告](docs/PHASE-06.md)
- [Phase 6 Postman 集合](docs/postman/KnowFlow-AI-Phase6.postman_collection.json)
- [Phase 7.1 设计](docs/PHASE-07.1-DESIGN.md)
- [Phase 7.1 实施报告](docs/PHASE-07.1.md)
- [Phase 7.1 Postman 集合](docs/postman/KnowFlow-AI-Phase7.1.postman_collection.json)
- [Phase 7.2 设计](docs/PHASE-07.2-DESIGN.md)
- [Phase 7.2 实施报告](docs/PHASE-07.2.md)
- [Phase 7.3 设计](docs/PHASE-07.3-DESIGN.md)
- [Phase 7.3 实施报告](docs/PHASE-07.3.md)
- [Phase 7.4.1 实施报告](docs/PHASE-07.4.1.md)
- [Phase 7.4.2 实施报告](docs/PHASE-07.4.2.md)
- [Phase 7.4.3 实施报告](docs/PHASE-07.4.3.md)
- [系统架构与运行说明](docs/ARCHITECTURE.md)
- [Phase 7.4.4 实施报告](docs/PHASE-07.4.4.md)
- [Phase 8 RabbitMQ 实施报告](docs/PHASE-08-RABBITMQ.md)

- [数据库完整设计](docs/DATABASE-DESIGN.md)
- [API 统一约定](docs/API-CONVENTIONS.md)

---

## 9. Phase 2 进度

- [x] 阶段 1：V3 迁移、实体、Mapper、测试库与集成测试
- [x] 阶段 2：Spring Security / JWT / 401 / 403 / CORS
- [x] 阶段 3：注册 / 登录 / 默认工作空间 / OWNER
- [x] 阶段 4：Refresh Token 轮换 / 重放检测 / Logout / Me
- [x] 阶段 5：TenantContext / X-Tenant-Id / 工作空间 CRUD 与切换
- [x] 阶段 6：成员列表 / 角色 / 移除 / 最后 OWNER 保护
- [x] 阶段 7：邀请创建/接受/取消 / 部门列表与创建
- [x] 阶段 8：全量测试 / Swagger / Postman / 安全复查 / 文档

### Phase 3

- [x] 知识库 CRUD / ALL / DEPARTMENT / ADMIN ACL
- [x] 部门 ACL 与 Embedding 模型信息
- [x] 文档上传 / 存储 / 校验 / SHA-256
- [x] PDF / DOCX / DOC / TXT 解析
- [x] 七阶段异步流水线与 pgvector 落库
- [x] 失败重试 / 超时恢复 / 文档删除
- [x] 84 个测试、真实 HTTP 流水线验证

### Phase 4

- [x] pgvector cosine 检索 / local lexical 回退
- [x] ACL 知识库白名单
- [x] RAG Prompt 与 topK/minScore
- [x] 会话/消息/引用持久化
- [x] SSE meta/token/citations/done/error
- [x] local extractive / OpenAI-compatible
- [x] 88 个测试、真实 SSE 验证

### Phase 5

- [x] local lexical / OpenAI-compatible Rerank
- [x] AI 应用 CRUD / 绑定 KB / 发布
- [x] Chat applicationId 绑定与应用级 Prompt/Rerank
- [x] CHAT / EMBEDDING / RERANK 用量记录
- [x] 租户用量统计（KPI/趋势/模型/成员）
- [x] 93 个测试、真实 HTTP 验证

### Phase 6

- [x] Settings（模型/API Key/通知）
- [x] Dashboard 聚合
- [x] 注册写入企业名/管理员显示名
- [x] 前端真实 API 适配与 Refresh 单飞
- [x] 浏览器 E2E：登录、10 个路由、SSE 聊天
- [x] 95 个测试、前端 type-check/build

### Phase 7.1

- [x] API Key 外部认证、scope、吊销即时失效
- [x] API Key 租户隔离、调用统计、过期时间
- [x] 成员停用联动撤销当前租户 API Key
- [x] OWNER 独立前端角色与 ADMIN 操作入口过滤
- [x] 租户 topK/chunkSize/chunkOverlap/rerankThreshold 注入
- [x] 成员启用/停用、旧 Token 失效
- [x] 108 个测试、前端构建、浏览器 E2E

### Phase 7.2

- [x] 成员部门分配接口与权限
- [x] 部门管理弹窗/创建/列表
- [x] 成员列表部门显示与分配
- [x] 知识库部门多选与回显
- [x] 部门 ACL 访问控制集成测试
- [x] 110 个测试、前端构建、浏览器 E2E

### Phase 7.3

- [x] 租户 llmTemperature/llmMaxTokens 注入
- [x] 默认值与历史非法 JSON 回退
- [x] JWT / API Key 租户参数
- [x] Settings 修改实时生效
- [x] 两租户并发参数隔离
- [x] Provider 真实 HTTP 请求体测试
- [x] 116 个测试、前端构建、浏览器 E2E

### Phase 7.4.1

- [x] 成员移除撤销当前租户 API Key
- [x] API Key Filter 校验创建者租户成员状态
- [x] 移除成员不影响其他租户 Key/JWT
- [x] 事务回滚与防御性安全测试
- [x] 119 个测试、package、前端构建

### Phase 7.4.2

- [x] 前端 Scope 选择与创建提交
- [x] 空/未知 Scope 创建 400
- [x] 存储异常 Scope 认证 401
- [x] 合法缺权限 403
- [x] Chat / 知识库 Scope 独立
- [x] 126 个测试、package、前端构建、浏览器 E2E

### Phase 7.4.3

- [x] 知识库列表/详情部门 ACL
- [x] 文档列表/详情/状态/上传/删除/重试 ACL
- [x] RAG SQL 与 SSE citations 部门隔离
- [x] API Key 仅 ALL、跨租户同名校验
- [x] 空 kbIds 明确 400
- [x] 131 个测试、package、前端构建

### Phase 8

- [x] RabbitMQ 4.1 + Management Docker 集成
- [x] V5 任务投递/fencing 字段与索引
- [x] Dispatcher + Publisher Confirm/Returns
- [x] DocumentTaskConsumer 手动 ACK / DLQ
- [x] `database` / `rabbit` transport 切换
- [x] 真实 RabbitMQ + PostgreSQL 集成测试
- [x] 138 个测试、package、前端构建

> 开发环境 `knowflow.invitation.expose-token=true`，创建邀请响应会返回一次 Token；
> 生产默认关闭，列表接口永远不返回 Token。

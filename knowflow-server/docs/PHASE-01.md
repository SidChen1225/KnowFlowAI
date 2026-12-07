# Phase 1 — 项目初始化设计与实现说明

> 状态：已完成并实际启动验证  
> 范围：工程骨架、基础设施、数据库基线、统一响应/异常、健康检查  
> 不包含：认证、多租户业务、知识库、文档处理、Embedding、RAG、RabbitMQ

---

## 1. 第一阶段目标与完成标准

| 目标 | 实现 |
| --- | --- |
| 创建 Spring Boot 工程 | `knowflow-server`，Java 21，Boot 3.5.16 |
| 配置 Maven | 版本锁定、Lombok 注解处理器、Spring AI BOM、Maven Wrapper |
| 配置 PostgreSQL | Docker `pgvector/pgvector:pg17`，HikariCP，Flyway |
| 配置 Redis | Docker `redis:7.4-alpine`，独立密码与 DB index |
| 配置 MyBatis-Plus | 分页、防全表更新、乐观锁、`updated_at` 自动填充 |
| 统一响应与异常 | `ApiResponse`、`PageResponse`、全局异常处理 |
| 项目可启动 | 连接真实 PostgreSQL + Redis，健康检查返回 `UP` |

---

## 2. 启动时序与原理

```text
Docker Desktop
  ├─ PostgreSQL 17 + pgvector  127.0.0.1:5432
  └─ Redis 7.4                 127.0.0.1:6380
           │
Spring Boot 启动
  1. 加载 application.yml + application-dev.yml
  2. 创建 HikariCP 连接池
  3. Flyway 连接 PostgreSQL
  4. 校验 flyway_schema_history
  5. 执行 Flyway V1 / V2（首次运行时）
  6. MyBatis-Plus 初始化插件与 Mapper 扫描
  7. Redis Lettuce 连接池初始化
  8. Tomcat 监听 8080
  9. DatabaseMetadataVerifier 校验 pgvector 维度
 10. SpringDoc / Actuator / 自定义健康接口可用
```

### 为什么先做数据库维度校验？

`document_chunk.embedding` 是固定维度的 pgvector 列。如果环境变量里的模型维度是 1024，
数据库列却是 `vector(768)`，插入与相似度检索会失败。因此启动时执行：

```sql
SELECT format_type(a.atttypid, a.atttypmod)
FROM pg_attribute a
JOIN pg_class c ON c.oid = a.attrelid
WHERE c.relname = 'document_chunk' AND a.attname = 'embedding';
```

得到 `vector(768)` 后与 `knowflow.embedding-dimension` 比较；不一致立即终止启动，
避免带病运行。

---

## 3. 目录结构

```text
knowflow-server/
├── .env                       # 本地凭据，已 gitignore
├── .env.example
├── .mvn/wrapper/
├── docker-compose.yml
├── mvnw
├── mvnw.cmd
├── pom.xml
├── README.md
├── docs/
│   ├── PHASE-01.md
│   ├── DATABASE-DESIGN.md
│   └── API-CONVENTIONS.md
├── scripts/
│   ├── start-infra.ps1
│   ├── stop-infra.ps1
│   └── verify-infra.ps1
└── src/
    ├── main/java/com/knowflow/
    │   ├── KnowFlowApplication.java
    │   ├── common/
    │   │   ├── config/
    │   │   ├── entity/
    │   │   ├── exception/
    │   │   ├── response/
    │   │   ├── security/       # Phase 2 占位
    │   │   ├── utils/
    │   │   └── web/
    │   ├── system/
    │   ├── auth/               # Phase 2
    │   ├── tenant/             # Phase 2
    │   ├── user/               # Phase 2
    │   ├── knowledge/          # Phase 3
    │   ├── document/           # Phase 3
    │   ├── rag/                # Phase 4/5
    │   ├── ai/                 # Phase 4
    │   ├── conversation/       # Phase 5
    │   ├── member/             # Phase 6
    │   └── statistics/         # Phase 6
    ├── main/resources/
    │   ├── application.yml
    │   ├── application-dev.yml
    │   ├── application-prod.yml
    │   └── db/migration/
    │       ├── V1__init_schema.sql
    │       └── V2__departments_invitations_and_api_keys.sql
    └── test/java/com/knowflow/common/response/
```

业务包当前只有 `package-info.java`，用于标明阶段边界，不包含空 Controller 或伪业务实现。

---

## 4. Maven 版本方案与依据

| 组件 | 版本 | 依据 |
| --- | --- | --- |
| JDK | 21 LTS | 项目要求；Boot 3.x 完整支持 |
| Spring Boot | 3.5.16 | 2026-12 时最新 3.5.x；满足“3.x”约束，避免直接跳 Boot 4 |
| Spring Framework | 6.2.19 | Boot 3.5.16 管理 |
| Spring AI BOM | 1.1.8 | 当前 1.x 最新稳定 BOM；Phase 4 再加 Google GenAI starter |
| MyBatis-Plus | 3.5.19 | Boot 3 starter；最新 3.5.x |
| mybatis-plus-jsqlparser | 3.5.19 | 3.5.9 起分页/防攻击插件所需的独立依赖 |
| SpringDoc | 2.10.1 | Spring Boot 3 对应的 2.x 线；3.x 面向 Boot 4 |
| Flyway | 11.7.2 | Spring Boot 3.5.16 管理版本 |
| PostgreSQL Driver | Boot 管理 | 与 PostgreSQL 17 兼容 |
| Redis Client | Lettuce（Boot 管理） | Spring Data Redis 默认，线程安全 |
| JJWT | 0.13.0（Phase 2 引入） | Java 21 兼容，最新稳定版 |
| Lombok | Boot 管理 | 编译期注解处理；不进入运行时包 |

### 为什么 Phase 1 只 import Spring AI BOM？

如果现在引入 `spring-ai-starter-model-google-genai`，没有 `GEMINI_API_KEY` 时自动配置可能阻断启动。
第一阶段不应为了“有依赖”而引入失败点。BOM 已经锁定未来所有 Spring AI 组件的版本，
Phase 4 加入：

```xml
<dependency>
    <groupId>org.springframework.ai</groupId>
    <artifactId>spring-ai-starter-model-google-genai</artifactId>
</dependency>
```

同时通过 `GEMINI_API_KEY` 环境变量配置。Chat 与 Embedding 分开配置。

### 为什么选择普通 `vector` + HNSW？

- 默认 `EMBEDDING_DIMENSION=768`，适合 Gemini Embedding 的 768 维输出模式。
- pgvector HNSW 对 `vector` 类型上限约 2000 维；配置类限制了 128–2000。
- 如果未来用 3072 维模型，应改用 `halfvec(3072)` 或 IVFFlat，新增迁移并重建索引。
- 当前每个部署只有一个物理向量空间。知识库的 `embedding_dimension` 必须与全局配置一致；
  多维度并存需要独立向量表/分区，属于后续扩展，不在 Phase 1 假装支持。

---

## 5. Docker Compose 说明

```yaml
postgres:
  image: pgvector/pgvector:pg17
  ports: 127.0.0.1:5432:5432
  volumes: knowflow_pgdata:/var/lib/postgresql/data
  healthcheck: pg_isready

redis:
  image: redis:7.4-alpine
  ports: 127.0.0.1:6380:6379
  command: redis-server --appendonly yes --requirepass ...
  volumes: knowflow_redisdata:/data
  healthcheck: redis-cli ping
```

### 端口说明

本机 6379 已被另一个项目的 Redis 占用，因此本项目将宿主机端口设为 6380。
容器内部仍是标准 6379。这样不会要求你停止其他项目，也避免误连到错误 Redis。

### 数据持久化

- PostgreSQL：`knowflow_pgdata`
- Redis：`knowflow_redisdata`

`docker compose down` 不会删除卷；只有显式 `down -v` 才删除。

### 安全边界

- 端口只绑定 `127.0.0.1`，不暴露到局域网。
- 密码来自 `.env`，不写进 Compose。
- `.env` 在 `.gitignore` 中。
- 生产环境应使用托管数据库、TLS、独立账号与密钥管理，不要使用本 Compose。

---

## 6. PostgreSQL 初始化方案

### 扩展权限

本地 Docker 的 `knowflow` 用户由镜像创建，拥有创建扩展所需权限。
生产环境的托管 PostgreSQL 通常不允许应用账号执行 `CREATE EXTENSION`：应由 DBA 预先安装
`vector` 与 `pg_trgm`，或给 Flyway 单独的高权限迁移账号。否则 V1 会在扩展步骤失败。

### 责任划分

| 层 | 职责 |
| --- | --- |
| Docker PostgreSQL 镜像 | 创建数据库、用户、数据目录 |
| Flyway | 创建扩展、表、约束、索引、触发器、版本记录 |
| Spring Boot | 启动时校验扩展与向量维度 |
| 业务代码 | 只写 DML，不执行 DDL |

Compose 不挂载 `docker-entrypoint-initdb.d`，避免“初始化脚本只在空卷执行”的隐式行为。
Flyway 的版本历史可审计、可重复、可测试。

### V1 内容

1. `CREATE EXTENSION vector`
2. `CREATE EXTENSION pg_trgm`
3. 15 张核心业务表
4. 所有业务表包含 `tenant_id`
5. 复合外键 `(xxx_id, tenant_id)` 防止跨租户外键引用
6. 唯一约束、检查约束、业务索引
7. `document_chunk.embedding vector(${embedding_dimension})`
8. HNSW 余弦索引
9. `updated_at` 触发器
10. 表与关键字段注释

V2 在此基础上补齐后续阶段所需结构：

- `sys_department`、`knowledge_base_department`：部门树与 DEPARTMENT ACL
- `sys_tenant_invitation`：邀请令牌（只存摘要）
- `tenant_api_key`：平台 API Key 元数据（只存摘要）
- `sys_tenant_member.department_id`：成员部门归属

完整表结构见 [DATABASE-DESIGN.md](DATABASE-DESIGN.md)。

### 首次启动后的验证

```powershell
docker compose exec -T postgres psql -U knowflow -d knowflow -c "\dt"
docker compose exec -T postgres psql -U knowflow -d knowflow -Atc `
  "SELECT extname, extversion FROM pg_extension ORDER BY extname"
docker compose exec -T postgres psql -U knowflow -d knowflow -Atc `
  "SELECT format_type(atttypid, atttypmod) FROM pg_attribute WHERE attrelid='public.document_chunk'::regclass AND attname='embedding'"
```

期望：`vector(768)`、`vector 0.8.7`、`pg_trgm 1.6`。

### 修改向量维度

在**尚未导入数据**时：

```powershell
docker compose down -v
# 修改 EMBEDDING_DIMENSION 和 .env
docker compose up -d --wait
mvn spring-boot:run
```

已有数据时不能改 V1 文件；必须新增迁移创建影子列/影子表、离线重建向量并切换索引。
启动校验会阻止配置与物理列不一致的运行。

---

## 7. 核心配置说明

### `application.yml`

- `spring.profiles.active` 默认 `dev`
- Flyway placeholder 从 `EMBEDDING_DIMENSION` 注入
- 上传上限 50MB（Phase 3 使用）
- MyBatis-Plus 下划线转驼峰、关闭二级缓存
- Actuator 只暴露 `health,info`
- SpringDoc 仅扫描 `/api/v1/**`

### `application-dev.yml`

- 本地数据库与 Redis 默认值
- SQL 日志 DEBUG
- Swagger 开启
- 健康详情 always（仅 dev）

### `application-prod.yml`

- DB/Redis 地址与密码必须来自环境变量，无默认密码
- Swagger 关闭
- 健康详情 never
- 日志写入 `LOG_FILE`

---

## 8. 关键代码职责

| 文件 | 职责 |
| --- | --- |
| `KnowFlowApplication` | 启动类、配置扫描、事务管理 |
| `KnowFlowProperties` | 向量维度、CORS、文件目录等非敏感配置 |
| `MybatisPlusConfig` | 分页、防全表更新、乐观锁 |
| `AuditMetaObjectHandler` | 应用层自动填充 `createdAt/updatedAt` |
| `RedisConfig` | String key + JSON value 的 RedisTemplate |
| `ApiResponse` | `{code,message,data}` |
| `PageResponse` | `{records,total,page,size}`，直接转换 MyBatis-Plus `IPage` |
| `ErrorCode` | 稳定错误码与 HTTP 状态 |
| `BusinessException` | 可预期业务异常 |
| `GlobalExceptionHandler` | 校验、404、405、上传超限、数据库、未知异常统一封装 |
| `RequestIdFilter` | 生成/透传安全 requestId，写入 MDC 与响应头 |
| `OpenApiConfig` | Swagger 元数据与 Bearer 方案占位 |
| `DatabaseMetadataVerifier` | 启动校验 pgvector 版本与向量列维度 |
| `SystemController` | 健康与运行信息，仅 Phase 1 使用 |

### 统一异常与日志

- 未知异常只向客户端返回通用消息，堆栈只进入服务端日志。
- 校验异常返回字段级错误 Map，不返回具体入参值，避免密码等敏感输入进入日志/响应。
- 请求日志 pattern 使用 `%X{requestId}` 关联。
- 数据库异常不把 SQL 拼接到响应。

---

## 9. 本地验证结果（2026-12-05）

| 项目 | 结果 |
| --- | --- |
| `mvn test` | 4 tests, 0 failures |
| `mvn -DskipTests package` | BUILD SUCCESS |
| Java | 21.0.13.1 |
| Spring Boot | 3.5.16 |
| Flyway | V1 + V2 applied successfully |
| PostgreSQL | 17.12 |
| pgvector | 0.8.7 |
| vector column | `vector(768)` |
| Redis | 7.4.12, PONG |
| 数据表 | 19 张业务表 + `flyway_schema_history`（V1 + V2） |
| `/api/v1/system/health` | HTTP 200, status UP |
| `/v3/api-docs` | HTTP 200 |
| Swagger UI | HTTP 200 |
| 统一 404/405 JSON | 已验证 |
| RequestId 响应头 | 已验证 |

启动日志关键行：

```text
Infrastructure verified: pgvector=0.8.7, embeddingColumn=vector(768), configuredDimension=768
Tomcat started on port 8080 (http)
Started KnowFlowApplication in 3.466 seconds
```

---

## 10. 已知限制

1. Phase 1 只开放系统接口，所有 `/api/v1` 业务接口尚不存在。  
2. 当前没有 Spring Security，所有接口可访问；Phase 2 会加 SecurityFilterChain。  
3. MyBatis-Plus 启动时会提示“未找到 Mapper”，因为业务 Mapper 要到 Phase 2 才出现。  
4. 当前只支持一个部署级 Embedding 维度，不支持同一部署内多维度知识库。  
5. Redis 宿主机端口 6380 是当前机器的避让方案；换机器可改为 6379。  
6. `.env` 中的密码只适用于本地开发，不可用于公网部署。  

---

## 11. 下一步

Phase 2 需要你确认本阶段后开始：

- `sys_user`、`sys_tenant`、`sys_tenant_member` 实体与 Mapper
- BCrypt + JWT 登录、刷新、退出
- Spring Security 过滤器链
- 企业工作空间创建与切换
- 当前用户/租户上下文
- RBAC 方法级权限
- 注册/登录/租户切换集成测试

在你确认前不会生成 Phase 2 业务代码。

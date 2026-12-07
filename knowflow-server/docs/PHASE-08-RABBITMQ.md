# Phase 8：RabbitMQ 文档任务集成与可靠性改造

> 日期：2026-12-06  
> 状态：已完成  
> 数据库迁移：V5  
> 后端测试：138 个通过  
> 前端：type-check / build 通过

---

## 1. 改造前后架构图

### 改造前

```mermaid
flowchart LR
    U[上传文档] --> C[DocumentController]
    C --> S[DocumentService]
    S --> DB[(PostgreSQL document / document_task)]
    S --> FS[本地文件]
    DB --> W[DocumentTaskWorker]
    W --> P[DocumentPipelineService]
    P --> DB
```

### 改造后

```mermaid
flowchart LR
    U[上传文档] --> C[DocumentController]
    C --> S[DocumentService]
    S --> DB[(PostgreSQL document / document_task)]
    S --> FS[本地文件]

    DB --> D[DocumentTaskDispatcher]
    D --> X[Document Exchange]
    X --> Q[Process Queue]
    Q --> R[DocumentTaskConsumer]
    R --> P[DocumentPipelineService]
    P --> DB
    P --> E[Embedding]
    E --> DB

    Q -->|非法/最终失败| DLX[Dead Letter Exchange]
    DLX --> DLQ[Dead Letter Queue]
```

核心原则：

```text
PostgreSQL = 任务状态唯一权威
RabbitMQ = 消息传递
DocumentPipelineService = 保留原实现
```

---

## 2. Exchange / Queue / Routing Key

```text
Exchange:
knowflow.document.exchange
type = direct
durable = true

Queue:
knowflow.document.process.queue
durable = true
x-dead-letter-exchange = knowflow.document.dlx
x-dead-letter-routing-key = knowflow.document.dead

Routing Key:
knowflow.document.process

Dead Letter Exchange:
knowflow.document.dlx
type = direct
durable = true

Dead Letter Queue:
knowflow.document.dead.queue
durable = true

Dead Letter Routing Key:
knowflow.document.dead
```

消息只包含：

```json
{
  "messageId": "uuid",
  "taskId": 123,
  "tenantId": 27,
  "documentId": 456,
  "knowledgeBaseId": 7,
  "taskType": "PROCESS",
  "traceId": "request-id",
  "createdAt": "2026-12-06T16:00:00+08:00"
}
```

不包含文件正文、API Key、JWT、Prompt。

---

## 3. V5 Flyway 迁移

新增：

```text
V5__document_task_rabbitmq.sql
```

新增字段：

| 字段 | 作用 |
|---|---|
| `published_at` | 最近一次 Publisher Confirm 成功时间；NULL 表示尚未成功投递 |
| `next_publish_at` | Dispatcher 下次允许投递时间，独立于业务处理 `available_at` |
| `publish_attempts` | 消息投递失败次数，独立于文档处理 `attempts` |
| `last_publish_error` | 最近一次投递失败原因 |
| `lock_version` | 任务领取/fencing 版本，旧 Worker 不能覆盖新 Worker |

新增索引：

```sql
CREATE INDEX idx_document_task_dispatch
    ON document_task (status, published_at, next_publish_at);

CREATE INDEX idx_document_task_stale
    ON document_task (status, locked_at);
```

兼容性：

- V1–V4 未修改；
- 旧任务 `published_at = NULL`，Dispatcher 上线后会自动发现；
- 旧任务 `next_publish_at = now()`；
- 不新增任务状态；
- 旧 `document_task` 状态不受影响。

---

## 4. 消息发送流程

```text
1. 上传/重试接口
   -> 同一个数据库事务插入 document + document_task
   -> published_at = NULL
   -> 不在事务内发 RabbitMQ

2. Dispatcher 定时扫描
   -> status = PENDING
   -> published_at IS NULL
   -> next_publish_at <= now()
   -> available_at <= now()
   -> FOR UPDATE SKIP LOCKED

3. 投递租约
   -> next_publish_at = now + dispatch_lease
   -> 避免多个 Dispatcher 同时发送

4. Publisher
   -> persistent message
   -> CorrelationData
   -> 等待 Publisher Confirm

5. Confirm 结果
   ACK   -> published_at = now
   NACK  -> publish_attempts++，next_publish_at 退避
   Return/未路由 -> publish_attempts++，next_publish_at 退避
   Timeout / 连接失败 -> publish_attempts++，next_publish_at 退避
```

发送成功但 `published_at` 更新失败时：

- 任务仍是 PENDING；
- 下次 Dispatcher 会重复投递；
- Consumer 条件领取保证幂等；
- 接受 at-least-once 语义。

---

## 5. Consumer ACK / NACK / DLQ

| 场景 | 数据库动作 | 消息动作 |
|---|---|---|
| 成功 | document/task COMPLETED 事务提交 | ACK |
| 可重试业务失败 | task PENDING，`available_at`/`next_publish_at` 退避，`published_at=NULL` | ACK，等待 Dispatcher 重投 |
| 达到最大重试 | task FAILED | NACK(requeue=false) -> DLQ |
| 非法消息 | 不改数据库 | reject -> DLQ |
| 租户/文档/知识库不一致 | 不改数据库 | reject -> DLQ |
| 重复消息/任务已完成 | 不改数据库 | ACK |
| 旧 Worker fence 丢失 | 不回写 | ACK |
| 消息转换失败 | 不改数据库 | 容器拒绝 -> DLQ |

ACK 只发生在：

```text
DocumentPipelineService 事务提交成功之后
```

不会在 ACK 前提前把任务标记为成功。

---

## 6. 业务失败重试

不启用 RabbitMQ 自动 retry：

```yaml
spring.rabbitmq.listener.simple.retry.enabled: false
```

重试完全由数据库 `attempts` / `max_attempts` 控制：

```text
attempts < maxAttempts
-> PENDING
-> available_at = now + 5s * attempts
-> next_publish_at = same
-> published_at = NULL
-> ACK
-> Dispatcher 重新投递
```

达到上限：

```text
-> FAILED
-> NACK requeue=false
-> DLQ
```

这样避免两套重试机制互相放大。

---

## 7. 多租户安全

Consumer 不信任消息：

```text
task.id               == message.taskId
task.tenantId         == message.tenantId
task.documentId       == message.documentId
document.tenantId     == task.tenantId
document.knowledgeBaseId == message.knowledgeBaseId
knowledgeBase.tenantId == task.tenantId
message.taskType      == task.taskType
```

任何不一致：

```text
reject -> DLQ
不写 chunk
不改 task/document
```

Worker 不使用 HTTP ThreadLocal：

- `TenantContextHolder` 不跨线程传递；
- 使用显式 `tenantId` 查询；
- 现有部门 ACL / API Key / RAG 代码未修改。

---

## 8. 幂等与并发保护

### 条件领取

```sql
UPDATE document_task
SET status = 'PROCESSING',
    locked_by = ?,
    locked_at = now(),
    attempts = attempts + 1,
    lock_version = lock_version + 1
WHERE id = ?
  AND tenant_id = ?
  AND status = 'PENDING'
  AND available_at <= now()
```

### Fencing

- `lock_version` 在 claim / recover 时递增；
- 完成更新带 `lock_version` 条件；
- 失败更新带 `lock_version` 条件；
- 旧 Worker 在 stale recovery 后无法覆盖新 Worker 结果。

### 唯一约束

```text
uk_document_chunk_index (document_id, chunk_index)
```

即使极端重复执行，也不会产生重复 chunk。

### 重复消息

- 已完成/处理中/失败任务 claim 返回 0；
- Consumer ACK，不进入 pipeline；
- 不会重复生成向量。

---

## 9. Docker 集成

新增：

```yaml
rabbitmq:
  image: rabbitmq:4.1-management
  container_name: knowflow-rabbitmq
  restart: unless-stopped
  ports:
    - "127.0.0.1:${RABBITMQ_PORT:-5672}:5672"
    - "127.0.0.1:${RABBITMQ_MANAGEMENT_PORT:-15672}:15672"
  volumes:
    - knowflow_rabbitmqdata:/var/lib/rabbitmq
  healthcheck:
    test: ["CMD", "rabbitmq-diagnostics", "-q", "ping"]
  mem_limit: 512m
```

未修改：

- PostgreSQL 5432
- Redis 6380
- 现有数据卷
- 现有 Docker 网络

环境变量：

```dotenv
RABBITMQ_USER=knowflow
RABBITMQ_PASSWORD=change-me
RABBITMQ_VHOST=/
RABBITMQ_PORT=5672
RABBITMQ_MANAGEMENT_PORT=15672
PROCESSING_TRANSPORT=rabbit
```

---

## 10. Windows 本地启动

```powershell
cd D:\preject\KnowFlowAI\knowflow-server

# 启动 PostgreSQL + Redis + RabbitMQ
docker compose up -d --wait

# 查看 RabbitMQ
docker compose ps rabbitmq
docker compose logs -f rabbitmq

# 管理后台
start http://localhost:15672
```

停止：

```powershell
docker compose stop rabbitmq
docker compose start rabbitmq
docker compose down
```

测试数据库：

```powershell
.\scripts\create-test-dbs.ps1
```

Rabbit 测试使用独立数据库 `knowflow_rabbit_test`，避免数据库模式测试上下文的 Worker 误消费 Rabbit 测试任务。

---

## 11. 管理后台

```text
URL:      http://localhost:15672
Username: knowflow
Password: 本地 .env 中 RABBITMQ_PASSWORD
```

可查看：

- Connections
- Channels
- Exchanges:
  - `knowflow.document.exchange`
  - `knowflow.document.dlx`
- Queues:
  - `knowflow.document.process.queue`
  - `knowflow.document.dead.queue`
- Message rates / consumers / unacked

---

## 12. 自动化测试结果

新增测试类：

```text
RabbitDocumentPipelineIntegrationTest（7 tests）
```

覆盖：

1. TXT 上传经 Rabbit 完成；
2. PDF + DOCX 上传完成；
3. 重复消息不重复生成 chunk；
4. 非法 PDF 重试耗尽并进入 DLQ；
5. 跨租户伪造消息拒绝；
6. malformed 消息进入 DLQ；
7. stale PROCESSING 恢复并重新投递。

全量：

```text
mvn clean test
Tests run: 138, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

真实基础设施：

- PostgreSQL：真实 `knowflow_test` / `knowflow_rabbit_test`
- RabbitMQ：真实 `knowflow-rabbitmq` 容器
- 未使用 Mockito 模拟消息链路

---

## 13. 手工故障验证

### RabbitMQ 停机

实测：

```text
停止 RabbitMQ
-> 上传文档成功保存
-> task PENDING
-> publish_attempts = 3
-> last_publish_error = java.net.ConnectException: Connection refused

启动 RabbitMQ
-> Dispatcher 自动重投
-> Consumer 处理
-> document COMPLETED
-> attempts = 1
-> published_at 有值
```

### 非法消息

通过 Management API 向 Exchange 发布非 JSON 消息：

```text
knowflow.document.process.queue = 0
knowflow.document.dead.queue     = 1
```

### RabbitMQ 重启

持久化队列/消息/卷已验证；Consumer 自动重连，Dispatcher 恢复投递。

---

## 14. Maven package

```text
mvn -DskipTests package
BUILD SUCCESS
```

产物：

```text
knowflow-server/target/knowflow-server-0.1.0-SNAPSHOT.jar
```

---

## 15. 前端

本次未修改前端。

```text
pnpm type-check  ✅
pnpm build       ✅
```

---

## 16. 已知限制与后续优化

- 单机 RabbitMQ，单节点，无 quorum queue / 镜像；
- 未启用 TLS，生产需 AMQP TLS 和独立凭据；
- 任务作为 outbox，接受 at-least-once 重复投递；
- 重试使用数据库退避，不使用 RabbitMQ 延迟队列/TTL 重试队列；
- 没有独立 outbox 表，减少本地复杂度；
- 多实例 Producer/Dispatcher 依赖 `SKIP LOCKED` + lease + Consumer 条件领取；
- JUnit 用“过期 PROCESSING”模拟 Worker 退出；真实杀进程恢复未单独自动化；
- Publisher NACK/Return 分支已实现，但未构造 Broker NACK 的独立自动化测试；
- RabbitMQ 停机/重启通过本地手工验证；
- 真实模型未在本阶段验证；
- 未实现 SSE 文档处理实时进度（按要求后续单独实施）。

---

## 17. 关键文件

新增：

```text
src/main/resources/db/migration/V5__document_task_rabbitmq.sql
src/main/java/com/knowflow/document/messaging/DocumentTaskMessage.java
src/main/java/com/knowflow/document/messaging/DocumentTaskExchange.java
src/main/java/com/knowflow/document/messaging/DocumentTaskQueue.java
src/main/java/com/knowflow/document/messaging/DocumentTaskRoutingKey.java
src/main/java/com/knowflow/document/messaging/DocumentTaskPublisher.java
src/main/java/com/knowflow/document/messaging/DocumentTaskDispatcher.java
src/main/java/com/knowflow/document/messaging/DocumentTaskConsumer.java
src/main/java/com/knowflow/document/config/RabbitDocumentConfig.java
src/main/java/com/knowflow/document/service/DocumentTaskDispatchService.java
src/main/java/com/knowflow/document/service/StaleTaskException.java
src/test/java/com/knowflow/document/RabbitDocumentPipelineIntegrationTest.java
src/test/resources/application-test-rabbit.yml
```

修改：

```text
pom.xml
docker-compose.yml
.env.example
scripts/start-infra.ps1
scripts/verify-infra.ps1
scripts/create-test-dbs.ps1
src/main/resources/application.yml
src/test/resources/application-test.yml
DocumentTask.java
DocumentTaskMapper.java
DocumentTaskService.java
DocumentTaskWorker.java
DocumentPipelineService.java
DocumentFailureService.java
DocumentService.java
KnowFlowProperties.java
```

---

## 18. 结论

RabbitMQ 文档任务链路已完成：

```text
PostgreSQL 权威任务状态       ✅
Dispatcher / Publisher        ✅
Publisher Confirm / Returns  ✅
Manual ACK                    ✅
数据库业务重试                ✅
DLQ                            ✅
租户校验                       ✅
lock_version fencing          ✅
真实 RabbitMQ 集成测试        ✅
原 131 测试回归               ✅
```

已知限制不影响本地开发与后续云服务器部署。

# PHASE-V6-EMBEDDING-ISOLATION-REPORT

> KnowFlow AI — V6 Embedding 向量模型隔离与历史迁移  
> 日期：2026-12-07  
> 状态：**V6 实现完成，等待人工审核**  
> 未执行历史知识库 7–12 的全量迁移。

---

## 1. 数据库变更

新增 Flyway：

```text
V6__embedding_model_isolation.sql
```

对应版本：

```text
flyway_schema_history.version = 6
description = embedding model isolation
success = true
```

### 1.1 document_chunk

新增：

```sql
ALTER TABLE document_chunk
    ADD COLUMN embedding_model VARCHAR(120),
    ADD COLUMN embedding_dimension INTEGER,
    ADD COLUMN embedding_status VARCHAR(20) NOT NULL DEFAULT 'PENDING';
```

历史数据没有统一标记为 local-hash，而是按所属知识库回填：

```sql
UPDATE document_chunk c
SET embedding_model = kb.embedding_model,
    embedding_dimension = kb.embedding_dimension,
    embedding_status = CASE
        WHEN c.embedding IS NULL THEN 'PENDING'
        ELSE 'READY'
    END
FROM knowledge_base kb
WHERE kb.id = c.knowledge_base_id
  AND kb.tenant_id = c.tenant_id;
```

约束：

```text
embedding_status IN ('PENDING', 'READY', 'FAILED')
```

索引：

```text
idx_document_chunk_embedding_lookup
  (tenant_id, knowledge_base_id, embedding_model, embedding_status)

idx_document_chunk_embedding_dimension
  (tenant_id, knowledge_base_id, embedding_dimension)
```

### 1.2 embedding_reindex_job

新增迁移任务表：

```text
id
tenant_id
knowledge_base_id
source_embedding_model
target_embedding_model
target_embedding_dimension
total_chunks
processed_chunks
failed_chunks
status
error_message
started_at
finished_at
created_at
updated_at
```

状态：

```text
PENDING
RUNNING
COMPLETED
FAILED
PAUSED
```

并发控制：

```sql
CREATE UNIQUE INDEX uk_embedding_reindex_active
    ON embedding_reindex_job (tenant_id, knowledge_base_id)
    WHERE status IN ('PENDING', 'RUNNING', 'PAUSED');
```

效果：

- 同一租户、同一知识库同时只能有一个活动迁移任务；
- FAILED / COMPLETED 不阻塞重试；
- tenant_id 与 knowledge_base_id 同时参与唯一约束。

没有修改 V1–V5 已执行迁移。

---

## 2. 源码变更

### 新增

```text
src/main/resources/db/migration/V6__embedding_model_isolation.sql

src/main/java/com/knowflow/embedding/EmbeddingBatch.java

src/main/java/com/knowflow/embedding/migration/
  EmbeddingReindexStatus.java
  EmbeddingReindexJob.java
  EmbeddingReindexJobMapper.java
  EmbeddingReindexService.java
  EmbeddingReindexWorker.java
```

### 修改

```text
DocumentChunk.java
DocumentChunkMapper.java
DocumentPipelineService.java
DocumentService.java
RagRetriever.java
KnowledgeBaseService.java
KnowledgeBaseController.java
EmbeddingProvider.java
OpenAiEmbeddingProvider.java
```

### 测试

```text
src/test/java/com/knowflow/embedding/EmbeddingIsolationIntegrationTest.java
```

没有修改：

```text
ChatStreamService
ChatController
SSE
ChatProvider
RerankService
ChatPromptBuilder
Flyway V1–V5
Spring AI Demo
Spring AI Chat 调用链
RabbitMQ 相关代码
```

---

## 3. 历史数据盘点

V6 执行前实际数据：

| KB | 名称 | embedding_model | 维度 | chunks |
|---|---|---|---|---|
| 7 | 产品与退款政策库 | local-hash-768 | 768 | 1 |
| 8 | 研发内部规范库 | local-hash-768 | 768 | 1 |
| 9 | 人力资源制度库 | local-hash-768 | 768 | 1 |
| 10 | 软件设计知识点 | local-hash-768 | 768 | 5 |
| 11 | RabbitMQ 验证库 | local-hash-768 | 768 | 0 |
| 12 | RabbitMQ 验证库 2 | local-hash-768 | 768 | 6 |
| 13 | Gemini Embedding E2E | gemini-embedding-001 | 768 | 5 |

V6 执行后：

```text
document_chunk 总数：24
embedding_model 为空：0
embedding_dimension 为空：0
embedding_status != READY：0
embedding 为空：0
```

新增独立迁移测试库：

```text
KB 14 V6 Migration E2E
source: legacy-test-768
target: gemini-embedding-001
chunks: 5
```

历史知识库 7–12 **没有删除、没有重建、没有执行全量迁移**，只补充了 V6 元数据。

---

## 4. 模型隔离实现

### 4.1 RagRetriever SQL 过滤

两种检索模式都增加：

```sql
AND c.embedding_model = :embeddingModel
AND c.embedding_dimension = :embeddingDimension
AND c.embedding_status = 'READY'
```

向量模式额外保留：

```sql
AND c.embedding IS NOT NULL
```

原有条件继续保留：

```text
c.tenant_id
c.knowledge_base_id IN (:kbIds)
d.status = 'COMPLETED'
kb.status = 'READY'
ACL / 可读知识库列表
```

### 4.2 Java 侧兼容校验

如果知识库模型/维度与当前 Provider 不一致，`RagRetriever` 明确抛出：

```text
知识库向量模型与当前 Provider 不一致，请先完成迁移
```

不会静默混用，也不会回退到未声明的词法查询。

### 4.3 当前效果

当前 Provider 为：

```text
gemini-embedding-001 / 768
```

所以：

- KB 13 / 14：可检索；
- KB 7–12：在迁移前会明确失败，而不是把 local-hash 向量与 Gemini 查询向量混算。

这是有意的安全行为，但也意味着旧知识库迁移前不可用。

---

## 5. 迁移任务实现

### 5.1 API

```http
POST /api/v1/knowledge-bases/{id}/embedding-reindex
GET  /api/v1/knowledge-bases/{id}/embedding-reindex
```

POST 权限：

```text
ROLE_OWNER / ROLE_ADMIN
```

GET 权限：

```text
knowledge:read + 知识库可读 ACL
```

### 5.2 迁移流程

```text
创建 PENDING 任务
-> Worker 原子 claim
-> RUNNING
-> 按 chunk 原 content 重新 Embedding
-> 校验目标维度
-> 成功后更新 embedding + model + dimension + status
-> 更新 processed_chunks
-> 失败保留旧向量
-> 全部源模型 Chunk 清零后
-> 更新 knowledge_base.embedding_model / dimension
-> COMPLETED
```

### 5.3 不删除数据

迁移只执行：

```sql
UPDATE document_chunk
SET embedding = ...,
    embedding_model = target,
    embedding_dimension = target_dim,
    embedding_status = 'READY'
WHERE id = ...
  AND tenant_id = ...
  AND knowledge_base_id = ...
  AND embedding_model = source
  AND embedding_status = 'READY'
  AND embedding IS NOT NULL
```

没有：

- DELETE document
- DELETE document_chunk
- 先删旧向量再 Embedding
- 提前修改 knowledge_base 模型

---

## 6. 幂等和并发控制

### 6.1 幂等

- 只处理 `embedding_model = source` 的 Chunk；
- 已迁移到 target 的 Chunk 不会被重复处理；
- 更新 SQL 带 source 条件；
- 重试创建新任务时只统计剩余旧模型 Chunk；
- 已完成知识库再次启动会被拒绝。

### 6.2 并发

- 数据库部分唯一索引阻止同 KB 活动任务；
- `claimNextPending()` 使用：

```sql
FOR UPDATE SKIP LOCKED
```

- RUNNING 状态在独立事务中设置；
- 单实例 Scheduler + 多实例数据库抢占均不会重复 claim 同一 PENDING 任务；
- 运行超过 5 分钟的 RUNNING 任务会被回收为 PENDING，目标 Chunk 已迁移则跳过。

### 6.3 测试验证

实际测试：

```text
重复启动 -> 409
活动任务期间再次启动 -> 409
迁移完成后再次启动 -> 409
```

---

## 7. ACL 与租户隔离验证

V6 没有绕过现有权限：

- `RagRetriever` 仍先调用 `KnowledgeAccessService` 获取可读知识库；
- SQL 仍包含 tenant_id；
- SQL 仍使用可读 kbIds；
- 迁移任务 API 需要 OWNER/ADMIN；
- 查询任务需要知识库可读权限；
- 所有 mapper 更新都带 tenant_id；
- job 唯一索引包含 tenant_id + knowledge_base_id。

回归测试中以下既有测试全部通过：

```text
KnowledgeBaseIntegrationTest
DepartmentIntegrationTest
TenantIntegrationTest
ChatIntegrationTest
RagRetriever 相关测试
```

---

## 8. 自动化测试结果

执行：

```text
mvn test
```

结果：

```text
Tests run: 141
Failures: 0
Errors: 0
Skipped: 0
BUILD SUCCESS
```

原有 138 个测试全部通过，新增 3 个 V6 测试。

新增测试类：

```text
EmbeddingIsolationIntegrationTest
```

覆盖：

1. 模型不一致的 Chunk 不参与检索；
2. 维度不一致的 Chunk 不参与检索；
3. PENDING Chunk 不参与检索；
4. 知识库模型与 Provider 不一致时明确报错；
5. 成功迁移；
6. 迁移不删除 Chunk；
7. 迁移期间并发任务被 409 阻止；
8. 迁移失败保留旧模型/旧向量；
9. 失败后重新创建任务并成功恢复；
10. 迁移完成后知识库模型才切换。

---

## 9. 真实 Gemini E2E 结果

使用独立测试库：

```text
knowledge_base_id = 14
name = V6 Migration E2E
source_embedding_model = legacy-test-768
target_embedding_model = gemini-embedding-001
target_dimension = 768
```

迁移结果：

```text
job id = 1
status = COMPLETED
total_chunks = 5
processed_chunks = 5
failed_chunks = 0
```

迁移后 Chunk：

```text
embedding_model = gemini-embedding-001
embedding_dimension = 768
embedding_status = READY
vector_dims = 768
count = 5
```

知识库：

```text
embedding_model = gemini-embedding-001
embedding_dimension = 768
```

真实 RAG 查询：

```text
question = What is the refund window?
kbIds = [14]
HTTP 200
embeddingModel = gemini-embedding-001
embeddingDimension = 768
mode = pgvector
isMock = false
citation = v6-migration.txt
```

检索 trace：

```text
sqlFilter =
tenant_id=27;
kbIds=[14];
embeddingModel=gemini-embedding-001;
embeddingDimension=768;
topK=5;
mode=pgvector
```

真实 Embedding usage：

```text
EMBEDDING gemini-embedding-001
input_tokens = 580
success = true
```

`EmbeddingBatch.usageSource` 实际路径：

```text
provider
```

说明 Token 来自供应商返回，不是本地估算。

---

## 10. 失败场景验证

### 10.1 迁移目标 Provider 不匹配

测试将任务目标维度改为 512 后执行 Worker：

```text
job status = FAILED
```

结果：

- 知识库仍为 `legacy-failure-768`；
- 所有 Chunk 仍保留旧向量；
- 没有删除 Chunk；
- 没有提前切换知识库模型。

随后重新创建任务：

```text
status = COMPLETED
chunks = local-hash-768
status = READY
```

覆盖了“失败 -> 保留 -> 重试恢复”。

### 10.2 并发

第二次启动返回：

```text
409 Conflict
该知识库已有进行中的向量迁移任务
```

### 10.3 未覆盖

- 单条 Chunk 在批次中单独失败；
- 供应商 429/503；
- 迁移过程中暂停/恢复按钮；
- 迁移 Worker 进程强杀后的真实恢复。

这些在报告中保留为遗留项，没有伪造成通过。

---

## 11. 未解决问题

1. **历史 KB 7–12 未迁移**  
   当前 Provider 是 Gemini，这些 KB 仍是 local-hash。  
   在人工批准前，不应自动执行全量迁移。

2. **旧知识库检索会明确失败**  
   这是隔离策略，不是静默混用。  
   迁移前旧 KB 查询会返回 400，而不是返回空结果或本地词法结果。

3. **PAUSED 没有 API**  
   表结构和状态已支持，但没有 pause/resume controller。  
   当前主要依靠失败重试和活动任务唯一约束。

4. **usage_source 未落库**  
   `EmbeddingBatch` 已能区分 provider/estimated，日志也记录；  
   `ai_usage_record` 没有 `usage_source` 字段，因此数据库只能看到 input_tokens，不能区分来源。

5. **单 Chunk 失败没有独立测试**  
   已验证批次级失败和旧数据保留，但没有单独模拟某一条 Chunk 更新失败。

6. **没有前端迁移入口**  
   当前只有后端 API，前端尚未展示任务进度。

7. **没有执行全量历史重建**  
   符合本阶段“先实现、验证、人工审核”的要求。

---

## 12. 后续建议

1. 人工审核后，按知识库逐个执行迁移，不要一次性迁移全部历史库。
2. 为迁移 API 增加前端进度展示和 PAUSED/RESUME 操作。
3. 给 `ai_usage_record` 增加 `usage_source`，明确 provider / estimated。
4. 为单 Chunk 失败、429、超时、Worker 强杀补充故障注入测试。
5. 迁移前备份 `document_chunk`，至少确认旧向量可恢复。
6. 迁移完成后对旧 KB 做一次真实 Gemini RAG 抽样验证。
7. 保留当前 `document_chunk.embedding_status` 的 READY 约束，任何新索引写入都必须显式设置元数据。

---

## 最终状态

```text
V6 数据库迁移                 ✅
历史数据按知识库回填          ✅
chunk 模型/维度/状态          ✅
SQL 级模型隔离                ✅
入库模型一致性校验            ✅
迁移任务表                    ✅
幂等/并发控制                 ✅
失败保留旧向量                ✅
真实 Gemini 迁移 E2E          ✅
真实 Gemini RAG               ✅
ACL/租户隔离回归              ✅
141 tests                     ✅
package                       ✅
```

后端已重启到 `8080`，健康检查 `UP`。

**V6 完成，停止。未自动迁移历史知识库 7–12，未进入下一阶段。**

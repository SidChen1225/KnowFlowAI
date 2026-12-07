# PHASE-01.2-DOCUMENT-GROUP-VERSION-REPORT

> KnowFlow AI — 逻辑文档与版本基础  
> 日期：2026-12-08  
> 状态：**Phase 1.2 完成，等待人工审核**  
> 本阶段未实现完整审批、发布、归档、分类标签或版本上传页面。

---

## 1. 源码核对结果

### 1.1 document 原有唯一约束

`document` 原主键为 `id`。  
没有版本号、group、lifecycle、软删除字段。

`document_chunk` 外键：

```sql
FOREIGN KEY (document_id, tenant_id)
REFERENCES document (id, tenant_id)
ON DELETE CASCADE
```

`document_task` 外键同为：

```sql
FOREIGN KEY (document_id, tenant_id)
REFERENCES document (id, tenant_id)
ON DELETE CASCADE
```

因此 `document` 原本就是“可独立处理的具体文件版本”，本阶段没有引入新的 `document_version` 表。

### 1.2 当前删除是物理删除

原 `DocumentService.delete`：

```java
String storageKey = document.getStorageKey();
documentMapper.deleteById(documentId);
storageService.delete(storageKey);
```

实际效果：

```text
删除 document
-> 级联删除 document_chunk
-> 级联删除 document_task
-> 删除 storage 文件
```

本阶段已改为软删除。

### 1.3 当前上传完成后立即进入 RAG

原流水线：

```text
document(PENDING)
-> PROCESSING
-> COMPLETED
```

`RagRetriever` 原来只判断：

```text
d.status = 'COMPLETED'
kb.status = 'READY'
V6 embedding_model / dimension / READY
```

因此 `COMPLETED` 就是可检索。

### 1.4 当前 Citation 保存 document_id

`ChatSource` 原字段：

```text
tenant_id
message_id
knowledge_base_id
document_id
chunk_id
document_name
page_number
content_snippet
relevance_score
rank_no
```

原 Citation 能定位版本行，但无法展示版本号。

### 1.5 修改 document.status 的入口

当前：

```text
DocumentService.upload
DocumentService.retry
DocumentPipelineService.process / updateStage
DocumentFailureService.retry / fail
KnowledgeBaseService.reindex
```

没有 Controller 直接修改 `status`。

### 1.6 旧 reindex 风险

`KnowledgeBaseService.reindex` 原逻辑：

```text
删除该知识库全部 Chunk
document -> PENDING
创建 RETRY task
```

它不保留旧 Chunk，会破坏已发布版本和历史 Citation 的关联。  
本阶段已增加保护：知识库存在 `PUBLISHED` 版本时直接拒绝 reindex。

### 1.7 发现并修正的既有问题

`ChatController` 当前返回类型曾经是 `ResponseEntity<?>`，并带有 `BusinessException` 的 JSON 分支。  
这会让 Spring MVC 无法识别 `StreamingResponseBody`，普通 Chat 测试出现：

```text
Async not started
HttpMessageNotWritableException: No converter for ChatController$$Lambda
```

已恢复为：

```java
ResponseEntity<StreamingResponseBody>
```

SSE 协议本身没有变化。

---

## 2. 数据库变更

新增 Flyway：

```text
V7__document_group_and_version.sql
V8__fix_publish_pointer_trigger.sql
V9__document_group_cascade_cleanup.sql
```

没有修改 V1–V6。

### 2.1 document_group

新增逻辑文档表：

```text
id
tenant_id
knowledge_base_id
title
current_published_version_id
lock_version
created_by
created_at
updated_at
archived_at
deleted_at
legacy_document_id
```

关键约束：

```text
UNIQUE (id, tenant_id)
FOREIGN KEY (knowledge_base_id, tenant_id)
    -> knowledge_base(id, tenant_id)
UNIQUE (legacy_document_id) WHERE legacy_document_id IS NOT NULL
```

`legacy_document_id` 只用于历史回填幂等，新逻辑文档为 NULL。

### 2.2 document 新增字段

```text
document_group_id
version_number
lifecycle_status
lock_version
submitted_at
approved_at
published_at
expires_at
archived_at
deleted_at
```

现有处理状态：

```text
status = PENDING / PROCESSING / COMPLETED / FAILED
```

保持不变，不重新定义处理状态。

### 2.3 document_lifecycle_event

新增：

```text
id
tenant_id
document_group_id
document_id
event_type
from_status
to_status
actor_type
actor_id
actor_role
comment
metadata JSONB
created_at
updated_at
```

本阶段已写入历史事件：

```text
LEGACY_PUBLISH
```

`LEGACY_DRAFT` 用于不合规历史文档；当前开发库没有这类文档。

### 2.4 chat_source 扩展

新增：

```text
document_group_id BIGINT
document_version_number INTEGER
```

没有对 document 增加外键，保持 Citation 快照性质。

### 2.5 V8 修正

V7 的 trigger 函数对 `document_group` 也访问了 `NEW.lifecycle_status`，PostgreSQL 在创建函数时接受，但触发时报：

```text
record "new" has no field "lifecycle_status"
```

V8 使用 `to_jsonb(NEW)->>'lifecycle_status'` 重写函数，兼容 group/document 两种触发器。

### 2.6 V9 级联清理

为知识库/租户删除保留原有物理清理能力：

```text
knowledge_base -> document_group  ON DELETE CASCADE
document_group  -> document         ON DELETE CASCADE
document_group.current_published_version_id -> document ON DELETE CASCADE
document_lifecycle_event -> document_group ON DELETE CASCADE
```

注意：

```text
普通文档删除仍是软删除
物理级联只在知识库/租户被显式删除时发生
```

---

## 3. 历史数据回填结果

### 3.1 回填规则

一个历史 `document` 创建一个 `document_group`：

```text
title = document.file_name
version_number = 1
```

不按文件名或 checksum 合并。

### 3.2 PUBLISHED eligibility

只有满足以下全部条件才回填为 PUBLISHED：

```text
status = COMPLETED
chunk_count > 0
实际 chunk 数 = chunk_count
所有 chunk.embedding IS NOT NULL
所有 chunk.embedding_status = READY
所有 chunk.embedding_model = knowledge_base.embedding_model
所有 chunk.embedding_dimension = knowledge_base.embedding_dimension
不存在 PENDING/PROCESSING 的 document_task
deleted_at IS NULL
```

否则：

```text
lifecycle_status = DRAFT
group.current_published_version_id 保持 NULL
写 LEGACY_DRAFT 事件
保留文档、Chunk、文件
不伪造审批记录
```

### 3.3 当前开发库实际结果

迁移前：

```text
document: 8
全部 COMPLETED
document_chunk: 24
全部 Chunk 有 embedding
全部满足 V6
同名重复: 0
```

迁移后：

```text
document_group: 8
有 current_published_version_id: 8
document: 8
PUBLISHED: 8
document_group_id 非空: 8
遗留未分组: 0
LEGACY_PUBLISH 事件: 8
actor_type: SYSTEM
```

完整性检查：

```text
document_chunk 无孤儿: 0
PUBLISHED 但不是 group current: 0
group current 指向非 PUBLISHED/COMPLETED: 0
```

当前 8 个历史文档全部满足 eligibility，因此全部作为历史发布版本进入 RAG。

### 3.4 审批记录

历史文档没有审批记录。

没有生成 `document_approval`，因为本阶段也未创建审批表。  
`document.approved_at` 为 NULL。

历史事件明确标记：

```text
event_type = LEGACY_PUBLISH
actor_type = SYSTEM
metadata.reason = MIGRATION_ELIGIBLE_V6_READY
```

---

## 4. 版本模型实现

### 4.1 模型

```text
document_group 1 --- N document
document        1 --- N document_chunk  (通过 document_id)
```

`document` 是具体版本。  
`document_chunk.document_id` 仍指向具体版本，没有修改 Chunk 外键。

### 4.2 新上传

本阶段为了保持现有“上传完成后可检索”的行为，新上传采用临时兼容桥：

```text
创建 document_group
-> document(DRAFT, PENDING)
-> pipeline 成功 COMPLETED
-> DocumentLifecycleService.publishInitialVersion
-> document(PUBLISHED)
-> group.current_published_version_id = document.id
-> PUBLISH 生命周期事件
```

没有审批、没有发布页面。  
Phase 2 必须用显式审批/发布替代这段自动发布桥。

失败时：

```text
document.status = FAILED
lifecycle_status = DRAFT
group.current_published_version_id 保持 NULL
```

### 4.3 当前不支持

```text
上传第二个版本
审批
发布
失效
归档
回滚
```

版本历史 API 只读。

---

## 5. 数据库约束

### 5.1 版本唯一

```sql
UNIQUE (document_group_id, version_number)
```

### 5.2 每个 group 最多一个 PUBLISHED

```sql
CREATE UNIQUE INDEX uk_document_one_published
ON document (document_group_id)
WHERE lifecycle_status = 'PUBLISHED'
  AND deleted_at IS NULL;
```

### 5.3 发布指针复合外键

`document` 增加：

```sql
UNIQUE (id, document_group_id, tenant_id, knowledge_base_id)
```

`document_group` 增加：

```sql
FOREIGN KEY (
    current_published_version_id,
    id,
    tenant_id,
    knowledge_base_id
)
REFERENCES document (
    id,
    document_group_id,
    tenant_id,
    knowledge_base_id
)
DEFERRABLE INITIALLY DEFERRED
```

保证：

```text
不能跨 tenant
不能跨 knowledge_base
不能指向其他 group 的版本
指针目标必须存在
```

### 5.4 Deferred trigger

`knowflow_check_publish_pointer()` 校验：

```text
指针非空时：
  目标 tenant/kb/group 全部匹配
  lifecycle = PUBLISHED
  status = COMPLETED
  deleted_at IS NULL

group 存在 PUBLISHED 版本时：
  指针必须指向该版本
```

V8 已修正 trigger 函数字段访问问题。  
数据库事务提交前进行最终校验。

### 5.5 验证结果

自动化测试直接验证：

- 跨租户指针被拒绝；
- 同 group 第二个 PUBLISHED 被唯一索引拒绝；
- 历史迁移后 8 个指针全部有效。

---

## 6. 版本历史 API

新增：

```http
GET /api/v1/documents/{id}/versions
```

实现：

```text
DocumentController
  -> DocumentGroupService.versions
  -> 当前 document
  -> document_group
  -> KnowledgeBase ACL
  -> 同 group 全部未删除版本
  -> version_number DESC
```

返回字段：

```text
id
documentGroupId
versionNumber
fileName
status
lifecycleStatus
currentPublished
createdBy
createdAt
publishedAt
chunkCount
```

权限：

```text
knowledge:read
+ KnowledgeAccessService.requireReadable
+ tenant_id
```

跨租户 document_id：

```text
404
```

当前开发库验证：

```text
GET /documents/15/versions
-> 1 条
-> versionNumber=1
-> lifecycleStatus=PUBLISHED
-> currentPublished=true
```

---

## 7. Citation 兼容

### 7.1 ChatSource

新增：

```text
document_group_id
document_version_number
```

历史 Citation 仍保留：

```text
document_id
chunk_id
document_name
```

不因未来新版本发布而改写。

### 7.2 新 Citation

`RagRetriever` 查询：

```text
d.document_group_id
d.version_number
```

`ChatStreamService.saveSources` 写入：

```text
document_group_id
document_version_number
```

`CitationVO` 新增：

```text
documentGroupId
versionNumber
```

实际验证：

```text
message 67
chat_source document_id=15
document_group_id=5
document_version_number=1
```

聊天 SSE citation 返回：

```json
{
  "docId": "15",
  "documentGroupId": 5,
  "versionNumber": 1
}
```

### 7.3 历史数据

V7 已按现有 document 回填 `chat_source`：

```text
当前 55 条
有 group/version：50 条
NULL：5 条
```

NULL 的 5 条来自验证过程中旧进程在 V7 之后写入的记录，原值保留，没有伪造版本关系。  
新路径写入正常。

---

## 8. reindex 安全处理

### 8.1 已实施保护

`KnowledgeBaseService.reindex` 增加：

```text
如果 knowledge_base 下存在任何 PUBLISHED 版本：
    409
    旧 reindex 会删除 Chunk，已禁用；
    请使用后续版本化重建流程
```

### 8.2 仍保留的危险语义

当前 `reindex` 对没有 PUBLISHED 版本的库仍会：

```text
删除 Chunk
重置 document.status
创建 RETRY task
```

本阶段没有实现版本化重建。  
因此它是“受限可用”，不是完整解决方案。

### 8.3 测试

`DocumentGroupVersionIntegrationTest` 验证：

```text
上传并发布后的 KB
POST /reindex
-> 409
```

### 8.4 后续必须做

Phase 2/3 需要：

- 禁止 reindex 删除当前发布版本的 Chunk；
- 通过新版本或迁移任务重建；
- 保留 Citation 快照；
- 为 DRAFT 单独重建。

---

## 9. RAG 兼容情况

`RagRetriever` 两种模式都增加：

```sql
JOIN document_group g
  ON g.id = d.document_group_id
 AND g.tenant_id = d.tenant_id
```

过滤：

```text
d.status = 'COMPLETED'
d.lifecycle_status = 'PUBLISHED'
d.deleted_at IS NULL
g.deleted_at IS NULL
g.current_published_version_id = d.id
(d.expires_at IS NULL OR d.expires_at > now())
```

继续保留：

```text
tenant_id
kbIds（ACL 可读）
V6 embedding_model
V6 embedding_dimension
embedding_status = READY
embedding IS NOT NULL
Rerank
Citation
```

### 验证

- 当前发布版本可检索；
- DRAFT 不可检索；
- 过期版本不可检索；
- 软删除版本不可检索；
- 非当前版本不可检索；
- V6 隔离继续生效；
- 部门 ACL 既有测试通过；
- 跨租户版本不可查询。

实际真实 Gemini 查询：

```text
KB 14 / document 15
HTTP 200
embeddingModel=gemini-embedding-001
embeddingDimension=768
citation docId=15
citations documentGroupId=5
versionNumber=1
```

---

## 10. 自动化测试

执行：

```text
mvn test
```

结果：

```text
Tests run: 145
Failures: 0
Errors: 0
Skipped: 0
BUILD SUCCESS
```

原有 141 项全部通过，新增 4 项：

```text
DocumentGroupVersionIntegrationTest
```

覆盖：

1. 版本历史 API、当前发布标记、跨租户 404；
2. 当前发布可检索；
3. DRAFT 不检索；
4. 过期版本不检索；
5. 软删除后不检索；
6. 软删除保留 Chunk；
7. 跨租户发布指针被数据库拒绝；
8. 同 group 第二个 PUBLISHED 被数据库拒绝；
9. 已发布知识库 reindex 返回 409。

另外：

```text
V6 EmbeddingIsolationIntegrationTest 3 项通过
Rabbit 7 项通过
现有 Chat 5 项通过
```

---

## 11. 数据完整性检查

V7/V9 后当前开发库：

```text
document_group = 8
document = 8
全部有 document_group_id
PUBLISHED = 8
group current pointer = 8
无孤儿 Chunk
无 PUBLISHED 但非 current
无 pointer 指向非 PUBLISHED/COMPLETED
```

检查 SQL 结果：

```text
document grouped = 8 / 8
group with pointer = 8 / 8
current published valid = 8
orphan chunks = 0
invalid pointer/status = 0
```

当前数据：

```text
chat_source total = 55
grouped/versioned = 50
```

---

## 12. 遗留风险

1. **自动发布桥**
   - 本阶段新上传处理完成后自动 PUBLISHED，以保持原有检索行为。
   - Phase 2 必须替换为审批 + 显式发布，不能把自动桥带到生产流程。

2. **没有版本上传 API**
   - 目前每个 group 只有 v1；版本历史可读，但不能创建 v2。
   - 这是本阶段范围要求。

3. **reindex 只做阻断**
   - 已发布库被保护；
   - 未发布库仍走旧删除 Chunk 逻辑；
   - 后续必须版本化重建。

4. **旧 Citation 的 5 条 NULL**
   - 来自验证过程中旧进程写入；
   - 原值保留，不伪造；
   - 新写入路径已验证。

5. **物理删除级联**
   - V9 允许知识库/租户显式删除时物理级联；
   - 普通文档删除是软删除；
   - 生产应限制知识库物理删除权限。

6. **DocumentService.retry**
   - 仅允许 DRAFT/REJECTED 的 FAILED 版本；
   - 仍会删除该失败版本的 Chunk；
   - 已禁止 PUBLISHED 版本 retry。

7. **V7/V8/V9 连续迁移**
   - V7 的 trigger 函数问题由 V8 修正；
   - 新部署会先创建后修复，最终结构正确；
   - 迁移文件不可回改历史版本。

8. **前端未改造**
   - 当前前端可以读取新增 JSON 字段，但未展示版本历史/生命周期；
   - 本阶段未修改 Vue。

9. **无审批/发布/归档**
   - 生命周期状态字段和事件表已建立；
   - 业务状态机尚未实现；
   - 审批、发布、失效、归档、回滚均未开发。

---

## 最终状态

```text
V7 document_group / version model       ✅
V8 pointer trigger fix                  ✅
V9 cleanup cascades                     ✅
历史 8 文档回填 group/version           ✅
历史 8 文档 LEGACY_PUBLISH              ✅
版本历史 API                            ✅
发布指针复合 FK + trigger               ✅
RAG 生命周期过滤                        ✅
软删除保留 Chunk                        ✅
Citation group/version                  ✅
reindex 保护                            ✅
145 tests                               ✅
真实 Gemini RAG 验证                    ✅
```

后端当前运行于 `8080`，健康检查 `UP`。

**Phase 1.2 完成，停止。未开始审批流程、发布页面或版本上传功能，等待人工审核。**

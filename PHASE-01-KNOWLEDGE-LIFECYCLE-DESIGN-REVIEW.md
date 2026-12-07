# PHASE-01-KNOWLEDGE-LIFECYCLE-DESIGN-REVIEW

> KnowFlow AI — 企业知识生命周期设计补充审核  
> 依据：`PHASE-01-KNOWLEDGE-LIFECYCLE-DESIGN.md` + 当前实际源码  
> 日期：2026-12-08  
> 状态：**设计审核完成，等待人工审核**  
> 本阶段未修改 Java、Vue、pom.xml、Flyway、数据库，未启动服务。

---

## 1. 原设计审核

### 1.1 原设计成立的部分

以下原则正确，建议保留：

```text
document_group = 逻辑文档
document       = 具体版本
document_chunk.document_id = 具体版本
status（处理状态）与 lifecycle_status（治理状态）分离
current_published_version_id = 当前发布版本
RAG 只查当前已发布 + 处理完成 + V6 READY
普通删除改软删除
单级单人审核
```

这套设计与当前代码的兼容性最好，因为它不要求迁移：

```text
document_chunk.document_id
document_task.document_id
chat_source.document_id
```

### 1.2 原设计需要补强的地方

| 问题 | 原设计状态 | 本次补充 |
|---|---|---|
| 历史迁移 | 只写了“回填 PUBLISHED” | 增加 eligibility 校验、可用性门禁、失败状态处理 |
| 发布指针约束 | 只有概念和普通 FK | 增加复合 FK、部分唯一索引、延迟约束触发器 |
| 版本回滚 | 有流程，缺原子性和状态细节 | 增加事务、锁、审批保留、禁止条件 |
| 过期 | 有 `expires_at`，未明确 SQL 直接判断 | RAG SQL 直接过滤过期时间，调度器只做状态治理 |
| Citation | 未补版本快照 | `chat_source` 增加 group/version 快照列 |
| 审计 | 有表，缺事务/幂等细节 | 明确 approval/event 职责、actor 类型、条件更新 |
| 实施顺序 | RAG 联动放在 Phase 5 | 修正为：DRAFT 入库前必须上线 RAG 生命周期过滤 |

### 1.3 当前实际代码核对

#### 普通删除确实物理删除 Chunk

`DocumentService.delete` 当前：

```java
String storageKey = document.getStorageKey();
documentMapper.deleteById(documentId);
storageService.delete(storageKey);
```

`document_chunk` 外键：

```sql
CONSTRAINT fk_chunk_document FOREIGN KEY (document_id, tenant_id)
    REFERENCES document (id, tenant_id) ON DELETE CASCADE
```

所以当前普通删除会：

```text
删除 document
-> 级联删除 document_chunk
-> 删除 storage 文件
```

`document_task` 也对 `document` 设置了 `ON DELETE CASCADE`。

这是生命周期设计必须改变的行为。

#### 当前上传后达到 COMPLETED 即参与 RAG

`DocumentService.upload` 当前：

```text
保存文件
-> document(PENDING)
-> document_task
-> DocumentPipelineService
-> document(COMPLETED)
```

`RagRetriever` 当前只要求：

```text
d.status = 'COMPLETED'
kb.status = 'READY'
V6 embedding_model / dimension / READY
```

没有生命周期判断，因此：

```text
上传成功 + 流水线 COMPLETED
= 立即进入 RAG 候选集
```

#### RagRetriever 当前只依赖 document.status

当前 SQL 没有：

```text
lifecycle_status
current_published_version_id
expires_at
document_group
```

它只有：

```text
c.tenant_id
c.knowledge_base_id IN (:kbIds)
d.status='COMPLETED'
kb.status='READY'
c.embedding_model=...
c.embedding_dimension=...
c.embedding_status='READY'
c.embedding IS NOT NULL
```

#### ChatSource 当前保存 document_id

`ChatSource` 当前字段：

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

`ChatStreamService.saveSources` 当前：

```java
source.setDocumentId(chunk.documentId());
source.setChunkId(chunk.chunkId());
source.setDocumentName(chunk.documentName());
```

因此 Citation 已经能保存“具体 document 版本行”的 ID 和 chunk ID，但没有保存：

```text
document_group_id
version_number
```

#### document_task 关联具体 document

`document_task` 外键：

```sql
FOREIGN KEY (document_id, tenant_id)
REFERENCES document (id, tenant_id)
ON DELETE CASCADE
```

任务属于版本，不直接属于 group。  
这符合“document 是版本”的模型。

#### 其他修改文档状态的接口

当前修改 `document.status` 的位置：

```text
DocumentService.upload
DocumentService.retry
DocumentPipelineService.process/updateStage
DocumentFailureService.retry/fail
KnowledgeBaseService.reindex
```

没有 Controller 直接修改 `status` 字段。  
但 `KnowledgeBaseService.reindex` 是危险旁路：

```text
删除该 KB 所有 Chunk
document -> PENDING/currentStage=UPLOAD
创建 RETRY task
```

它目前不校验生命周期，也不保留旧 Chunk。  
生命周期实施后必须优先改造，否则 reindex 会绕过版本/审批/软删除语义。

### 1.4 当前历史数据盘点

实际开发库当前：

```text
document 总数：8
状态：全部 COMPLETED
document_chunk：24
全部 Chunk 均有 embedding
全部 Chunk 的 embedding_model/dimension/status 满足 V6
```

当前文档：

| document_id | KB | 文件 | 状态 | chunk_count | 实际 chunk |
|---|---|---|---|---|---|
| 7 | 7 | refund.txt | COMPLETED | 1 | 1 |
| 8 | 8 | rd.txt | COMPLETED | 1 | 1 |
| 9 | 9 | hr.txt | COMPLETED | 1 | 1 |
| 11 | 10 | KnowFlow_AI_导入测试资料.docx | COMPLETED | 5 | 5 |
| 12 | 12 | rabbit-before.txt | COMPLETED | 3 | 3 |
| 13 | 12 | rabbit-during-outage.txt | COMPLETED | 3 | 3 |
| 14 | 13 | gemini-embedding.txt | COMPLETED | 5 | 5 |
| 15 | 14 | v6-migration.txt | COMPLETED | 5 | 5 |

当前没有：

```text
FAILED 文档
PENDING 文档
PROCESSING 文档
同名重复文档
空 Chunk 文档
```

这使首次迁移风险较低，但不能把“当前恰好全部 COMPLETED”当成迁移规则。

---

## 2. 六项补充设计

### 2.1 历史数据迁移

#### 2.1.1 总原则

```text
一个历史 document -> 一个 document_group
不合并同名文档
不合并同 checksum 文档
不删除历史 Chunk
不伪造历史审批记录
只有满足 eligibility 的历史版本才标记 PUBLISHED
```

#### 2.1.2 迁移前预检

迁移前必须统计：

```text
documents_total
completed_total
failed_total
pending_total
processing_total
chunks_total
chunks_ready_total
chunks_missing_embedding_total
documents_with_chunk_count_mismatch
documents_with_model_or_dimension_mismatch
documents_with_active_task
duplicate_file_name_groups
```

预检结果必须落盘/日志，作为人工审核材料。

#### 2.1.3 每个历史 document 建一个 group

建议：

```text
document_group.tenant_id = document.tenant_id
document_group.knowledge_base_id = document.knowledge_base_id
document_group.title = document.file_name
document_group.created_by = document.created_by
document_group.status = 'ACTIVE'
document_group.deleted_at = NULL
document_group.current_published_version_id = NULL（先留空）
```

然后：

```text
document.document_group_id = 新建 group.id
document.version_number = 1
```

不允许按文件名合并，因为：

- 同名文档可能是不同业务文件；
- 合并会改变 document.id 与 chunk/task/citation 的关系；
- 当前没有证据证明同名即同文档；
- 历史版本的语义应保留。

同名文档在未来只做上传提示，不做自动合并。

#### 2.1.4 PUBLISHED eligibility

只有以下条件全部成立，才允许把历史版本标记为 `PUBLISHED`：

```text
d.status = 'COMPLETED'
d.chunk_count > 0
实际 chunk 数 = d.chunk_count
所有 chunk.embedding IS NOT NULL
所有 chunk.embedding_status = 'READY'
所有 chunk.embedding_model = kb.embedding_model
所有 chunk.embedding_dimension = kb.embedding_dimension
不存在该 document 的 PENDING/PROCESSING document_task
d.deleted_at IS NULL（若新字段已存在）
```

SQL 判定思路：

```sql
NOT EXISTS (
  SELECT 1
  FROM document_chunk c
  WHERE c.document_id = d.id
    AND (
      c.embedding IS NULL
      OR c.embedding_status <> 'READY'
      OR c.embedding_model IS DISTINCT FROM kb.embedding_model
      OR c.embedding_dimension IS DISTINCT FROM kb.embedding_dimension
    )
)
```

并且：

```sql
(SELECT count(*) FROM document_chunk c WHERE c.document_id = d.id)
= d.chunk_count
```

#### 2.1.5 不同状态的处理

| 原状态 | group | version | lifecycle | current pointer | RAG |
|---|---|---|---|---|---|
| COMPLETED + eligible | 新建 | 1 | PUBLISHED | 指向该版本 | 可检索 |
| COMPLETED + 不满足 eligibility | 新建 | 1 | DRAFT | NULL | 不可检索，需修复/重审 |
| FAILED | 新建 | 1 | DRAFT | NULL | 不可检索 |
| PENDING | 新建 | 1 | DRAFT | NULL | 不可检索，保留 task |
| PROCESSING | 新建 | 1 | DRAFT | NULL | 不可检索，保留 task |
| 已软删除 | 新建或保留 | 1 | ARCHIVED/软删除 | NULL | 不可检索 |

**COMPLETED 但不满足 eligibility 的文档不得进入 PUBLISHED。**  
这类文档可能是：

- Chunk 缺失；
- Embedding 不完整；
- 模型/维度与 KB 不一致；
- 有活动任务；
- 修复中的索引。

它们必须进入 `DRAFT`，由管理员决定：

```text
重新处理
重新 Embedding
提交审核
归档
```

#### 2.1.6 历史审批记录

历史文档没有审批记录。

**禁止伪造历史 `document_approval`。**

迁移时只写：

```text
document_lifecycle_event
event_type = 'LEGACY_PUBLISH'
actor_type = 'SYSTEM'
actor_id = NULL
metadata = {
  "reason": "MIGRATION_PUBLISHED_ELIGIBLE",
  "documentId": ...,
  "chunkCount": ...,
  "embeddingModel": ...,
  "embeddingDimension": ...
}
```

`document.approved_at` 保持 NULL，表示：

```text
该版本是迁移兼容发布，不是人工审核通过
```

UI 可显示“历史发布（迁移）”，不要显示“审核通过”。

#### 2.1.7 重复文档风险

当前库没有同名重复。  
迁移规则仍然：

```text
不按 file_name 合并
不按 checksum 合并
不按内容相似度合并
```

原因：

- `document.id` 已被 `document_chunk`、`document_task`、`chat_source` 引用；
- 合并会破坏引用；
- 同名文件可能属于不同业务场景；
- 迁移工程不应同时做内容去重。

未来重复治理应做：

```text
上传时提示相似文件
管理员手工合并
合并后保留 group 历史
```

不在 V7 自动处理。

#### 2.1.8 RAG 可用性门禁

迁移前后必须做比较：

迁移前统计当前实际可检索版本：

```text
SELECT count(*)
FROM document d
JOIN knowledge_base kb ...
WHERE d.status = 'COMPLETED'
  AND ... V6 条件 ...
```

迁移后统计：

```text
SELECT count(*)
FROM document_group g
JOIN document d ON d.id = g.current_published_version_id
WHERE d.lifecycle_status = 'PUBLISHED'
  AND ... V6 条件 ...
```

要求：

```text
migrated_published_count = old_searchable_count
```

如果不相等：

```text
迁移事务必须失败并回滚
```

或者进入显式的“隔离清单”：

```text
不合规文档进入 DRAFT
生成 quarantine 报告
管理员人工确认
```

不能静默丢失检索能力。

当前 8 个文档全部满足候选条件，因此预期：

```text
old_searchable_count = 8
migrated_published_count = 8
```

#### 2.1.9 迁移执行窗口

推荐维护窗口：

```text
停止新的上传/重试/reindex
-> 执行 V7 数据回填
-> 校验计数
-> 部署支持 lifecycle 的应用
-> 恢复写入
```

如果必须不停机，则必须采用 expand/contract：

```text
先加 nullable 列
-> 新代码双写 group/lifecycle
-> 回填历史
-> 加 NOT NULL/FK
-> 切换 RAG 过滤
```

不能出现：

```text
新代码已按 current_published_version_id 查询
但历史 group/pointer 尚未回填
```

否则会出现短暂检索为空。

---

### 2.2 发布指针数据库约束

#### 2.2.1 目标

必须保证：

```text
current_published_version_id 指向的版本
属于同一个 tenant
属于同一个 knowledge_base
属于同一个 document_group
状态为 PUBLISHED
处理状态为 COMPLETED
未软删除
```

#### 2.2.2 复合外键

`document` 增加复合唯一键：

```sql
CONSTRAINT uk_document_pointer_target
UNIQUE (id, document_group_id, tenant_id, knowledge_base_id)
```

`document_group` 增加：

```sql
CONSTRAINT fk_group_current_published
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
```

这个复合 FK 同时解决：

- 跨 tenant；
- 跨 knowledge_base；
- 指向其他 group 的版本；
- 指针指向不存在的版本。

`current_published_version_id` 允许 NULL。

#### 2.2.3 一个 group 只能有一个 PUBLISHED 版本

```sql
CREATE UNIQUE INDEX uk_document_one_published
    ON document (document_group_id)
    WHERE lifecycle_status = 'PUBLISHED'
      AND deleted_at IS NULL;
```

发布事务必须先处理旧版本，再设置新版本：

```text
旧版本 PUBLISHED -> SUPERSEDED
新版本 APPROVED -> PUBLISHED
group.current_published_version_id = 新版本
```

如果顺序错误，部分唯一索引会阻止同一 group 同时存在两个 PUBLISHED。

#### 2.2.4 状态一致性约束触发器

复合 FK 不能表达：

```text
指针目标必须 lifecycle_status='PUBLISHED'
指针目标必须 status='COMPLETED'
PUBLISHED 版本必须被 group 指针指向
```

因此增加 **DEFERRABLE INITIALLY DEFERRED** 约束触发器：

```sql
CREATE CONSTRAINT TRIGGER trg_document_publish_pointer_consistency
AFTER INSERT OR UPDATE OF current_published_version_id
ON document_group
DEFERRABLE INITIALLY DEFERRED
FOR EACH ROW
EXECUTE FUNCTION check_document_publish_pointer();
```

并在 `document` 更新 `lifecycle_status/status/deleted_at` 时也触发检查。

检查逻辑：

```text
if group.current_published_version_id is not null:
    target = document(id)
    assert target.tenant_id = group.tenant_id
    assert target.knowledge_base_id = group.knowledge_base_id
    assert target.document_group_id = group.id
    assert target.lifecycle_status = 'PUBLISHED'
    assert target.status = 'COMPLETED'
    assert target.deleted_at IS NULL

if exists document with group_id=group.id
   and lifecycle_status='PUBLISHED'
   and deleted_at is null:
    assert group.current_published_version_id = that document.id
```

使用 deferred trigger 的原因是发布事务需要先更新旧版本，再更新新版本和指针，提交时整体校验。

#### 2.2.5 事务策略

服务层仍然必须：

```text
SELECT group FOR UPDATE
-> 校验
-> 更新版本状态
-> 更新 group 指针
-> 插入 lifecycle event
COMMIT
```

数据库约束是最后防线，不是业务校验的替代品。

#### 2.2.6 软删除约束

软删除 `document` 前：

- 如果它是当前发布版本，必须先清空或切换 group 指针；
- 否则 deferred trigger 在提交时失败。

这样可以防止：

```text
版本 deleted_at 已设置
但 group 仍指向它
```

---

### 2.3 版本回滚

#### 2.3.1 允许回滚的目标

只允许：

```text
lifecycle_status IN ('SUPERSEDED', 'EXPIRED')
status = 'COMPLETED'
deleted_at IS NULL
所有 chunk READY
embedding_model/dimension 与当前 KB/Provider 一致
expires_at IS NULL OR expires_at > now()
```

不允许：

```text
DRAFT
PENDING_APPROVAL
REJECTED
FAILED
ARCHIVED（需先恢复为 DRAFT 并重新审批）
当前已不是同一 group
```

#### 2.3.2 原子事务

```text
BEGIN
  SELECT group FOR UPDATE
  SELECT target FOR UPDATE
  SELECT current FOR UPDATE

  verify target belongs to group/tenant/kb
  verify target lifecycle/status/chunks
  verify target not expired
  verify target not soft-deleted

  if current != target:
     current.lifecycle_status = SUPERSEDED
     target.lifecycle_status = PUBLISHED
     target.published_at = now()
     group.current_published_version_id = target.id

  insert document_lifecycle_event(
     event_type='RESTORE',
     from_status=target.old_lifecycle,
     to_status='PUBLISHED',
     actor...
  )
COMMIT
```

#### 2.3.3 状态变化

| 对象 | 回滚前 | 回滚后 |
|---|---|---|
| 当前发布版本 | PUBLISHED | SUPERSEDED |
| 历史目标版本 | SUPERSEDED | PUBLISHED |
| 历史目标版本 | EXPIRED（未过期） | PUBLISHED |
| group pointer | 当前版本 | 目标版本 |

如果目标就是当前版本：

```text
不重复发布
返回 409 或幂等 200
```

#### 2.3.4 审批记录

**保留原有审批记录，不删除、不覆盖。**

回滚不新增 approval，只新增：

```text
document_lifecycle_event(event_type='RESTORE')
```

原审批记录仍然证明该版本当初通过过审核。  
如果产品要求“回滚必须重新审批”，则改为：

```text
目标版本 -> PENDING_APPROVAL
```

但第一版建议允许已审批历史版本直接回滚，减少流程复杂度。

#### 2.3.5 是否重新 Embedding

**不重新 Embedding。**

原因：

- 目标版本 Chunk 仍然存在；
- 向量模型/维度已校验；
- 重新 Embedding 会引入新的失败风险；
- 回滚需要快速恢复检索。

如果目标版本 Chunk 不完整：

```text
拒绝回滚
```

不能把旧版本的部分 Chunk 当作完整版本发布。

#### 2.3.6 原子性保障

- group 行锁；
- target/current 行锁；
- 复合 FK；
- deferred trigger；
- 单一事务；
- 事件与状态同事务。

---

### 2.4 过期文档

#### 2.4.1 `expires_at` 语义

`expires_at` 表示：

> 当前发布版本允许参与 RAG 的最后时刻（不含该时刻之后）。

建议：

```text
timestamptz
UTC 存储
NULL = 永不过期
只在 PUBLISHED 版本上生效
```

发布时：

```text
expires_at 必须为 NULL 或 > now()
```

#### 2.4.2 RAG SQL 是否直接判断

**必须直接判断。**

SQL 增加：

```sql
AND (d.expires_at IS NULL OR d.expires_at > now())
```

即使定时任务失败，RAG 也不会召回已过期文档。

推荐索引：

```sql
CREATE INDEX idx_document_expiry
    ON document (expires_at)
    WHERE lifecycle_status = 'PUBLISHED'
      AND expires_at IS NOT NULL;
```

#### 2.4.3 定时任务职责

定时任务只负责治理状态和 UI/审计：

```text
扫描 PUBLISHED 且 expires_at <= now()
-> lifecycle_status = EXPIRED
-> 若它是 group 当前指针，清空 group.current_published_version_id
-> 写 lifecycle event
```

不负责“让 RAG 停止”，因为 SQL 已经保证。

#### 2.4.4 定时任务失败

如果任务失败：

```text
RAG 仍因 expires_at 过滤而不召回
```

这是设计的关键安全属性。

状态可能暂时仍是：

```text
PUBLISHED
```

但 UI 可能显示“已过期但未归档”，管理员可触发修复。

建议增加：

```text
GET /document-groups/{id}/expiry-health
```

或后台指标：

```text
expired_but_published_count
```

#### 2.4.5 手动失效

`POST /documents/{id}/expire`：

```text
lifecycle_status=PUBLISHED -> EXPIRED
当前指针置空
写 event
```

必须在事务中完成。

---

### 2.5 历史引用与软删除

#### 2.5.1 普通删除软删除规则

普通删除：

```text
document_group.deleted_at = now()
document.deleted_at = now()（相关版本）
group.current_published_version_id = NULL
group.status = 'DELETED'
写 lifecycle event SOFT_DELETE
```

不删除：

```text
document_chunk
embedding
storage 文件
chat_source
```

#### 2.5.2 归档和删除区别

| 行为 | 归档 ARCHIVED | 软删除 DELETED |
|---|---|---|
| 是否出现在普通列表 | 可选“已归档”筛选 | 默认不显示 |
| 是否可恢复 | 可以恢复为 DRAFT | 管理员在保留期内可恢复 |
| 是否可检索 | 否 | 否 |
| Chunk 是否保留 | 是 | 是 |
| Citation 是否保留 | 是 | 是 |
| 是否可重新发布 | 恢复后重新审批 | 恢复后重新审批 |
| 是否物理清理 | 不 | 保留期后独立清理 |

#### 2.5.3 物理清理策略

建议第一版不实现自动物理清理。

未来清理必须：

```text
仅 OWNER/ADMIN
仅超过保留期且软删除
检查 storage 文件
检查 chat_source 快照（快照不应阻止清理）
写审计事件
```

`chat_source` 没有对 document 的 FK，因此历史引用不会因物理清理级联消失。  
但 UI 不能假设 `document_id` 还能查到详情，必须用快照字段渲染。

#### 2.5.4 Citation 当前问题

当前 `ChatSource` 只有：

```text
document_id
chunk_id
document_name
```

没有：

```text
document_group_id
version_number
```

发布新版本后，旧 Citation 只能显示文档名，无法区分：

```text
引用的是 v1 还是 v2
```

#### 2.5.5 Citation 补充字段

`chat_source` 增加：

```text
document_group_id BIGINT
document_version_number INTEGER
```

可选增加：

```text
document_lifecycle_snapshot VARCHAR(30)
```

建议不增加对 document 的 FK，因为 Citation 是快照，版本可能被归档或软删除。

`RagChunk` 增加：

```text
documentGroupId
versionNumber
```

`RagRetriever` SQL 增加：

```sql
g.id AS document_group_id,
d.version_number AS version_number
```

`ChatStreamService.saveSources` 和 `CitationVO` 写入/返回这些快照。

#### 2.5.6 旧 Citation 迁移

```text
chat_source.document_id 仍存在
-> 尽可能 join document 回填 group_id/version_number
document 已被物理删除
-> 保持 NULL
```

UI 兼容：

```text
有版本号：显示“文档名 · v2（历史引用）”
无版本号：显示“文档名”
```

#### 2.5.7 新版本发布后的旧 Citation

旧 Citation 永远指向旧 `document_id`，不随 group 指针变化。

显示：

```text
引用版本：v1
当前文档版本：v2
```

这是正确行为，不能把旧引用自动改写成新版本。

---

### 2.6 审批记录和生命周期事件

#### 2.6.1 document_approval

职责：

```text
只记录审批工作流动作
SUBMIT
WITHDRAW
APPROVE
REJECT
RESUBMIT
```

字段：

```text
id
tenant_id
document_group_id
document_id
action
from_status
to_status
actor_id
actor_role（角色快照）
comment
created_at
```

约束：

- append-only；
- 不提供 update/delete API；
- 必须与版本状态更新同事务；
- 不记录发布/归档/恢复，这些属于 lifecycle event。

#### 2.6.2 document_lifecycle_event

职责：

```text
记录发布和发布后的治理动作
LEGACY_PUBLISH
PUBLISH
SUPERSEDE
EXPIRE
ARCHIVE
RESTORE
SOFT_DELETE
```

字段：

```text
id
tenant_id
document_group_id
document_id（可空，group 级操作时为空）
event_type
from_status
to_status
actor_type（USER / SYSTEM）
actor_id（SYSTEM 可空）
actor_role（用户操作时快照）
comment
metadata JSONB
created_at
```

`metadata` 可用于：

```text
migration batch id
old/new version ids
expiry reason
scheduler run id
```

#### 2.6.3 操作者与租户

所有记录必须带：

```text
tenant_id
```

不允许跨租户只靠 document_id 查询。

审批：

```text
actor_id 必填
actor_role 必填（记录当时角色）
```

定时任务：

```text
actor_type = SYSTEM
actor_id = NULL
```

#### 2.6.4 事务一致性

每个命令必须：

```text
@Transactional
-> 条件更新版本状态
-> 更新 group 指针（发布/回滚）
-> 插入 approval/event
-> COMMIT
```

任何一步失败全部回滚。

禁止：

```text
先更新状态
后异步写事件
```

否则状态变更可能没有审计。

#### 2.6.5 避免重复审批

```sql
UPDATE document
SET lifecycle_status = 'APPROVED',
    lock_version = lock_version + 1
WHERE id = ?
  AND tenant_id = ?
  AND lifecycle_status = 'PENDING_APPROVAL'
  AND lock_version = ?
```

只有更新 1 行才插入 approval。  
重复审核：

```text
更新 0 行
-> 409
```

#### 2.6.6 避免重复发布

发布事务：

```text
SELECT group FOR UPDATE
if group.current_published_version_id == target.id:
    return 409 "already published"
if target.lifecycle_status != APPROVED:
    return 409
```

数据库：

- 部分唯一索引；
- deferred trigger；
- group 行锁。

即使两个请求并发，也只有一个能成功。

#### 2.6.7 幂等键

第一版可以通过状态 + 锁保证幂等，不必引入完整幂等表。

如果未来需要 HTTP 重试幂等，可增加：

```text
request_id
UNIQUE (tenant_id, request_id)
```

但不建议首版过度设计。

---

## 3. 历史数据迁移方案

### 3.1 推荐执行顺序

```text
1. 维护窗口/停止写入
2. 预检并保存统计
3. 创建 V7 表/列
4. 为每个历史 document 创建 group
5. 回填 group_id/version_number
6. 计算 eligibility
7. eligible -> PUBLISHED + group pointer
8. 非 eligible -> DRAFT，pointer 为空
9. 写 LEGACY_PUBLISH/SYSTEM 事件
10. 运行 RAG 数量门禁
11. 部署新应用
12. 恢复写入
```

### 3.2 迁移 SQL 伪代码

```sql
-- 1. 建 group（每个 document 一条，绝不按文件名合并）
INSERT INTO document_group (
    tenant_id, knowledge_base_id, title, status, created_by
)
SELECT
    d.tenant_id,
    d.knowledge_base_id,
    d.file_name,
    'ACTIVE',
    d.created_by
FROM document d
WHERE d.document_group_id IS NULL;

-- 2. 版本号统一为 1
UPDATE document d
SET document_group_id = g.id,
    version_number = 1
FROM document_group g
WHERE g.tenant_id = d.tenant_id
  AND g.knowledge_base_id = d.knowledge_base_id
  AND g.title = d.file_name
  AND d.document_group_id IS NULL;
```

实际实现必须使用迁移临时映射表或唯一 source_document_id，不能仅靠 title 匹配，避免同名文档错配。

推荐在 group 增加：

```text
legacy_document_id BIGINT UNIQUE
```

迁移后保留，确保重复执行幂等。

### 3.3 eligibility 分类

```text
ELIGIBLE_LEGACY_PUBLISHED
  status=COMPLETED
  chunk_count>0
  actual_chunks=chunk_count
  all embeddings ready
  model/dim consistent
  no active task

QUARANTINE_DRAFT
  COMPLETED but incomplete/mismatch
  FAILED
  PENDING
  PROCESSING
```

### 3.4 回填后的 RAG 门禁

```text
old_searchable = 8（当前实际）
new_current_published = 8
```

如果不相等：

```text
迁移回滚
输出差异列表
人工处理
```

不能直接忽略差异。

### 3.5 迁移期间 RAG 可用性

建议：

```text
迁移前旧代码仍按 status 查询
迁移事务只增加 group/lifecycle 字段
迁移后部署新代码
新代码按 group pointer 查询
```

如果使用维护窗口，旧代码不会与新代码同时运行。

如果必须零停机：

```text
先部署兼容代码（旧查询 + 新字段双读/双写）
再回填
再切换查询
```

禁止直接：

```text
先部署只查 current_published_version_id 的代码
后回填 group
```

---

## 4. 数据库约束方案

### 4.1 复合 FK 汇总

```text
document_group (knowledge_base_id, tenant_id)
  -> knowledge_base (id, tenant_id)

document (document_group_id, tenant_id)
  -> document_group (id, tenant_id)

document (knowledge_base_id, tenant_id)
  -> knowledge_base (id, tenant_id)

document_group (
  current_published_version_id,
  id,
  tenant_id,
  knowledge_base_id
)
  -> document (
  id,
  document_group_id,
  tenant_id,
  knowledge_base_id
)
```

### 4.2 唯一索引

```text
document_group (id, tenant_id)
document (id, document_group_id, tenant_id, knowledge_base_id)
document (document_group_id, version_number)
document (document_group_id) WHERE lifecycle_status='PUBLISHED' AND deleted_at IS NULL
```

### 4.3 Deferred Trigger

必须校验：

```text
group.current_published_version_id 非空时：
  目标版本 tenant/kb/group 全部匹配
  target.lifecycle_status='PUBLISHED'
  target.status='COMPLETED'
  target.deleted_at IS NULL

group 中存在 PUBLISHED 版本时：
  current_published_version_id 必须指向它
```

### 4.4 约束与事务关系

```text
业务层：
  group 行锁
  条件更新
  状态机

数据库：
  复合 FK
  部分唯一索引
  deferred trigger

两层同时存在，不能只依赖任意一层。
```

---

## 5. 发布与回滚事务设计

### 5.1 发布事务

```text
BEGIN
  SELECT group FOR UPDATE
  SELECT target FOR UPDATE
  SELECT current FOR UPDATE

  assert target.group_id = group.id
  assert target.tenant_id = tenant
  assert target.knowledge_base_id = group.knowledge_base_id
  assert target.lifecycle_status = 'APPROVED'
  assert target.status = 'COMPLETED'
  assert target.deleted_at IS NULL
  assert all chunks READY
  assert embedding model/dim matches KB
  assert expires_at is null or future

  if current != null:
     current.lifecycle_status = 'SUPERSEDED'

  target.lifecycle_status = 'PUBLISHED'
  target.published_at = now()
  group.current_published_version_id = target.id

  insert lifecycle_event(
     PUBLISH, target, actor
  )

COMMIT
```

数据库 deferred trigger 在提交时再次验证。

### 5.2 回滚事务

```text
BEGIN
  SELECT group FOR UPDATE
  SELECT target FOR UPDATE
  SELECT current FOR UPDATE

  assert target.group_id = group.id
  assert target.lifecycle_status IN ('SUPERSEDED','EXPIRED')
  assert target.status = 'COMPLETED'
  assert target.deleted_at IS NULL
  assert all chunks READY
  assert model/dim match
  assert expires_at null or future

  current.lifecycle_status = 'SUPERSEDED'
  target.lifecycle_status = 'PUBLISHED'
  target.published_at = now()
  group.current_published_version_id = target.id

  insert lifecycle_event(RESTORE, ...)
COMMIT
```

### 5.3 失败处理

```text
任何校验失败 -> 409/422
任何 SQL 更新 0 行 -> 409
任何约束失败 -> 事务回滚，指针不变
```

---

## 6. 过期文档处理方案

### 6.1 SQL

```sql
AND (d.expires_at IS NULL OR d.expires_at > now())
```

### 6.2 调度任务

```text
每 5 分钟
SELECT ... WHERE lifecycle_status='PUBLISHED'
  AND expires_at <= now()
FOR UPDATE SKIP LOCKED
```

逐条事务：

```text
version -> EXPIRED
if group.current_published_version_id = version.id:
    group.current_published_version_id = NULL
insert event EXPIRE
```

### 6.3 失败兜底

```text
SQL 先过滤
调度任务后治理
```

因此：

```text
调度失败 != 过期文档仍可检索
```

这是强制的安全属性。

---

## 7. Citation 保留方案

### 7.1 字段

`chat_source` 增加：

```text
document_group_id
document_version_number
document_lifecycle_snapshot（可选）
```

`RagChunk` 增加：

```text
documentGroupId
versionNumber
```

### 7.2 写入

`ChatStreamService.saveSources`：

```java
source.setDocumentGroupId(chunk.documentGroupId());
source.setDocumentVersionNumber(chunk.versionNumber());
```

### 7.3 展示

```text
文档名 · v2
历史引用
```

如果版本已软删除/归档：

```text
只显示快照文本
不链接详情
```

### 7.4 旧数据

```text
join document 回填 group_id/version_number
无法回填 -> NULL
```

不删除旧 Citation。

---

## 8. 审批和审计方案

### 8.1 审批记录

`document_approval` 只记录：

```text
SUBMIT
WITHDRAW
APPROVE
REJECT
RESUBMIT
```

### 8.2 生命周期事件

`document_lifecycle_event` 记录：

```text
LEGACY_PUBLISH
PUBLISH
SUPERSEDE
EXPIRE
ARCHIVE
RESTORE
SOFT_DELETE
```

### 8.3 事务

```text
状态更新 + 记录插入
同一个数据库事务
```

### 8.4 重复控制

```text
条件更新 + lock_version
group 行锁
部分唯一索引
deferred trigger
```

---

## 9. 对原实施顺序的修正

原设计把 RAG 联动放在 Phase 5。  
**这个顺序不安全。**

修正：

```text
Phase 1：数据模型/历史迁移/只读版本；不暴露 DRAFT 写入
Phase 2：审批 + RAG 生命周期过滤（必须一起上线）
Phase 3：发布/失效/归档/回滚
Phase 4：分类/标签
Phase 5：RAG 边界验证
Phase 6：前端完整化 + 全量回归
```

原因：

```text
一旦允许 DRAFT 版本进入 document
RAG 若仍只查 COMPLETED
草稿会立即被检索
```

如果 Phase 1 就要开放新版本上传：

```text
Phase 1 必须同时上线 RAG 生命周期过滤
```

不能等到 Phase 5。

另外，`KnowledgeBaseService.reindex` 必须在 Phase 2/3 前改造：

- 不能直接删除所有 Chunk；
- 不能把 PUBLISHED 文档直接重置为可检索；
- 必须走版本/任务/审批语义。

`DocumentService.delete` 的物理删除必须在软删除上线前改掉，否则生命周期删除会丢 Chunk。

---

## 10. 未解决问题与风险

1. **历史迁移停机窗口**  
   推荐维护窗口；零停机需要 dual-read/dual-write 或兼容中间版本。

2. **同名重复文档**  
   当前没有；未来也不自动合并，需人工治理。

3. **COMPLETED 但不合规的历史文档**  
   当前没有；若出现，迁移门禁会阻止或隔离为 DRAFT。

4. **审批人不足**  
   如果租户只有一个 OWNER，自审禁止会导致无法审批；需要至少第二个 ADMIN/OWNER 或产品允许 OWNER 特批。

5. **部门负责人审核**  
   当前模型没有部门负责人字段，第一版不支持。

6. **citation 版本回填**  
   已物理删除的历史文档无法回填 group/version，只能保留旧快照。

7. **物理清理**  
   第一版不做自动清理；保留策略待产品确认。

8. **数据库 trigger 维护成本**  
   复合 FK + deferred trigger 可以强一致，但后续 schema 变更需要同步维护。

9. **`KnowledgeBaseService.reindex` 旁路**  
   当前会删 Chunk、重置文档状态；必须在生命周期编码阶段优先处理。

10. **`DocumentFailureService` 状态更新**  
    只改变处理状态，不应改变 lifecycle；后续需测试 FAILED 版本不会误发布。

---

## 11. 最终审核结论

```text
原设计方向正确。
需要补充的重点不是再增加业务概念，而是：
  1. 历史迁移的 eligibility 和门禁；
  2. 发布指针的数据库级一致性；
  3. 回滚的原子事务；
  4. 过期时间的 SQL 级兜底；
  5. Citation 的版本快照；
  6. 审批/事件的事务与幂等。
```

推荐最终基线：

```text
document_group + document(version) + document_chunk
current_published_version_id
PUBLISHED + COMPLETED + expires_at 未过期
RAG SQL 直接过滤
软删除，不物理删 Chunk
审批记录 + 生命周期事件
迁移只发布 eligible 的历史文档
```

本阶段仅完成设计补充，未修改任何代码、SQL、Vue、pom.xml 或数据库，未启动服务。

**等待人工审核，不进入编码阶段。**

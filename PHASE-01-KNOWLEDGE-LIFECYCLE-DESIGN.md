# PHASE-01-KNOWLEDGE-LIFECYCLE-DESIGN

> KnowFlow AI — 企业知识生命周期管理设计  
> 阶段：Knowledge Phase 01（只做架构分析与设计）  
> 日期：2026-12-08  
> 状态：**设计完成，等待人工审核**  
> 本文不包含代码、Flyway SQL 或数据库变更。

---

## 1. 当前架构分析

### 1.1 当前版本与运行基线

```text
Java 21
Spring Boot 3.5.16
PostgreSQL 17 + pgvector
Flyway V6
141 tests passing
Spring AI 1.1.8：仅独立 Demo，未接业务 Chat
V6：向量模型/维度/状态隔离与迁移任务已完成
```

当前后端服务已停止，本阶段没有启动服务或修改运行数据。

### 1.2 当前文档模型

`document` 当前同时承担两个职责：

1. 逻辑文档元数据；
2. 某一次文件版本的处理与存储记录。

现有关键字段：

```text
id
tenant_id
knowledge_base_id
file_name
file_ext
mime_type
file_size
storage_key
checksum_sha256
status              -- PENDING / PROCESSING / COMPLETED / FAILED
current_stage       -- UPLOAD / SAVE / PARSE / CHUNK / EMBEDDING / INDEX / DONE
page_count
chunk_count
error_code
error_message
processed_at
created_by
created_at / updated_at
```

`document` 没有：

```text
版本号
逻辑文档分组
生命周期状态
审批状态
分类
标签
软删除
过期时间
```

### 1.3 当前 Chunk 关联

`document_chunk`：

```text
tenant_id
knowledge_base_id
document_id        -> document.id
chunk_index
content
embedding
embedding_model
embedding_dimension
embedding_status
```

V6 后，`document_id` 指向的是“某个具体文档版本行”。  
这是生命周期设计可以复用的关键事实：

```text
document_chunk.document_id = document.id
```

因此 Chunk 与文档版本的关联不需要重新发明，只需要把 `document` 明确定义为版本记录。

### 1.4 当前处理流水线

```text
DocumentController
  -> DocumentService.upload
  -> document(PENDING)
  -> document_task
  -> DocumentPipelineService
  -> parse / chunk / embed / index
  -> document(COMPLETED)
```

当前 `COMPLETED` 同时意味着：

```text
文件处理完成
Chunk 已写入
Embedding 已写入
可参与 RAG
```

没有独立的“审核通过”和“正式发布”状态。

### 1.5 当前 RAG 检索

`RagRetriever` 当前 SQL 条件：

```text
c.tenant_id
c.knowledge_base_id IN (可读 kbIds)
d.status = 'COMPLETED'
kb.status = 'READY'
c.embedding_model = 当前 Provider
c.embedding_dimension = 当前 Provider
c.embedding_status = 'READY'
c.embedding IS NOT NULL
```

知识库 ACL 仍由：

```text
KnowledgeAccessService
```

先行过滤。

当前没有：

```text
文档生命周期过滤
文档版本是否为当前发布版本
文档是否已审核
文档是否已过期/归档
```

### 1.6 当前权限

现有角色：

```text
OWNER
ADMIN
KNOWLEDGE_MANAGER
MEMBER
```

当前没有：

```text
document:review
document:publish
```

`DOCUMENT_MANAGE` 由 OWNER / ADMIN / KNOWLEDGE_MANAGER 拥有。  
`MEMBER` 只能读取和问答，不能上传或管理文档。

### 1.7 当前前端

已有：

```text
DocumentListView.vue
DocumentDrawer.vue
KnowledgeDetailView.vue
UploadDialog.vue
DocumentFile 类型
documentApi
```

当前文档列表：

```text
按 7 阶段流水线状态展示
searchable = status === 'COMPLETED'
```

当前没有：

```text
版本列表
审批记录
发布/失效/归档按钮
分类/标签筛选
待审核列表
```

前端目前只隐藏不可用操作，真正的检索资格仍必须由后端 SQL 保证。

### 1.8 当前审计

项目只有：

```text
created_at / updated_at
应用日志
```

没有独立审计表，也没有文档状态变更事件表。

生命周期必须有不可变的操作记录，不能只依赖更新时间和日志。

---

## 2. 当前代码与设计差异

| 能力 | 当前实现 | 本阶段设计 |
|---|---|---|
| 文档版本 | 无 | `document_group` + 多个 `document` 版本行 |
| 版本号 | 无 | `document.version_number` |
| 当前发布版本 | 无 | `document_group.current_published_version_id` |
| 审批 | 无 | `document_approval` + 状态机 |
| 发布 | `COMPLETED` 即检索 | `PUBLISHED` 且为当前发布版本才检索 |
| 失效 | 无 | `EXPIRED` + 清空当前发布指针 |
| 归档 | 无 | `ARCHIVED` + 软删除 |
| 分类 | 无 | `document_category` |
| 标签 | 无 | `document_tag` + `document_tag_relation` |
| 软删除 | 物理删除 document | `deleted_at`，不删除 Chunk |
| 审计 | 仅时间戳/日志 | `document_lifecycle_event` + approval 记录 |
| RAG 过滤 | `COMPLETED` | `PUBLISHED + current_published_version_id` |
| 审批权限 | 无 | `DOCUMENT_REVIEW` |
| 发布权限 | 无 | `DOCUMENT_PUBLISH` |

---

## 3. 生命周期业务模型

### 3.1 两个状态轴必须分离

不能把“流水线状态”和“生命周期状态”合并成一个字段。

```text
document.status
  = 文件处理流水线状态
  = PENDING / PROCESSING / COMPLETED / FAILED

document.lifecycle_status
  = 知识治理状态
  = DRAFT / PENDING_APPROVAL / APPROVED / REJECTED /
    PUBLISHED / SUPERSEDED / EXPIRED / ARCHIVED
```

示例：

```text
一个新上传文档：
status = COMPLETED
lifecycle_status = DRAFT
```

含义：

```text
解析和 Embedding 成功
但不能参与 RAG
```

只有：

```text
status = COMPLETED
lifecycle_status = PUBLISHED
group.current_published_version_id = document.id
```

才可检索。

### 3.2 推荐模型：`document_group` + `document` 作为版本表

#### 为什么不在第一版新建 `document_version` 表

当前：

```text
document_chunk.document_id -> document.id
document.storage_key / file_name / status / chunk_count
```

现有 `document` 已经天然是“文件版本 + 处理状态”。

如果新建 `document_version`：

- 要迁移全部 `document_chunk.document_id`；
- 要迁移 `document_task.document_id`；
- 要迁移 `chat_source.document_id`；
- 要重建文档列表、详情、删除和流水线；
- 首版改动面明显变大。

因此推荐：

```text
document_group = 逻辑文档
document       = 文档版本
document_chunk = 通过 document_id 关联具体版本
```

第一版不新增 `document_version` 表。

未来如果需要更严格的“逻辑文档 / 版本 / 文件对象”三层模型，再拆分：

```text
document
document_version
document_file
```

当前阶段的 `document` 语义应明确写成：

> `document` 是一份可独立解析、切片、Embedding 和审批的版本记录，不是逻辑文档本身。

### 3.3 版本关系

```text
document_group 1 --- N document(version)
document 1 --- N document_chunk
document_group 1 --- N document_approval
document_group 1 --- N document_lifecycle_event
document_group 1 --- 0..1 category
document_group N --- N tag
```

关键不变量：

```text
同一个 group 内 version_number 唯一
同一个 group 同时最多一个 current_published_version
current_published_version 必须 status=COMPLETED、lifecycle=PUBLISHED
旧版本可以保留 Chunk 和向量，但不再被 RAG 查询
```

### 3.4 版本上传行为

新版本：

```text
group 不变
document 新行
version_number = max + 1
status = PENDING
lifecycle_status = DRAFT
storage_key 新文件
chunks 仍关联新 document.id
```

处理成功后：

```text
status = COMPLETED
lifecycle_status 仍为 DRAFT
```

此时：

- 旧发布版本继续可检索；
- 新版本不进 RAG；
- 旧版本 Chunk 不删除；
- 如果新版本 Embedding 失败，只影响新版本，不影响旧版本。

### 3.5 当前发布指针切换

发布新版本时，在一个事务内：

```text
group.current_published_version_id = newVersion.id
newVersion.lifecycle_status = PUBLISHED
newVersion.published_at = now()
oldCurrent.lifecycle_status = SUPERSEDED
```

RAG 只查 `current_published_version_id = d.id`。

因此：

```text
新版本发布成功的同一事务提交后
旧版本立即退出检索
```

不存在“新旧版本同时被检索”的窗口。

### 3.6 版本回滚

版本恢复不重新 Embedding：

```text
选择历史版本（PUBLISHED / SUPERSEDED / EXPIRED）
-> 校验 status = COMPLETED
-> 校验所有 chunk embedding_status = READY
-> 校验 embedding_model / dimension 与当前 Provider 一致
-> group 指针切到目标版本
-> 当前版本 -> SUPERSEDED
-> 目标版本 -> PUBLISHED
```

要求：

- 目标版本必须曾经审批通过；
- 目标版本 `expires_at` 必须为空或未过期；
- 必须有 `document:publish` 权限；
- 写 `document_lifecycle_event`。

不重新解析、不重新 Embedding，避免回滚导致新的失败风险。

---

## 4. 状态机设计

### 4.1 生命周期状态

```text
DRAFT
PENDING_APPROVAL
APPROVED
REJECTED
PUBLISHED
SUPERSEDED
EXPIRED
ARCHIVED
```

`DELETED` 不进入 lifecycle，使用 `deleted_at` 软删除。

### 4.2 状态流转

| 动作 | 起始状态 | 目标状态 | 权限 | 关键校验 |
|---|---|---|---|---|
| 上传新版本 | 无 | DRAFT | document:manage | group 无活动草稿 |
| 提交审核 | DRAFT | PENDING_APPROVAL | document:manage | status=COMPLETED；Chunk 完整 |
| 重新提交 | REJECTED | PENDING_APPROVAL | document:manage | 新评论/修改说明可选 |
| 撤回审核 | PENDING_APPROVAL | DRAFT | 提交人或 document:manage | 只能撤回自己的待审 |
| 审核通过 | PENDING_APPROVAL | APPROVED | document:review | reviewer != created_by |
| 审核驳回 | PENDING_APPROVAL | REJECTED | document:review | comment 必填 |
| 发布 | APPROVED | PUBLISHED | document:publish | current 指针事务切换 |
| 新版本发布 | PUBLISHED | SUPERSEDED | document:publish | 旧版本保留 |
| 主动失效 | PUBLISHED | EXPIRED | document:manage/admin | 清空当前指针 |
| 到期失效 | PUBLISHED | EXPIRED | 系统任务 | now >= expires_at |
| 归档 | PUBLISHED / EXPIRED / REJECTED / DRAFT | ARCHIVED | admin | 清空当前指针（如为当前） |
| 恢复历史版本 | SUPERSEDED / EXPIRED | PUBLISHED | document:publish | 目标 Chunk READY |
| 恢复已归档 | ARCHIVED | DRAFT | admin | 重新审批 |
| 软删除 | 任意非处理中状态 | 软删除 | admin | 不物理删 Chunk |

### 4.3 不允许的流转

```text
DRAFT -> PUBLISHED
PENDING_APPROVAL -> PUBLISHED
REJECTED -> PUBLISHED
EXPIRED -> PUBLISHED（必须走回滚/重新审批）
ARCHIVED -> PUBLISHED（先恢复为 DRAFT）
FAILED 流水线 -> PUBLISHED
```

### 4.4 版本状态和流水线状态组合

允许：

```text
status=COMPLETED + lifecycle=DRAFT
status=COMPLETED + lifecycle=PENDING_APPROVAL
status=COMPLETED + lifecycle=APPROVED
status=COMPLETED + lifecycle=PUBLISHED
status=COMPLETED + lifecycle=SUPERSEDED
status=COMPLETED + lifecycle=EXPIRED
status=COMPLETED + lifecycle=ARCHIVED
```

禁止：

```text
status=FAILED + lifecycle=PUBLISHED
status=PROCESSING + lifecycle=PUBLISHED
status=PENDING/FAILED + lifecycle=PENDING_APPROVAL
```

只有 `COMPLETED` 版本可以提交审核和发布。

---

## 5. 数据库设计

> 以下为建议结构，不在本阶段创建 SQL。  
> 实际实施时应使用新的 Flyway 版本，不修改 V1–V6。

### 5.1 document_group

逻辑文档表。

```sql
document_group (
    id                          BIGSERIAL PRIMARY KEY,
    tenant_id                   BIGINT NOT NULL,
    knowledge_base_id           BIGINT NOT NULL,
    title                       VARCHAR(255) NOT NULL,
    category_id                 BIGINT,
    current_published_version_id BIGINT,
    status                      VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    created_by                  BIGINT NOT NULL,
    created_at                  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at                  TIMESTAMPTZ NOT NULL DEFAULT now(),
    archived_at                 TIMESTAMPTZ,
    deleted_at                  TIMESTAMPTZ,

    CONSTRAINT uk_document_group_id_tenant UNIQUE (id, tenant_id),
    CONSTRAINT ck_document_group_status
        CHECK (status IN ('ACTIVE', 'ARCHIVED', 'DELETED')),
    CONSTRAINT fk_document_group_kb
        FOREIGN KEY (knowledge_base_id, tenant_id)
        REFERENCES knowledge_base(id, tenant_id),
    CONSTRAINT fk_document_group_creator
        FOREIGN KEY (created_by) REFERENCES sys_user(id)
);
```

索引：

```sql
CREATE INDEX idx_document_group_tenant_kb
    ON document_group (tenant_id, knowledge_base_id, status, updated_at DESC);

CREATE INDEX idx_document_group_category
    ON document_group (tenant_id, knowledge_base_id, category_id);

CREATE INDEX idx_document_group_deleted
    ON document_group (tenant_id, deleted_at);
```

`current_published_version_id` 对 `document(id, tenant_id)` 的 FK 必须在 `document` 表创建后添加，或使用延迟约束。

### 5.2 document 扩展

保留现有字段，只增加版本/生命周期字段：

```sql
ALTER TABLE document
    ADD COLUMN document_group_id BIGINT,
    ADD COLUMN version_number INTEGER NOT NULL DEFAULT 1,
    ADD COLUMN lifecycle_status VARCHAR(30) NOT NULL DEFAULT 'DRAFT',
    ADD COLUMN lock_version INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN submitted_at TIMESTAMPTZ,
    ADD COLUMN approved_at TIMESTAMPTZ,
    ADD COLUMN published_at TIMESTAMPTZ,
    ADD COLUMN expires_at TIMESTAMPTZ,
    ADD COLUMN archived_at TIMESTAMPTZ,
    ADD COLUMN deleted_at TIMESTAMPTZ;
```

已有字段中 `status` 继续表示流水线状态，不改变语义。

约束：

```sql
ALTER TABLE document
    ALTER COLUMN document_group_id SET NOT NULL;

ALTER TABLE document
    ADD CONSTRAINT fk_document_group
        FOREIGN KEY (document_group_id, tenant_id)
        REFERENCES document_group(id, tenant_id);

ALTER TABLE document
    ADD CONSTRAINT uk_document_group_version
        UNIQUE (document_group_id, version_number);

ALTER TABLE document
    ADD CONSTRAINT ck_document_lifecycle
        CHECK (lifecycle_status IN (
            'DRAFT',
            'PENDING_APPROVAL',
            'APPROVED',
            'REJECTED',
            'PUBLISHED',
            'SUPERSEDED',
            'EXPIRED',
            'ARCHIVED'
        ));
```

索引：

```sql
CREATE INDEX idx_document_group_version
    ON document (tenant_id, document_group_id, version_number DESC);

CREATE INDEX idx_document_lifecycle
    ON document (tenant_id, lifecycle_status, updated_at DESC);

CREATE INDEX idx_document_expiry
    ON document (lifecycle_status, expires_at)
    WHERE lifecycle_status = 'PUBLISHED' AND expires_at IS NOT NULL;

CREATE INDEX idx_document_deleted
    ON document (tenant_id, deleted_at);
```

### 5.3 document_chunk

**不建议为第一版增加 `document_version_id`。**

原因：

```text
document_chunk.document_id 已经指向具体版本行
```

保留现有：

```text
document_chunk.document_id -> document.id
```

即可明确表达：

```text
Chunk 属于某个版本
Embedding 属于某个版本
```

V6 继续保留：

```text
embedding_model
embedding_dimension
embedding_status
```

如果未来把 `document` 拆成逻辑文档和版本两层，再增加：

```text
document_chunk.document_version_id
```

不建议现在为了命名统一而迁移 24 个历史 Chunk 和所有引用。

### 5.4 document_approval

审核动作与意见记录，append-only。

```sql
document_approval (
    id                  BIGSERIAL PRIMARY KEY,
    tenant_id           BIGINT NOT NULL,
    document_group_id   BIGINT NOT NULL,
    document_id         BIGINT NOT NULL,
    action              VARCHAR(20) NOT NULL,
    from_status         VARCHAR(30) NOT NULL,
    to_status           VARCHAR(30) NOT NULL,
    actor_id            BIGINT NOT NULL,
    comment             TEXT,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT ck_document_approval_action
        CHECK (action IN (
            'SUBMIT',
            'WITHDRAW',
            'APPROVE',
            'REJECT',
            'RESUBMIT'
        )),
    CONSTRAINT fk_document_approval_document
        FOREIGN KEY (document_id, tenant_id)
        REFERENCES document(id, tenant_id),
    CONSTRAINT fk_document_approval_group
        FOREIGN KEY (document_group_id, tenant_id)
        REFERENCES document_group(id, tenant_id)
);
```

索引：

```sql
CREATE INDEX idx_document_approval_document
    ON document_approval (tenant_id, document_id, created_at);

CREATE INDEX idx_document_approval_group
    ON document_approval (tenant_id, document_group_id, created_at);
```

第一版只支持**单级、单人审核**：

```text
一个版本同一时间只有一个 PENDING_APPROVAL
一次 approve/reject 即结束本轮
```

不实现：

- 多级会签；
- 或签/会签；
- 部门负责人自动路由；
- 代理审批。

表结构保留多条记录，未来可扩展多审核人，但不要在首版引入复杂工作流引擎。

### 5.5 document_lifecycle_event

发布、失效、归档、恢复、删除等生命周期事件。

```sql
document_lifecycle_event (
    id                  BIGSERIAL PRIMARY KEY,
    tenant_id           BIGINT NOT NULL,
    document_group_id   BIGINT NOT NULL,
    document_id         BIGINT,
    event_type          VARCHAR(30) NOT NULL,
    from_status         VARCHAR(30),
    to_status           VARCHAR(30),
    actor_id            BIGINT,
    comment             TEXT,
    metadata            JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT ck_document_lifecycle_event_type
        CHECK (event_type IN (
            'PUBLISH',
            'SUPERSEDE',
            'EXPIRE',
            'ARCHIVE',
            'RESTORE',
            'SOFT_DELETE'
        ))
);
```

索引：

```sql
CREATE INDEX idx_document_lifecycle_group
    ON document_lifecycle_event (tenant_id, document_group_id, created_at);

CREATE INDEX idx_document_lifecycle_document
    ON document_lifecycle_event (tenant_id, document_id, created_at);
```

审计记录不提供修改和删除 API。

### 5.6 document_category

建议第一版做**知识库级分类树**，不做全租户共享分类。

```sql
document_category (
    id                  BIGSERIAL PRIMARY KEY,
    tenant_id           BIGINT NOT NULL,
    knowledge_base_id   BIGINT NOT NULL,
    parent_id           BIGINT,
    name                VARCHAR(80) NOT NULL,
    sort_order          INTEGER NOT NULL DEFAULT 0,
    status              VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at          TIMESTAMPTZ,

    CONSTRAINT fk_document_category_kb
        FOREIGN KEY (knowledge_base_id, tenant_id)
        REFERENCES knowledge_base(id, tenant_id),
    CONSTRAINT fk_document_category_parent
        FOREIGN KEY (parent_id, tenant_id)
        REFERENCES document_category(id, tenant_id),
    CONSTRAINT ck_document_category_status
        CHECK (status IN ('ACTIVE', 'DISABLED'))
);
```

唯一索引注意 `parent_id IS NULL`：

```sql
CREATE UNIQUE INDEX uk_document_category_name
    ON document_category (
        tenant_id,
        knowledge_base_id,
        coalesce(parent_id, 0),
        lower(name)
    )
    WHERE deleted_at IS NULL;
```

服务层限制：

- 最大深度 3 层；
- 同一 KB 内不能循环引用；
- 分类删除前必须先迁移或清空文档分类。

### 5.7 document_tag 与关系表

```sql
document_tag (
    id                  BIGSERIAL PRIMARY KEY,
    tenant_id           BIGINT NOT NULL,
    knowledge_base_id   BIGINT NOT NULL,
    name                VARCHAR(40) NOT NULL,
    color               VARCHAR(20),
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at          TIMESTAMPTZ,

    CONSTRAINT fk_document_tag_kb
        FOREIGN KEY (knowledge_base_id, tenant_id)
        REFERENCES knowledge_base(id, tenant_id)
);

CREATE UNIQUE INDEX uk_document_tag_name
    ON document_tag (tenant_id, knowledge_base_id, lower(name))
    WHERE deleted_at IS NULL;

CREATE TABLE document_tag_relation (
    id                  BIGSERIAL PRIMARY KEY,
    tenant_id           BIGINT NOT NULL,
    document_group_id   BIGINT NOT NULL,
    tag_id              BIGINT NOT NULL,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT uk_document_tag_relation
        UNIQUE (tenant_id, document_group_id, tag_id),
    CONSTRAINT fk_document_tag_relation_group
        FOREIGN KEY (document_group_id, tenant_id)
        REFERENCES document_group(id, tenant_id)
        ON DELETE CASCADE,
    CONSTRAINT fk_document_tag_relation_tag
        FOREIGN KEY (tag_id, tenant_id)
        REFERENCES document_tag(id, tenant_id)
        ON DELETE CASCADE
);
```

分类和标签挂在**逻辑文档 group** 上，所有版本共享。

### 5.8 软删除策略

新增：

```text
document_group.deleted_at
document.deleted_at
document_category.deleted_at
document_tag.deleted_at
```

规则：

- API 删除默认软删除；
- 软删除不删除 `document_chunk`；
- 软删除不删除 storage 文件；
- 软删除后 RAG 不检索；
- 历史引用 `chat_source` 保留；
- 物理清理必须由独立保留策略任务执行，不能放在普通删除接口。

当前 `DocumentService.delete` 是物理删除并删除 storage，这是设计必须改变的地方。

### 5.9 历史数据回填

V7 建议执行（不在本阶段执行）：

1. 为每个现有 `document` 建一个 `document_group`；
2. `group.title = document.file_name`；
3. 现有文档 `document_group_id = group.id`；
4. `version_number = 1`；
5. `lifecycle_status = 'PUBLISHED'`；
6. `published_at = coalesce(processed_at, created_at)`；
7. `group.current_published_version_id = document.id`；
8. 现有 `document_chunk` 不变。

这样：

- 历史文档保持可检索；
- 旧 Chunk 仍关联原 document；
- 不出现部署后检索突然为空。

---

## 6. API 设计

遵循现有风格：

```text
/api/v1
ApiResponse<T>
PageResponse<T>
X-Tenant-Id
Bearer JWT
@PreAuthorize
```

### 6.1 文档组 / 版本

| Method | URL | 说明 | 权限 | 状态限制 |
|---|---|---|---|---|
| GET | `/knowledge-bases/{kbId}/documents` | 逻辑文档列表，支持生命周期/分类/标签过滤 | knowledge:read + ACL | 默认只返回当前逻辑文档 |
| POST | `/knowledge-bases/{kbId}/documents` | 新建逻辑文档 + v1 | document:manage | KB 可管理 |
| GET | `/document-groups/{groupId}` | 逻辑文档详情 | knowledge:read + ACL | 无 |
| GET | `/document-groups/{groupId}/versions` | 版本历史 | knowledge:read + ACL | 无 |
| POST | `/document-groups/{groupId}/versions` | 上传新版本 | document:manage | 无活动草稿 |
| GET | `/document-groups/{groupId}/versions/{versionId}` | 版本详情 | knowledge:read + ACL | 必须属于 group |
| POST | `/document-groups/{groupId}/versions/{versionId}/restore` | 回滚到历史版本 | document:publish | 目标版本可发布 |
| GET | `/document-groups/{groupId}/approvals` | 审批记录 | knowledge:read + ACL | 无 |
| GET | `/document-groups/{groupId}/activity` | 生命周期事件 | knowledge:read + ACL | 无 |

现有 `GET /documents/{documentId}` 保留，返回版本详情，并补充：

```text
groupId
versionNumber
lifecycleStatus
isCurrentPublished
approvalStatus
category
tags
expiresAt
```

### 6.2 审批动作

| Method | URL | Body | 权限 | 错误 |
|---|---|---|---|---|
| POST | `/documents/{documentId}/submit` | `{comment?}` | document:manage | 非 DRAFT/REJECTED -> 409；未 COMPLETED -> 409 |
| POST | `/documents/{documentId}/withdraw` | `{comment?}` | 提交人/document:manage | 非 PENDING -> 409 |
| POST | `/documents/{documentId}/approve` | `{comment?}` | document:review | 自己创建 -> 403；非 PENDING -> 409 |
| POST | `/documents/{documentId}/reject` | `{comment}` | document:review | comment 空 -> 422；非 PENDING -> 409 |
| POST | `/documents/{documentId}/publish` | `{comment?}` | document:publish | 非 APPROVED -> 409；Chunk 不完整 -> 409 |

所有动作返回最新 `DocumentVersionVO`，并附带 `approval` 或 `event` 记录。

### 6.3 失效、归档、恢复

| Method | URL | 说明 | 权限 | 状态限制 |
|---|---|---|---|---|
| POST | `/documents/{documentId}/expire` | 主动失效 | document:manage | PUBLISHED |
| POST | `/document-groups/{groupId}/archive` | 归档逻辑文档 | admin | 非处理中 |
| POST | `/document-groups/{groupId}/restore` | 恢复归档文档 | admin | ARCHIVED |
| DELETE | `/document-groups/{groupId}` | 软删除 | admin | 非处理中 |

`DELETE /documents/{documentId}` 建议保留兼容，但改为：

- 仅对 DRAFT/REJECTED/FAILED 版本允许；
- 内部软删除版本；
- 不物理删除 Chunk。

### 6.4 分类和标签

| Method | URL | 说明 | 权限 |
|---|---|---|---|
| GET | `/knowledge-bases/{kbId}/categories` | 分类树 | knowledge:read |
| POST | `/knowledge-bases/{kbId}/categories` | 新建分类 | knowledge:manage |
| PUT | `/categories/{categoryId}` | 修改名称/父级/排序 | knowledge:manage |
| DELETE | `/categories/{categoryId}` | 软删除分类 | knowledge:manage |
| GET | `/knowledge-bases/{kbId}/tags` | 标签列表 | knowledge:read |
| POST | `/knowledge-bases/{kbId}/tags` | 新建标签 | knowledge:manage |
| PUT | `/tags/{tagId}` | 修改标签 | knowledge:manage |
| DELETE | `/tags/{tagId}` | 软删除标签 | knowledge:manage |
| PUT | `/document-groups/{groupId}/classification` | 设置分类和标签 | document:manage |

请求示例：

```json
{
  "categoryId": 12,
  "tagIds": [3, 7]
}
```

### 6.5 列表过滤

`GET /knowledge-bases/{kbId}/documents` 新增：

```text
lifecycleStatus
categoryId
tagId
currentOnly
keyword
page
size
```

服务端过滤，不能只靠前端。

### 6.6 错误约定

```text
400 参数错误
403 无权限 / 审核自己的文档
404 文档/版本/分类不存在
409 状态不允许 / 并发冲突 / 已有活动草稿
422 审核意见缺失、分类层级非法
```

---

## 7. 前端设计

### 7.1 文档列表

当前 `DocumentListView.vue` 的表格增加：

```text
生命周期
当前版本号
分类
标签
```

示例：

```text
草稿 v3
待审核 v3
已发布 v2（当前）
已失效 v2
已归档 v1
```

保留现有：

```text
流水线阶段
失败重试
删除
```

新增筛选：

```text
生命周期
分类
标签
当前版本/全部版本
```

`DocumentFile` 类型扩展：

```text
groupId
versionNumber
lifecycleStatus
lifecycleLabel
isCurrentPublished
category
tags
expiresAt
```

### 7.2 文档详情抽屉

`DocumentDrawer.vue` 从单页改为 Tab：

```text
概览
版本历史
审批记录
生命周期事件
```

概览保留：

- 流水线；
- 文件信息；
- Chunk；
- 错误诊断。

新增：

- 当前生命周期状态；
- 当前发布版本；
- 提交审核按钮；
- 发布/失效/归档按钮；
- 回滚版本按钮。

按钮必须按权限和后端返回的 `allowedActions` 显示，但后端仍要二次校验。

### 7.3 版本历史

表格：

```text
版本号
文件名
上传人
上传时间
流水线状态
生命周期
审核人
发布时间
操作（查看/回滚）
```

当前发布版本高亮。

### 7.4 审批中心

新增路由：

```text
/approvals
```

侧边栏增加：

```text
待我审核
```

列表字段：

```text
文档名
知识库
版本
提交人
提交时间
状态
操作（通过/驳回）
```

审批弹窗：

- 通过意见可选；
- 驳回意见必填；
- 不允许显示自己创建的文档的“通过”按钮。

### 7.5 分类和标签

知识库详情增加：

```text
分类管理
标签管理
```

上传/新版本弹窗增加：

```text
分类选择
标签多选
```

文档列表顶部增加分类/标签筛选。

复用现有：

```text
Element Plus
PageHeader
EmptyState
UploadDialog
DocumentDrawer
现有 API 封装
```

不重新设计整体 UI。

---

## 8. RAG 联动方案

### 8.1 检索资格

只有同时满足以下条件的 Chunk 可参与 RAG：

```text
c.tenant_id = 当前租户
c.knowledge_base_id IN 可读 kbIds
kb.status = READY
d.status = COMPLETED
d.deleted_at IS NULL
d.lifecycle_status = PUBLISHED
g.deleted_at IS NULL
g.status = ACTIVE
g.current_published_version_id = d.id
c.embedding_model = 当前 Provider
c.embedding_dimension = 当前 Provider 维度
c.embedding_status = READY
c.embedding IS NOT NULL
```

SQL 结构：

```sql
FROM document_chunk c
JOIN document d
  ON d.id = c.document_id
 AND d.tenant_id = c.tenant_id
JOIN document_group g
  ON g.id = d.document_group_id
 AND g.tenant_id = d.tenant_id
JOIN knowledge_base kb
  ON kb.id = c.knowledge_base_id
 AND kb.tenant_id = c.tenant_id
WHERE g.current_published_version_id = d.id
  AND d.lifecycle_status = 'PUBLISHED'
  AND d.status = 'COMPLETED'
  AND d.deleted_at IS NULL
  AND g.deleted_at IS NULL
```

### 8.2 各类文档是否参与

| 状态 | 参与 RAG |
|---|---|
| DRAFT | 否 |
| PENDING_APPROVAL | 否 |
| APPROVED | 否 |
| REJECTED | 否 |
| PUBLISHED + current | 是 |
| PUBLISHED 但非 current | 否（正常情况下应为 SUPERSEDED） |
| SUPERSEDED | 否 |
| EXPIRED | 否 |
| ARCHIVED | 否 |
| 软删除 | 否 |

### 8.3 新版本发布

```text
新版本处理完成但未发布
-> 旧版本仍 current
-> 新版本不进 RAG
-> 发布事务切换 current
-> 旧版本立即退出
```

### 8.4 新版本 Embedding 失败

```text
新版本 status=FAILED
group.current_published_version_id 不变
旧版本继续可检索
新版本 Chunk 不删除，供诊断
```

### 8.5 回滚

```text
group.current_published_version_id = 目标历史版本
当前版本 -> SUPERSEDED
目标版本 -> PUBLISHED
```

不重新 Embedding。  
如果目标版本 Chunk 不完整，必须拒绝回滚，不能用旧向量“凑合”。

### 8.6 失效和归档

主动/到期失效：

```text
document.lifecycle_status = EXPIRED
group.current_published_version_id = NULL
```

归档：

```text
group.status = ARCHIVED
group.current_published_version_id = NULL
```

两种情况都不删除 Chunk。  
RAG 因 `current_published_version_id` 为空而不再命中。

### 8.7 为什么不能只在 Java 过滤

如果只在 Java 里过滤，SQL 仍可能返回草稿/旧版本 Chunk，存在：

- 召回错误；
- 引用错误；
- 多租户/ACL 之后再次泄露；
- 旧版本和新版本混合。

因此过滤必须在数据库查询中完成。

---

## 9. 权限和安全方案

### 9.1 新增权限

```text
DOCUMENT_REVIEW  document:review
DOCUMENT_PUBLISH document:publish
```

建议角色映射：

```text
OWNER      review + publish
ADMIN      review + publish
KNOWLEDGE_MANAGER  submit/manage，不默认 review/publish
MEMBER     无
```

首版不实现“部门负责人审核”，原因：

- 当前系统没有部门负责人字段；
- 只有成员所属部门，没有部门审批人；
- 强行用 `departmentId` 推断会引入隐式权限。

未来可以增加：

```text
department.reviewer_user_id
或 kb.reviewer_user_id
```

### 9.2 防止审核自己的文档

服务层强制：

```text
reviewer.userId != document.created_by
```

OWNER/ADMIN 也不能自审。  
如果创建人是唯一管理员，需要另一个 ADMIN/OWNER 审核，或调整角色。

### 9.3 越权发布

发布接口必须：

- `document:publish`；
- 知识库可读/可管理；
- 版本状态 `APPROVED`；
- `status=COMPLETED`；
- 所有 Chunk `READY`；
- `embedding_model/dimension` 与当前 Provider 一致；
- 版本属于当前租户和 group。

不能通过普通 `PUT /documents/{id}` 修改 `lifecycle_status` 绕过。

### 9.4 跨租户

所有表使用复合外键：

```text
(tenant_id, id)
```

所有查询带 `tenant_id`。  
group / version / category / tag 的 API 都要先按 tenant 查，再做 ACL。

### 9.5 审批并发

版本行增加：

```text
lock_version
```

审核更新使用：

```sql
UPDATE document
SET lifecycle_status = 'APPROVED',
    lock_version = lock_version + 1
WHERE id = ?
  AND tenant_id = ?
  AND lifecycle_status = 'PENDING_APPROVAL'
  AND lock_version = ?
```

更新 0 行 -> 409，提示已被其他人处理。

### 9.6 发布并发

发布事务：

```text
SELECT group FOR UPDATE
校验 group 当前指针
校验目标版本
更新目标版本 PUBLISHED
更新旧版本 SUPERSEDED
更新 group.current_published_version_id
写生命周期事件
```

同一 group 的发布必须串行。

### 9.7 重复操作

- 重复提交：状态已不是 DRAFT/REJECTED -> 409；
- 重复审核：状态已不是 PENDING -> 409；
- 重复发布：已是 current -> 返回当前状态或 409；
- 重复归档：已 ARCHIVED -> 409；
- 已过期版本重复发布：需要重新审批或显式回滚。

---

## 10. 并发与一致性方案

### 10.1 版本号并发

上传新版本：

```sql
SELECT * FROM document_group
WHERE id = ? AND tenant_id = ?
FOR UPDATE;
```

然后：

```text
version_number = max(version_number) + 1
```

并依赖唯一索引：

```text
(document_group_id, version_number)
```

冲突时返回 409，由客户端重试。

### 10.2 同一逻辑文档只允许一个活动草稿

活动草稿定义：

```text
lifecycle_status IN ('DRAFT', 'PENDING_APPROVAL', 'APPROVED')
AND deleted_at IS NULL
```

存在时：

```text
POST /document-groups/{groupId}/versions -> 409
```

避免多个未完成版本同时竞争发布。

### 10.3 发布事务一致性

```text
BEGIN
  lock group
  verify target version status/approved/chunks
  verify current version
  update target -> PUBLISHED
  update old -> SUPERSEDED
  update group pointer
  insert lifecycle event
COMMIT
```

任何一步失败回滚，旧指针不变。

### 10.4 失效任务

调度任务：

```text
SELECT versions
WHERE lifecycle_status='PUBLISHED'
  AND expires_at <= now()
FOR UPDATE SKIP LOCKED
```

逐条：

```text
version -> EXPIRED
if group.current_published_version_id = version.id
  group.current_published_version_id = NULL
insert event
```

可重复执行：已不是 PUBLISHED 的版本跳过。

### 10.5 失败恢复

- 新版本处理失败：不影响 current；
- 发布事务失败：指针不变；
- 审核并发失败：409；
- 归档失败：状态不变；
- 过期任务重复执行：幂等。

---

## 11. 分阶段实施计划

> 重要安全顺序：**RAG 生命周期过滤不能晚于第一次允许 DRAFT 版本进入数据库的发布。**  
> 如果 Phase 2 就允许新版本以 DRAFT 存在，Phase 2 必须同时上线 SQL 过滤；不能等到 Phase 5 才补。

### Phase 1：文档版本管理基础

数据库：

```text
V7
document_group
document.document_group_id / version_number /
lifecycle_status / lock_version /
submitted_at / approved_at / published_at /
expires_at / archived_at / deleted_at
软删除字段
```

历史回填：

```text
每个 document -> 一个 group
version_number=1
lifecycle_status=PUBLISHED
current_published_version_id=document.id
```

后端：

```text
DocumentGroup entity / mapper
DocumentVersion 查询
DocumentGroupService
Document list 按 group 聚合
版本历史查询
```

前端：

```text
DocumentListView 显示版本号/生命周期
DocumentDrawer 增加版本历史只读 Tab
```

API：

```text
GET /document-groups/{groupId}
GET /document-groups/{groupId}/versions
GET /document-groups/{groupId}/versions/{versionId}
```

本阶段不开放新版本上传，避免 DRAFT 版本在无审批/无 RAG 过滤时泄漏。

验收：

```text
现有文档仍可检索
历史版本可查看
141+ 测试通过
```

风险：

- 历史回填必须保证 current 指针正确；
- 列表从 version 变 group 后分页语义变化。

### Phase 2：审批流程 + RAG 生命周期过滤

数据库：

```text
document_approval
lifecycle 状态约束
DOCUMENT_REVIEW 权限
```

后端：

```text
submit / withdraw / approve / reject
自审阻止
lock_version 并发控制
DocumentPipelineService 不改变处理逻辑
RagRetriever 增加 group + PUBLISHED + current 指针过滤
```

前端：

```text
文档详情审批 Tab
待审核列表
审核通过/驳回弹窗
```

API：

```text
POST /documents/{id}/submit
POST /documents/{id}/withdraw
POST /documents/{id}/approve
POST /documents/{id}/reject
GET /document-groups/{groupId}/approvals
```

关键：

```text
只有 PUBLISHED + current 可被检索
DRAFT / PENDING / APPROVED / REJECTED 不可检索
```

验收：

```text
草稿不泄漏
历史 PUBLISHED 仍可检索
审核并发 409
自审 403
```

### Phase 3：发布、失效、归档、回滚

数据库：

```text
document_lifecycle_event
EXPIRED / ARCHIVED / SUPERSEDED 约束
```

后端：

```text
publish
expire
archive
restore
version rollback
expiry scheduler
```

前端：

```text
发布/失效/归档/回滚按钮
生命周期事件 Tab
```

API：

```text
POST /documents/{id}/publish
POST /documents/{id}/expire
POST /document-groups/{groupId}/archive
POST /document-groups/{groupId}/restore
POST /document-groups/{groupId}/versions/{versionId}/restore
```

验收：

```text
发布切换原子
旧版本立即退出
回滚不重新 Embedding
失效/归档不删 Chunk
```

### Phase 4：分类和标签

数据库：

```text
document_category
document_tag
document_tag_relation
document_group.category_id
```

后端：

```text
分类树 CRUD
标签 CRUD
group 分类/标签更新
列表服务端过滤
```

前端：

```text
分类管理
标签管理
文档列表筛选
上传/版本弹窗分类标签
```

验收：

```text
跨知识库分类隔离
标签唯一
分类层级合法
```

### Phase 5：RAG 生命周期联动验证

> 若 Phase 2 已上线 SQL 过滤，本阶段主要是补边界测试和真实 E2E，不是首次引入过滤。

测试：

```text
DRAFT 不召回
PENDING 不召回
APPROVED 不召回
PUBLISHED current 召回
SUPERSEDED 不召回
EXPIRED 不召回
ARCHIVED 不召回
新版本发布后旧版本不召回
新版本 Embedding 失败旧版本继续召回
回滚后目标版本召回
```

同时保持：

```text
tenant_id
ACL
V6 embedding_model
embedding_dimension
embedding_status READY
Rerank
Citation
```

### Phase 6：前端完整化和回归

前端：

```text
审批中心
分类/标签管理
生命周期操作反馈
版本历史
待审核列表
```

测试：

```text
全量 mvn test
前端 type-check/build
真实 Gemini 抽样（仅手工/独立 profile）
ACL/租户/并发/状态机
```

---

## 12. 测试方案

### 12.1 状态机单元测试

- 每条合法流转；
- 每条非法流转；
- 自审拒绝；
- 缺意见驳回；
- 重复提交；
- 重复发布；
- 并发审核；
- 过期版本恢复限制。

### 12.2 版本集成测试

- 初始版本 v1；
- 上传 v2；
- v2 处理失败时 v1 仍 current；
- v2 成功但未发布时 v1 仍 current；
- 发布 v2 后 v1 `SUPERSEDED`；
- 回滚 v1 后 v2 `SUPERSEDED`；
- 版本号唯一/并发。

### 12.3 RAG 隔离测试

使用真实数据库和 V6 过滤：

- 只召回 current published；
- 草稿/待审/已驳回不召回；
- 旧版本不召回；
- 失效/归档不召回；
- 跨租户不召回；
- 部门 ACL 仍生效；
- embedding_model/dimension 隔离仍生效；
- 非 READY Chunk 不召回。

### 12.4 后端 API 测试

- 每个命令的状态码；
- 403 越权；
- 409 状态冲突；
- 404 跨租户 ID；
- 422 非法分类/意见；
- 列表服务端过滤；
- 软删除后列表/检索/详情行为。

### 12.5 前端测试

- 文档列表生命周期标签；
- 版本历史展开；
- 审批按钮权限；
- 审核弹窗意见校验；
- 分类/标签筛选；
- 发布/归档确认；
- 错误反馈。

### 12.6 回归

```text
原有 141 项测试
Chat/RAG/Rerank
ACL/Tenant
V6 migration
Spring AI Demo 不回归
普通 mvn test 不依赖真实 Gemini
```

---

## 13. 风险和待决策事项

### 13.1 待决策

1. **审核人范围**
   - 推荐首版仅 OWNER/ADMIN 审核；
   - 是否允许 KNOWLEDGE_MANAGER 审核？
   - 是否引入部门负责人？当前数据模型没有部门负责人字段。

2. **是否禁止自审**
   - 推荐禁止；
   - 如果租户只有一个 OWNER，需要新增第二个管理员才能发布，需产品确认。

3. **发布权限**
   - 推荐新增 `document:publish`；
   - 是否允许 KNOWLEDGE_MANAGER 发布？

4. **初始上传是否默认 DRAFT**
   - 推荐是；
   - 但这会改变现有“上传完成即可检索”的行为，需要迁移/开关。

5. **是否允许 APPROVED 直接发布**
   - 推荐发布是独立动作，不自动发布。

6. **分类作用域**
   - 推荐 KB 级分类/标签；
   - 是否需要租户级共享分类？

7. **删除策略**
   - 推荐软删除 + 独立保留清理；
   - 物理删除时间窗口和保留期限待定。

8. **版本回滚是否需要重新审批**
   - 推荐历史已审批版本可直接回滚；
   - 若目标版本已过期，推荐重新审批。

### 13.2 主要风险

- **当前 `document` 语义变化**：从“文档”变成“版本”，所有列表/统计/引用需要同步调整。
- **历史回填错误**：如果 group/current 指针回填错误，历史文档会突然不可检索。
- **RAG 过滤上线顺序**：如果先允许 DRAFT 版本入库、后补 SQL 过滤，会短暂泄漏草稿。
- **物理删除**：当前删除会级联删 Chunk；生命周期要求改为软删除，需兼容现有 API。
- **前端列表聚合**：当前按 document 版本列出，改为 group 后分页、计数、搜索语义都会变化。
- **审批并发**：必须用 `lock_version` 或行锁，不能只判断状态后直接更新。
- **发布事务**：current 指针切换、版本状态、事件必须同事务。
- **多租户**：所有新表必须复合 tenant 外键，不能只靠应用过滤。
- **旧版本存储**：版本和文件会增长，需要保留策略和存储配额。
- **V6 迁移任务**：迁移期间文档更新、版本发布要避免和 embedding migration 并发写同一 KB。

### 13.3 建议不做的过度设计

第一版不做：

- 多级会签；
- 任意工作流引擎；
- 部门负责人自动路由；
- 文档内容在线协同编辑；
- 跨知识库共享分类；
- 物理删除历史版本；
- 修改 V6 或 Spring AI 链路。

---

## 14. 推荐结论

```text
第一版采用：
document_group（逻辑文档）
+ document（版本记录）
+ document_approval（审批）
+ document_lifecycle_event（生命周期审计）
+ document_category / document_tag / document_tag_relation
+ document_chunk 继续通过 document_id 关联版本
```

核心原则：

```text
处理完成 != 审核通过 != 正式发布 != 可检索
```

RAG 只查：

```text
PUBLISHED + current_published_version_id
+ COMPLETED + V6 READY + ACL + tenant
```

本阶段只输出设计，不修改代码、Vue、pom.xml、Flyway 或数据库。  
**完成，等待人工审核，不自动进入编码阶段。**

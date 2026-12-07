# Phase 3 实施报告：知识库、文档与七阶段流水线

> 日期：2026-12-05  
> 状态：已完成，84 个测试通过，真实 HTTP 流水线验证通过  
> 不包含：向量检索 API、RAG/Chat、Rerank（Phase 4+）

---

## 1. 交付能力

| 能力 | 状态 |
| --- | --- |
| 知识库列表/创建/详情/修改/删除 | ✅ |
| `ALL / DEPARTMENT / ADMIN` ACL | ✅ |
| 部门 ACL | ✅ |
| Embedding 模型信息 | ✅ |
| 重建索引任务 | ✅ |
| 文档上传/列表/详情/状态/重试/删除 | ✅ |
| PDF / DOCX / DOC / TXT 解析 | ✅ |
| 字符切片 + overlap | ✅ |
| 七阶段异步流水线 | ✅ |
| local-hash / OpenAI-compatible Embedding | ✅ |
| pgvector 向量写入 | ✅ |
| 失败诊断、退避、重试、超时恢复 | ✅ |
| 跨租户隔离 | ✅ |

---

## 2. 数据库

未新增 V4，复用：

```text
knowledge_base
knowledge_base_department
document
document_chunk
document_task
```

V1 的复合租户外键和 `document_chunk.embedding vector(768)` 直接满足本期需求。

七阶段：

```text
UPLOAD → SAVE → PARSE → CHUNK → EMBEDDING → INDEX → DONE
```

状态：

```text
PENDING → PROCESSING → COMPLETED
                     ↘ FAILED
```

---

## 3. API

### 知识库

```text
GET    /api/v1/knowledge-bases
POST   /api/v1/knowledge-bases
GET    /api/v1/knowledge-bases/{knowledgeBaseId}
PUT    /api/v1/knowledge-bases/{knowledgeBaseId}
DELETE /api/v1/knowledge-bases/{knowledgeBaseId}
POST   /api/v1/knowledge-bases/{knowledgeBaseId}/reindex
GET    /api/v1/knowledge-bases/embedding-models
```

### 文档

```text
GET    /api/v1/knowledge-bases/{knowledgeBaseId}/documents
POST   /api/v1/knowledge-bases/{knowledgeBaseId}/documents
GET    /api/v1/documents/{documentId}
GET    /api/v1/documents/{documentId}/status
POST   /api/v1/documents/{documentId}/retry
DELETE /api/v1/documents/{documentId}
```

上传使用 `multipart/form-data`，限制 50MB，支持 PDF/DOCX/DOC/TXT。

---

## 4. ACL

- OWNER/ADMIN：租户内全部知识库；
- `ALL`：所有有效成员；
- `DEPARTMENT`：成员 `department_id` 在 `knowledge_base_department` 中；
- `ADMIN`：仅 OWNER/ADMIN；
- 创建/修改：`knowledge:manage`；
- 删除/重建：OWNER/ADMIN；
- 文档上传/重试/删除：`document:manage`；
- 跨租户 kbId/documentId 返回 404。

---

## 5. 处理流水线

### 上传

1. 校验 ACL 与角色；
2. 校验扩展名、MIME、大小；
3. 写入 `./data/uploads/tenant-{id}/kb-{id}/...`；
4. 计算 SHA-256；
5. 插入 `document`（PENDING/UPLOAD）；
6. 插入 `document_task`。

### Worker

- `@Scheduled` 轮询；
- `FOR UPDATE SKIP LOCKED` 领取；
- 单实例 worker id + `locked_at`；
- 10 分钟超时任务自动回队；
- 失败指数退避；
- 达到最大次数标记 FAILED。

### 解析与切片

- PDFBox：按页；
- POI XWPF：DOCX；
- POI HWPF：DOC；
- UTF-8：TXT；
- 最大 500 页 / 200 万字符；
- chunkSize 默认 512，overlap 默认 64；
- 切片保留页码。

### Embedding

- `local-hash-768`：dev/test，确定性、非语义；
- OpenAI-compatible `/embeddings`：生产可配置；
- 维度必须等于 768；
- 批量写入 `document_chunk.embedding`。

---

## 6. 文件清单

新增主要文件：

```text
com/knowflow/knowledge/...
com/knowflow/document/...
com/knowflow/storage/...
com/knowflow/embedding/...

docs/PHASE-03-DESIGN.md
docs/PHASE-03.md
docs/postman/KnowFlow-AI-Phase3.postman_collection.json
docs/postman/README.md
```

修改：

```text
pom.xml
application.yml
application-test.yml
KnowFlowApplication.java
KnowFlowProperties.java
OpenApiDocumentationTest.java
API-CONVENTIONS.md
README.md
```

---

## 7. 测试

实际执行：

```text
mvn test
Tests run: 84, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

```text
mvn package
Tests run: 84, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

新增 16 个测试：

- 知识库 CRUD、重名、ALL/ADMIN/DEPARTMENT ACL、跨租户；
- 文档 TXT 全流水线、向量落库；
- 不支持文件、坏 PDF 失败与重试、删除；
- TXT/DOCX/PDF 解析；
- 切片 overlap / 上限；
- 存储路径穿越/校验和；
- OpenAPI 26 个路径。

---

## 8. 实际 HTTP 验证

真实 jar + 开发库：

```text
register=200 tenant=12 kb=1 upload=200 doc=1 status=PENDING
final=COMPLETED stage=DONE progress=100 chunks=18 error=
chunks/embedded=18|18
list=200 total=1
deleted document
```

后端进程已停止，开发库用户/租户/知识库/文档/切片/任务均为 0 行。

---

## 9. 已知边界

1. `local-hash` 向量无语义，仅用于开发/测试；生产必须配置 OpenAI-compatible Provider。
2. DOCX/DOC 页码为近似值；PDF 按真实页。
3. 本地文件存储，未接对象存储。
4. 无上传病毒扫描、配额、总存储限制。
5. 无向量检索 API、RAG、Rerank。
6. 单实例 DB Worker；多实例可通过 `SKIP LOCKED` 扩展，但尚未做分布式调度指标。
7. 前端知识库/文档页面仍默认 Mock；真实接口对接留到 Phase 4/联调阶段。
8. 未做文档在线预览。

---

## 10. 下一步

Phase 4：向量检索、RAG 上下文、引用、Chat/SSE。

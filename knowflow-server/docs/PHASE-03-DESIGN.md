# Phase 3 设计：知识库、文档与七阶段流水线

> 状态：已确认并实现（详见 `PHASE-03.md`）  
> 依赖：Phase 2 已完成（68 个测试通过）  
> 目标：知识库 CRUD/ACL、文档上传、七阶段异步处理、pgvector 切片落库  
> 不包含：RAG 检索问答、LLM 生成、应用编排、用量统计（Phase 4+）

---

## 1. 范围

### 本期实现

- 知识库列表/创建/详情/修改/删除；
- 知识库可见性：`ALL / DEPARTMENT / ADMIN`；
- 部门 ACL；
- 文档上传、列表、详情、状态轮询、重试、删除；
- 七阶段流水线：UPLOAD → SAVE → PARSE → CHUNK → EMBEDDING → INDEX → DONE；
- PDF / DOCX / DOC / TXT 解析；
- 字符切片与 overlap；
- Embedding Provider 抽象；
- `document_chunk` 落库与 pgvector 向量写入；
- 数据库任务队列与后台 Worker；
- 失败诊断、重试、租户隔离；
- Swagger/Postman/测试/文档。

### 不实现

- 向量检索 API、Chat/RAG、Rerank；
- AI 应用绑定；
- 用量统计；
- 对象存储（本期使用本地受控目录）；
- 部门树修改/删除；
- 文档在线预览。

---

## 2. 关键决策

| 决策 | 方案 | 理由 |
| --- | --- | --- |
| 是否新增迁移 | **不新增 V4** | 现有 `knowledge_base`、`knowledge_base_department`、`document`、`document_chunk`、`document_task` 已满足 |
| 处理方式 | **数据库任务队列 + 异步 Worker** | 上传快速返回；可重试；后续可迁移 RabbitMQ |
| 文件存储 | **本地受控目录 + StorageService 接口** | 当前无对象存储；接口保留替换能力 |
| 解析 | PDFBox + Apache POI | 覆盖 PDF/DOCX/DOC/TXT |
| Embedding | **可插拔 Provider** | 无真实模型 Key 时仍可完成流水线 |
| 开发默认 Embedding | **local-hash，768 维** | 仅用于本地/测试；明确非语义 |
| 生产 Embedding | **OpenAI-compatible HTTP Provider** | 通过环境变量配置 |
| ACL | Service 统一判定，SQL 只做租户过滤 | 避免 ACL 条件散落 |
| 前端 | 后端接口稳定后再接知识库/文档页面 | 当前前端仍默认 Mock |

---

## 3. 数据库

沿用 V1/V2/V3，不新增 V4。

### 使用表

```text
knowledge_base
knowledge_base_department
document
document_chunk
document_task
sys_department
sys_tenant_member
```

### 关键约束

- `knowledge_base (tenant_id, lower(name))` 唯一；
- `knowledge_base_department (knowledge_base_id, department_id)` 唯一；
- `document (knowledge_base_id, tenant_id)` 复合外键；
- `document_chunk (document_id, tenant_id)` 与 `(knowledge_base_id, tenant_id)` 复合外键；
- `document_chunk.embedding vector(768)`；
- `document_task` 使用 `FOR UPDATE SKIP LOCKED` 抢占；
- 所有查询强制 `tenant_id`。

---

## 4. API 设计

所有接口需要 `Authorization` 与 `X-Tenant-Id`。

### 知识库

| 方法 | 路径 | 权限 |
| --- | --- | --- |
| GET | `/api/v1/knowledge-bases` | `knowledge:read` |
| POST | `/api/v1/knowledge-bases` | `knowledge:manage` |
| GET | `/api/v1/knowledge-bases/{kbId}` | `knowledge:read` + ACL |
| PUT | `/api/v1/knowledge-bases/{kbId}` | `knowledge:manage` + ACL |
| DELETE | `/api/v1/knowledge-bases/{kbId}` | OWNER/ADMIN |
| POST | `/api/v1/knowledge-bases/{kbId}/reindex` | OWNER/ADMIN |
| GET | `/api/v1/knowledge-bases/embedding-models` | 已登录 |

列表参数：

```text
page=1&size=10&keyword=&sort=updatedAt|createdAt
```

创建/修改：

```json
{
  "name": "产品知识库",
  "description": "产品手册与 FAQ",
  "visibility": "DEPARTMENT",
  "embeddingModel": "local-hash-768",
  "chunkSize": 512,
  "chunkOverlap": 64,
  "departmentIds": [1, 2]
}
```

- `embeddingDimension` 由后端模型配置锁定，不接受前端任意指定；
- `DEPARTMENT` 必须至少一个同租户 ACTIVE 部门；
- `ALL/ADMIN` 忽略 `departmentIds`；
- 名称租户内大小写不敏感唯一；
- 修改 `embeddingModel/dimension/chunkSize` 时若已有文档，返回 409。

### 文档

| 方法 | 路径 | 权限 |
| --- | --- | --- |
| GET | `/api/v1/knowledge-bases/{kbId}/documents` | KB 读权限 |
| POST | `/api/v1/knowledge-bases/{kbId}/documents` | `document:manage` |
| GET | `/api/v1/documents/{documentId}` | KB 读权限 |
| GET | `/api/v1/documents/{documentId}/status` | KB 读权限 |
| POST | `/api/v1/documents/{documentId}/retry` | `document:manage` |
| DELETE | `/api/v1/documents/{documentId}` | `document:manage` |

上传：

```text
multipart/form-data
file=<binary>
```

限制：

- 单文件 ≤ 50MB；
- PDF/DOCX/DOC/TXT；
- 校验扩展名、MIME、文件头；
- 文件名只做展示，`storage_key` 由服务端生成；
- 计算 SHA-256；
- 上传成功后返回 `PENDING` 文档和任务，不等待解析完成。

状态响应：

```json
{
  "id": 1,
  "status": "PROCESSING",
  "currentStage": "EMBEDDING",
  "stageStep": 5,
  "progress": 75,
  "chunkCount": 42,
  "errorCode": null,
  "errorMessage": null
}
```

---

## 5. ACL

### 读取

- OWNER/ADMIN：租户内全部知识库；
- `ALL`：所有有效成员；
- `DEPARTMENT`：成员 `department_id` 在 `knowledge_base_department` 中；
- `ADMIN`：仅 OWNER/ADMIN。

### 管理

- 创建/修改：OWNER/ADMIN/KM；
- 删除/重建索引：OWNER/ADMIN；
- 上传/重试/删除文档：OWNER/ADMIN/KM；
- MEMBER 只读。

### 实现

`KnowledgeAccessService` 统一：

```text
requireReadable(actor, kb)
requireManageable(actor, kb)
requireAdmin(actor)
```

SQL 只负责租户过滤，ACL 在 Service 判定；列表使用同样的可见性条件。

---

## 6. 文件存储

`StorageService`：

```java
String store(Long tenantId, Long kbId, MultipartFile file);
Resource load(String storageKey);
void delete(String storageKey);
```

本地实现：

```text
{root}/tenant-{tenantId}/kb-{kbId}/{uuid}.{ext}
```

安全：

- `root` 规范化后校验目标路径仍在 root 下；
- 拒绝 `..`、绝对路径、空字节；
- 文件名不使用用户输入；
- 写入前检查大小；
- 删除只接受数据库中的 `storage_key`；
- 文件权限不暴露静态目录。

---

## 7. 解析与切片

### 解析器

```java
interface DocumentParser {
    ParsedDocument parse(Path path, String fileExt);
}
```

- PDF：PDFBox，按页提取；
- DOCX：POI XWPF；
- DOC：POI HWPF；
- TXT：UTF-8；
- 最大 500 页 / 200 万字符；
- 无文本返回 `PARSE_EMPTY`。

### 切片

- 默认 `chunkSize=512` 字符，`chunkOverlap=64`；
- 校验 `128 <= size <= 2048`，`0 <= overlap < size`；
- 保留页码；
- 每个切片写 `document_chunk`；
- `chunk_index` 从 0 递增。

---

## 8. Embedding

### 接口

```java
interface EmbeddingProvider {
    String model();
    int dimension();
    List<float[]> embed(List<String> texts);
}
```

### local-hash

- 仅 dev/test；
- 768 维；
- 基于文本 SHA-256 的确定性向量；
- 归一化；
- **非语义**，只用于流水线和测试，不用于生产检索质量评估。

### openai-compatible

```yaml
knowflow:
  embedding:
    provider: ${EMBEDDING_PROVIDER:local}
    base-url: ${EMBEDDING_BASE_URL:}
    api-key: ${EMBEDDING_API_KEY:}
    model: ${EMBEDDING_MODEL:local-hash-768}
    dimension: ${EMBEDDING_DIMENSION:768}
    batch-size: 32
```

- `provider=openai` 时 `base-url/api-key/model` 必填；
- 生产禁止 `local-hash`，除非显式 `ALLOW_LOCAL_EMBEDDING=true`；
- 维度必须等于数据库列维度，否则启动失败；
- Provider 失败：任务可重试，超过次数标记 FAILED。

---

## 9. 流水线与 Worker

### 状态

```text
document.status: PENDING → PROCESSING → COMPLETED
                              ↘ FAILED
document.current_stage: UPLOAD → SAVE → PARSE → CHUNK → EMBEDDING → INDEX → DONE
```

### 上传

1. 校验 KB 读/管理权限；
2. 校验文件；
3. 写存储；
4. 插入 document（PENDING/UPLOAD）；
5. 插入 document_task（PENDING）；
6. 返回。

### Worker

`@Scheduled(fixedDelay=2000)`：

1. `FOR UPDATE SKIP LOCKED` 领取一个 PENDING 任务；
2. 设置 PROCESSING、locked_by、locked_at；
3. 按阶段执行；
4. 成功：task COMPLETED，document COMPLETED/DONE；
5. 失败：记录 error_code/error_message；
   - attempts < max：task 回 PENDING，指数退避；
   - 否则：document FAILED，task FAILED。

### 阶段

| 阶段 | 动作 |
| --- | --- |
| UPLOAD | 元数据校验完成 |
| SAVE | 确认文件落盘/校验 checksum |
| PARSE | 解析文本与页数 |
| CHUNK | 切片并写入 `document_chunk` |
| EMBEDDING | 批量生成向量并写入 |
| INDEX | 确认切片/向量完整，更新统计 |
| DONE | 文档可检索 |

### 重试

- 只允许 FAILED 文档；
- 删除旧切片；
- 重置 document 为 PENDING/UPLOAD；
- 创建 RETRY 任务；
- 正在处理中的文档返回 409。

### 超时恢复

- `PROCESSING` 且 `locked_at < now()-10min` 的任务重新入队；
- 避免 Worker 崩溃永久卡死。

---

## 10. 错误码

| code | 场景 |
| --- | --- |
| `FILE_TOO_LARGE` | 超过 50MB |
| `UNSUPPORTED_FILE_TYPE` | 扩展名/MIME 不支持 |
| `FILE_EMPTY` | 空文件 |
| `FILE_SIGNATURE_INVALID` | 文件头不匹配 |
| `STORAGE_WRITE_FAILED` | 存储失败 |
| `PARSE_FAILED` | 解析异常 |
| `PARSE_EMPTY` | 无有效文本 |
| `PARSE_TOO_LARGE` | 页数/字符超限 |
| `CHUNK_FAILED` | 切片失败 |
| `EMBEDDING_FAILED` | Provider 失败 |
| `EMBEDDING_DIMENSION_MISMATCH` | 维度不匹配 |
| `INDEX_FAILED` | 切片/索引落库失败 |

错误信息不包含服务器绝对路径、API Key、文件正文。

---

## 11. 测试计划

### 单元

- Storage 路径穿越/大小/扩展名；
- Chunker 边界/overlap；
- TXT/DOCX/PDF 解析器；
- local-hash 维度/确定性；
- 状态进度映射。

### 集成

- KB CRUD、重名 409、跨租户 404；
- ALL/DEPARTMENT/ADMIN ACL；
- 部门 ACL 更新；
- 上传 TXT → Worker → COMPLETED → chunks/embedding 非空；
- 上传 PDF/DOCX；
- 不支持类型/超大/空文件；
- 解析失败 → FAILED → retry；
- 删除 KB 有运行中文档 409；
- 删除文档清理存储；
- 跨租户 kbId/documentId 404；
- OpenAPI 路径。

### 目标

Phase 2 68 个测试保持通过，Phase 3 新增约 15–20 个测试。

---

## 12. 分阶段实施

| 阶段 | 内容 | 验证 |
| --- | --- | --- |
| 1 | 实体/Mapper/Storage/配置/异常码 | 编译 + 存储单测 |
| 2 | 知识库 CRUD + ACL | KB 集成测试 |
| 3 | 上传/文档元数据/任务 | 上传/跨租户测试 |
| 4 | PDF/DOCX/DOC/TXT 解析 + 切片 | 解析器/切片测试 |
| 5 | Embedding Provider | 维度/确定性测试 |
| 6 | Worker + 七阶段 | 端到端流水线测试 |
| 7 | 文档状态/重试/删除/重建索引 | 重试/删除测试 |
| 8 | Swagger/Postman/前端对接/文档 | 全量测试 + 构建 |

---

## 13. 已确认决策

1. 可插拔 Embedding：本地 hash 仅 dev/test，生产 OpenAI-compatible；
2. 数据库任务队列 + 异步 Worker；
3. Phase 3 只做到知识库/文档/切片/向量落库；
4. 复用现有表，不新增 V4。

实现结果见 `PHASE-03.md`。

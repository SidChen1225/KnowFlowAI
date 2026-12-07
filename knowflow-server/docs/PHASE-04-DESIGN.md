# Phase 4 设计：RAG 检索与 SSE 问答

> 状态：已确认并实现（详见 `PHASE-04.md`）  
> 依赖：Phase 3 已完成（84 个测试）  
> 目标：pgvector 召回、ACL 过滤、RAG Prompt、引用快照、会话持久化、SSE 流式回答  
> 不包含：Rerank 模型、AI 应用编排、用量统计（Phase 5/6）

---

## 1. 范围

### 本期实现

- 问题 Embedding；
- pgvector cosine 相似度召回；
- 知识库 ACL 预过滤；
- topK / 最小分数；
- RAG Prompt 组装；
- 会话与消息持久化；
- 引用来源快照；
- `POST /chat/stream` SSE；
- 会话列表/详情/删除/清空；
- local extractive 开发回答；
- OpenAI-compatible 生产回答；
- 错误、停止、失败消息状态；
- 测试、Swagger、Postman、文档。

### 不实现

- Rerank 模型；
- 多轮上下文压缩；
- AI 应用绑定；
- 用量统计与计费；
- 前端真实数据整体切换。

---

## 2. 关键决策

| 决策 | 方案 |
| --- | --- |
| 数据库 | 复用 `chat_conversation`、`chat_message`、`chat_source`，不新增 V4 |
| 检索 | pgvector `<=>` cosine，SQL 参数化 |
| ACL | 先验证可读 KB，再只在这些 KB 内检索 |
| LLM | 可插拔：local extractive + OpenAI-compatible |
| 流式 | Spring `StreamingResponseBody` 输出 SSE；Provider 可先完整生成再分段发送 |
| 租户上下文 | Controller 捕获 TenantContext/用户，传入异步服务；不依赖异步线程 ThreadLocal |
| 会话归属 | `tenant_id + user_id` 双重校验；跨用户/租户 404 |
| 引用 | 使用 `chat_source` 快照，不依赖文档仍存在 |

---

## 3. API

### 会话

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/v1/chat/conversations` | 当前用户会话列表 |
| POST | `/api/v1/chat/conversations` | 新建空会话 |
| GET | `/api/v1/chat/conversations/{id}` | 会话与消息 |
| DELETE | `/api/v1/chat/conversations/{id}` | 删除会话 |
| DELETE | `/api/v1/chat/conversations/{id}/messages` | 清空消息 |

### 问答

```text
POST /api/v1/chat/stream
Content-Type: application/json
Accept: text/event-stream
X-Tenant-Id: <tenantId>
Authorization: Bearer <accessToken>
```

```json
{
  "conversationId": 12,
  "question": "产品的退款政策是什么？",
  "kbIds": [1, 2],
  "rerankEnabled": false
}
```

- `conversationId` 可空；为空时自动创建；
- `kbIds` 为空时检索当前用户可读的全部知识库；
- `kbIds` 中任一不可读返回 403；
- `question` 1–2000 字符；
- `rerankEnabled` Phase 4 固定 false。

### SSE 事件

```text
event: meta
data: {"conversationId":12,"messageId":33,"pipelineTrace":{...}}

event: token
data: {"content":"根据"}

event: citations
data: [{"index":1,"docId":"3","docName":"faq.pdf","page":"2",...}]

event: done
data: {"messageId":33,"isMock":false}

event: error
data: {"code":"CHAT_FAILED","message":"AI 回答生成失败"}
```

---

## 4. 检索

### 步骤

1. 校验 `CHAT_USE`；
2. 校验当前租户/用户；
3. 验证 `kbIds` 或取所有可读 KB；
4. 调用 EmbeddingProvider 生成问题向量；
5. 执行 pgvector 查询；
6. 返回 topK（默认 5，最大 8）；
7. 过滤 `score < minScore`（默认 0）；
8. 组装 Prompt。

### SQL 轮廓

```sql
SELECT c.id, c.document_id, c.knowledge_base_id, c.page_number, c.content,
       d.file_name, kb.name,
       1 - (c.embedding <=> CAST(:vector AS vector)) AS score
FROM document_chunk c
JOIN document d ON d.id = c.document_id AND d.tenant_id = c.tenant_id
JOIN knowledge_base kb ON kb.id = c.knowledge_base_id AND kb.tenant_id = c.tenant_id
WHERE c.tenant_id = :tenantId
  AND c.knowledge_base_id IN (:kbIds)
  AND c.embedding IS NOT NULL
  AND d.status = 'COMPLETED'
  AND kb.status = 'READY'
ORDER BY c.embedding <=> CAST(:vector AS vector)
LIMIT :topK
```

ACL 不依赖 SQL 的 `visibility` 条件，而是先由 Service 得到可读 KB 白名单；SQL 只查白名单。

---

## 5. Prompt

```text
你是一个企业知识库助手。只依据给定资料回答。
如果资料不足，明确说明不知道，不要编造。
回答使用简洁中文，并在句末标注引用编号 [1]。

资料：
[1] 文件名: faq.pdf, 页码: 2
内容...

[2] ...

问题：...
```

- 最大上下文字符数由配置控制；
- 超长时按排名截断；
- Prompt 不写日志；
- `pipelineTrace.assembledPrompt` 仅返回前端调试面板，不含密钥。

---

## 6. Chat Provider

```java
interface ChatProvider {
    String model();
    boolean local();
    ChatCompletion complete(String prompt);
}
```

### local extractive

- dev/test；
- 从 top 3 资料中抽取句子，拼成“根据资料...”回答；
- 标记 `isMock=true`；
- 非生成式，仅用于联调。

### OpenAI-compatible

- `POST {baseUrl}/chat/completions`；
- 非流式获取完整回答；
- 服务端按句子/字符切成 SSE token；
- 记录 usage（若返回）；
- 生产禁止 local，除非显式允许。

配置：

```yaml
knowflow:
  chat:
    provider: ${CHAT_PROVIDER:local}
    base-url: ${CHAT_BASE_URL:}
    api-key: ${CHAT_API_KEY:}
    model: ${CHAT_MODEL:local-extractive}
    temperature: 0.2
    max-tokens: 1024
    top-k: 5
    min-score: 0.0
    max-context-chars: 12000
    allow-local-in-production: false
```

---

## 7. 消息持久化

### 顺序

1. 创建/校验 conversation；
2. 插入 USER 消息；
3. 检索；
4. 插入 ASSISTANT 消息（STREAMING，空内容）；
5. 发送 meta；
6. 调用 Provider，发送 citations/token；
7. 更新 ASSISTANT 内容、token、延迟、状态；
8. 插入 `chat_source` 快照；
9. 更新 conversation `last_message_at` 与标题；
10. 发送 done。

### 失败/停止

- 已生成部分内容保留，状态 FAILED/STOPPED；
- `error_message` 截断；
- 不删除 USER 消息；
- SSE 发送 error 后结束。

### 标题

首次提问后，若标题为“新对话”，取问题前 40 字。

---

## 8. 会话权限

- 只允许当前 `tenant_id + user_id` 的会话；
- 跨租户/跨用户 ID 返回 404；
- 删除会话级联消息/引用；
- 清空消息只删除当前会话消息。

---

## 9. 并发与流式线程

- Controller 在请求线程捕获：
  - `tenantId`
  - `userId`
  - 用户角色/部门
- 传入 `ChatStreamService`；
- `StreamingResponseBody` 执行线程不依赖 `TenantContextHolder`；
- 数据库操作显式传 tenantId/userId；
- 同一会话不做并发写锁；同一用户并发提问允许，但消息顺序由 created_at/id 决定。

---

## 10. 测试计划

### 单元

- Prompt 组装/截断；
- local provider 输出；
- SSE 格式化；
- 向量字面量。

### 集成

- 上传文档并等待 COMPLETED；
- `POST /chat/stream` 解析 SSE，断言 meta/token/citations/done；
- 会话持久化与历史消息；
- 跨用户/跨租户 404；
- 不可读 kbIds 403；
- 无命中时无 citations；
- 会话删除/清空；
- OpenAPI。

目标：Phase 3 84 个测试保持通过，Phase 4 新增约 8–12 个测试。

---

## 11. 分阶段实施

| 阶段 | 内容 |
| --- | --- |
| 1 | Chat 实体/Mapper/Provider/配置 |
| 2 | RAG Retriever + ACL 白名单 |
| 3 | 会话服务/历史消息 |
| 4 | SSE Controller + 持久化 |
| 5 | 测试/Swagger/Postman/文档 |
| 6 | 前端 Chat 真实接口对接 |

---

## 12. 已确认决策

1. local extractive 作为 dev/test LLM，生产使用 OpenAI-compatible；
2. Provider 完整生成，服务端切分为 SSE token；
3. 不新增 V4，复用现有 chat 表；
4. Phase 4 暂不做 Rerank/用量统计。

补充：`local-hash` 向量无语义，开发环境检索使用 pg_trgm lexical 回退；
生产 Embedding 使用 pgvector cosine。

实现结果见 `PHASE-04.md`。

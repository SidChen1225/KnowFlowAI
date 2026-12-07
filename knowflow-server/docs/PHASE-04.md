# Phase 4 实施报告：RAG 检索与 SSE 问答

> 日期：2026-12-05  
> 状态：已完成，88 个测试通过，真实 HTTP SSE 验证通过  
> 不包含：Rerank、用量统计、AI 应用编排

---

## 1. 交付能力

| 能力 | 状态 |
| --- | --- |
| 问题 Embedding | ✅ |
| pgvector cosine 召回 | ✅ |
| local-lexical 开发回退 | ✅ |
| ACL 知识库白名单 | ✅ |
| topK / minScore | ✅ |
| RAG Prompt 组装 | ✅ |
| 会话/消息/引用持久化 | ✅ |
| SSE `meta/token/citations/done/error` | ✅ |
| 会话列表/详情/删除/清空 | ✅ |
| local extractive / OpenAI-compatible | ✅ |
| 跨用户/跨租户会话隔离 | ✅ |

---

## 2. API

### 会话

```text
GET    /api/v1/chat/conversations
POST   /api/v1/chat/conversations
GET    /api/v1/chat/conversations/{conversationId}
DELETE /api/v1/chat/conversations/{conversationId}
DELETE /api/v1/chat/conversations/{conversationId}/messages
```

### 问答

```text
POST /api/v1/chat/stream
Content-Type: application/json
Accept: text/event-stream
X-Tenant-Id: <tenantId>
```

```json
{
  "conversationId": 12,
  "question": "退款政策是什么？",
  "kbIds": [1, 2],
  "rerankEnabled": false
}
```

### SSE

```text
event: meta
event: token
event: citations
event: done
event: error
```

协议与前端 `chatApi` 现有解析器一致。

---

## 3. 检索与 ACL

- Controller 请求线程捕获 TenantContext/用户/角色；
- 校验 `kbIds` 或取全部可读知识库；
- 任一指定 KB 不可读返回 403；
- 在只读白名单内检索；
- 生产使用 pgvector：

```sql
1 - (embedding <=> CAST(:vector AS vector))
```

- 开发环境 `local-hash` 向量无语义，因此使用 pg_trgm lexical 回退，
  保证本地 RAG/SSE 可验证；生产配置 OpenAI-compatible Embedding 后走向量检索；
- topK 默认 5，最大 20；
- 引用来源保存文档名、页码、片段、分数快照。

---

## 4. 会话持久化

- `chat_conversation`：租户 + 用户 + 标题 + 最近消息时间；
- `chat_message`：USER/ASSISTANT、STREAMING/COMPLETED/FAILED/STOPPED；
- `chat_source`：引用快照，不依赖文档仍存在；
- 首次问题自动生成标题（前 40 字）；
- 流式失败保留失败状态和错误摘要；
- 客户端断开标记 STOPPED。

---

## 5. 并发与安全

- `StreamingResponseBody`；异步 dispatch 在 Security 中放行；
- 不在异步线程使用 TenantContext ThreadLocal；
- 会话查询必须同时匹配 `tenant_id + user_id`；
- 跨用户会话返回 404；
- 跨租户 Header 由 TenantContextFilter 返回 403；
- Prompt 不写日志；
- SSE 错误不返回堆栈/密钥。

---

## 6. 新增/修改文件

新增主要文件：

```text
com/knowflow/chat/entity/...
com/knowflow/chat/mapper/...
com/knowflow/chat/provider/...
com/knowflow/chat/rag/...
com/knowflow/chat/service/...
com/knowflow/chat/controller/...
com/knowflow/chat/vo/...
com/knowflow/chat/dto/...

src/test/java/com/knowflow/chat/ChatIntegrationTest.java
docs/PHASE-04-DESIGN.md
docs/PHASE-04.md
docs/postman/KnowFlow-AI-Phase4.postman_collection.json
```

修改：

```text
SecurityConfig.java
KnowFlowProperties.java
application.yml
OpenApiDocumentationTest.java
API-CONVENTIONS.md
README.md
```

未修改 V1/V2/V3，未新增 V4。

---

## 7. 测试

实际执行：

```text
mvn test
Tests run: 88, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

```text
mvn package
Tests run: 88, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

新增 4 个集成测试：

- 文档入库后 SSE 返回 meta/token/citations/done，并持久化会话/消息/引用；
- 无知识库时仍完成回答且 citations 为空；
- 同一租户另一个用户不能读取会话（404）；
- 不可读 kbIds 在开始流式响应前返回 403。

---

## 8. 实际 HTTP 验证

真实 jar + 开发库：

```text
kb=3 doc=3 docStatus=COMPLETED chunks=2
meta=True tokenCount=16 citations=True done=True
conversations=200 count=1
detail=200 messages=2 citations=2
```

SSE `pipelineTrace` 显示：

```text
mode=local-lexical
recalledRawCount=2
aclFilteredCount=2
llmModel=local-extractive
```

验证后已停止进程，开发库用户/租户/会话/消息/引用/切片均为 0 行。

---

## 9. 已知边界

1. `local-extractive` 只是抽取式联调回答，不是生成式模型；生产必须配置 OpenAI-compatible。
2. Provider 完整生成后由服务端切分为 SSE token，不是模型原生流；延迟低于整段等待但高于真流式。
3. 不做 Rerank、多轮上下文压缩、用量统计。
4. 同一会话并发提问不做串行化；消息顺序按 created_at/id。
5. 不做回答停止的服务端取消协议；客户端断开标记 STOPPED。
6. 未做 chat 速率限制、审计与内容安全过滤。
7. 前端 Chat 已具备匹配的 SSE 解析器，但 Auth/Tenant 真实联调仍需整体切换。

---

## 10. 下一步

Phase 5：Rerank、AI 应用、用量统计与更完整的前端联调。

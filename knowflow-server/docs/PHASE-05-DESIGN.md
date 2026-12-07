# Phase 5 设计：Rerank、AI 应用与用量统计

> 状态：已确认并实现（详见 `PHASE-05.md`）  
> 依赖：Phase 4 已完成（88 个测试）  
> 目标：Rerank、AI 应用配置/绑定/发布、Chat 应用绑定、用量记录与统计  
> 不包含：计费结算、模型供应商管理后台、完整前端真实数据切换

---

## 1. 范围

### 本期实现

- Rerank Provider 抽象；
- local lexical rerank（dev/test）；
- OpenAI-compatible `/rerank`（生产）；
- Rerank 分数与阈值；
- AI 应用 CRUD；
- 应用绑定知识库；
- 发布/草稿；
- Chat `applicationId` 可选，应用级 system prompt/LLM/Rerank；
- CHAT / EMBEDDING / RERANK 用量记录；
- 用量统计接口；
- 测试、Swagger、Postman、文档。

### 不实现

- 计费/账单；
- 供应商密钥管理 UI；
- 多模型路由；
- 前端完整真实数据切换（Phase 6）；
- 历史数据重算。

---

## 2. 关键决策

| 决策 | 方案 |
| --- | --- |
| 数据库 | 复用 `ai_application`、`ai_application_kb`、`ai_usage_record`，不新增 V4 |
| Rerank | 可插拔 local lexical + OpenAI-compatible |
| 应用权限 | OWNER/ADMIN/KM 管理；MEMBER 只读已发布应用 |
| Chat 绑定 | `applicationId` 可选；未发布应用仅管理者可测试 |
| 用量 | 记录原始明细，统计实时聚合，不做物化视图 |
| 知识库排名 | `ai_usage_record` 无 KB 字段，本期不伪造 KB 排名 |
| 前端 | 本期只准备契约/Postman；完整切换 Phase 6 |

---

## 3. Rerank

### 接口

```java
interface RerankProvider {
    String model();
    boolean local();
    List<RerankScore> rerank(String query, List<RagChunk> chunks, int topN);
}
```

### local lexical

- 基于 query token 与 chunk content 的重叠率；
- 仅 dev/test；
- 明确非 cross-encoder。

### OpenAI-compatible

```text
POST {baseUrl}/rerank
{
  "model": "...",
  "query": "...",
  "documents": ["..."],
  "top_n": 5
}
```

响应：

```json
{
  "results": [
    {"index": 0, "relevance_score": 0.93}
  ]
}
```

### 配置

```yaml
knowflow:
  rerank:
    provider: ${RERANK_PROVIDER:local}
    base-url: ${RERANK_BASE_URL:}
    api-key: ${RERANK_API_KEY:}
    model: ${RERANK_MODEL:local-lexical}
    top-n: 5
    score-threshold: 0.0
    allow-local-in-production: false
```

- `rerankEnabled=false` 时跳过；
- `application.rerankModel` 非空时启用；
- 结果重排后取 topN；
- 分数小于 threshold 的丢弃；
- `chat_source.relevance_score` 存最终分数；
- SSE `citations` 同时返回 `vectorScore` 与 `rerankScore`。

---

## 4. AI 应用

### API

| 方法 | 路径 | 权限 |
| --- | --- | --- |
| GET | `/api/v1/applications` | `application:manage` 或已发布只读 |
| POST | `/api/v1/applications` | `application:manage` |
| GET | `/api/v1/applications/{id}` | 应用可见权限 |
| PUT | `/api/v1/applications/{id}` | `application:manage` |
| PATCH | `/api/v1/applications/{id}/publish` | `application:manage` |
| DELETE | `/api/v1/applications/{id}` | OWNER/ADMIN |

### 字段

```json
{
  "name": "售后助手",
  "type": "CUSTOMER_SUPPORT",
  "description": "售后政策问答",
  "systemPrompt": "你是一名售后客服...",
  "llmModel": "gpt-4o-mini",
  "rerankModel": "bge-reranker",
  "published": false,
  "knowledgeBaseIds": [1, 2]
}
```

- 名称租户内大小写不敏感唯一；
- 绑定的知识库必须同租户且当前用户可读；
- 发布前至少绑定一个知识库；
- 删除级联 `ai_application_kb`；
- `conversation.application_id` 可为空。

### Chat 绑定

`POST /chat/stream` 增加可选：

```json
{
  "applicationId": 3,
  ...
}
```

- 应用不存在/跨租户返回 404；
- 未发布应用仅 OWNER/ADMIN/KM 可测试；
- 应用 systemPrompt 前置到 RAG Prompt；
- 应用 llmModel/rerankModel 覆盖默认；
- 未指定应用时使用全局默认。

---

## 5. 用量

### 记录

`ai_usage_record` 现有字段：

```text
usage_type: CHAT / EMBEDDING / RERANK
model
input_tokens / output_tokens / total_tokens
latency_ms
success / error_code
request_id
```

记录点：

- Chat 完成/失败；
- 文档 Embedding 批次；
- Rerank 调用；
- 不记录命中正文/Prompt。

### 统计 API

```text
GET /api/v1/usage/stats?range=7d|30d|month|quarter
```

返回：

```json
{
  "range": "7d",
  "periodLabel": "最近 7 天",
  "kpis": [...],
  "trend": [...],
  "modelDistribution": [...],
  "memberRanking": [...],
  "kbRanking": [],
  "quota": {...}
}
```

- KPI：调用数、Token、成功率、平均延迟；
- Trend：按日聚合；
- ModelDistribution：按 model 聚合；
- MemberRanking：按 user 聚合；
- KB ranking 本期为空（无 KB 字段，不伪造）；
- Quota 使用配置上限，不接计费。

SQL 全部带 `tenant_id`，MEMBER 只能看租户汇总或仅个人？本期统一租户汇总，权限 `usage:read`；OWNER/ADMIN/KM 有。

---

## 6. 安全

- 应用只能当前租户；
- 绑定 KB 做 ACL；
- 应用 systemPrompt 不写日志；
- Rerank/LLM Key 只在环境变量；
- Usage 不存 Prompt/回答正文；
- 跨租户 applicationId 404；
- MEMBER 不能创建/修改应用；
- 未发布应用不能作为普通成员聊天入口。

---

## 7. 测试计划

- Rerank local 分数/排序/阈值；
- 应用 CRUD/重名/绑定跨租户 404；
- 发布前无 KB 409；
- Chat 使用应用 prompt/rerank；
- 未发布应用权限；
- Usage 记录 CHAT/EMBEDDING/RERANK；
- Usage 统计按租户隔离；
- OpenAPI。

目标：Phase 4 88 个测试保持通过，Phase 5 新增约 8–12 个测试。

---

## 8. 分阶段实施

| 阶段 | 内容 |
| --- | --- |
| 1 | Rerank Provider + 配置 |
| 2 | 应用实体/Mapper/CRUD/绑定/发布 |
| 3 | Chat 应用绑定 + Rerank |
| 4 | Usage 记录 + 统计 |
| 5 | 测试/Swagger/Postman/文档 |
| 6 | 前端应用/用量接口契约（不整体切换） |

---

## 9. 已确认决策

1. Rerank：local lexical + 生产 OpenAI-compatible；
2. Chat 可选 `applicationId`，未发布应用仅管理者测试；
3. Usage 租户汇总，KB 排名暂空；
4. 完整前端真实数据切换放到 Phase 6。

实现结果见 `PHASE-05.md`。

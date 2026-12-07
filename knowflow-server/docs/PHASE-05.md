# Phase 5 实施报告：Rerank、AI 应用与用量统计

> 日期：2026-12-05  
> 状态：已完成，93 个测试通过，真实 HTTP 验证通过  
> 不包含：计费结算、供应商密钥管理 UI、完整前端真实数据切换

---

## 1. 交付能力

| 能力 | 状态 |
| --- | --- |
| local lexical Rerank 与分数 | ✅ |
| OpenAI-compatible Rerank Provider | ✅ |
| 应用级 rerankModel | ✅ |
| AI 应用 CRUD | ✅ |
| 知识库绑定 | ✅ |
| 发布/取消发布 | ✅ |
| Chat `applicationId` 可选绑定 | ✅ |
| 未发布应用仅管理者可见 | ✅ |
| CHAT / EMBEDDING / RERANK 用量记录 | ✅ |
| 租户用量统计 | ✅ |
| 93 个测试、真实 HTTP 验证 | ✅ |

---

## 2. API

### 应用

```text
GET    /api/v1/applications
POST   /api/v1/applications
GET    /api/v1/applications/{applicationId}
PUT    /api/v1/applications/{applicationId}
PATCH  /api/v1/applications/{applicationId}/publish
DELETE /api/v1/applications/{applicationId}
```

### 用量

```text
GET /api/v1/usage/stats?range=7d|30d|month|quarter
```

### Chat 扩展

```json
{
  "conversationId": 12,
  "applicationId": 3,
  "question": "退款政策是什么？",
  "kbIds": [1],
  "rerankEnabled": true
}
```

---

## 3. Rerank

- `local-lexical`：query token 与 chunk token 重叠率，dev/test；
- OpenAI-compatible `/rerank`：生产；
- `rerankEnabled=true` 或应用 `rerankModel` 非空时启用；
- topN / scoreThreshold 可配置；
- `chat_source.relevance_score` 保存最终 Rerank 分数；
- SSE citations 同时返回 `vectorScore` 与 `rerankScore`；
- `pipelineTrace` 返回 rerank 开关/模型/分数变化。

---

## 4. AI 应用

- 应用字段：name/type/description/systemPrompt/llmModel/rerankModel/published；
- 多对多绑定知识库；
- 创建/修改/发布：`application:manage`；
- 删除：OWNER/ADMIN；
- 成员只能看已发布应用；
- 发布前至少绑定一个知识库（409）；
- 绑定 KB 必须同租户且当前用户可读；
- Chat 绑定后：
  - 应用 systemPrompt 前置；
  - application.llmModel 作为 Chat 模型；
  - application.rerankModel 启用 Rerank；
  - conversation 记录 application_id；
  - 未发布应用只能管理者测试。

---

## 5. 用量

记录点：

- CHAT：输入/输出 Token、模型、延迟、成功/失败；
- EMBEDDING：文档处理批次 Token、模型、延迟；
- RERANK：候选 Token、模型、延迟。

统计：

- KPI：调用数、Token、成功率、平均延迟；
- 7 天趋势；
- 模型分布；
- 成员排行；
- 租户 Token 配额与存储上限（配置值）；
- KB 排名为空，因为 `ai_usage_record` 没有 KB 字段；
- 全部 SQL 带 `tenant_id`；
- `usage:read` 权限。

---

## 6. 新增/修改文件

新增：

```text
com/knowflow/rerank/...
com/knowflow/application/...
com/knowflow/usage/...

src/test/java/com/knowflow/rerank/RerankServiceTest.java
src/test/java/com/knowflow/application/ApplicationIntegrationTest.java

docs/PHASE-05-DESIGN.md
docs/PHASE-05.md
docs/postman/KnowFlow-AI-Phase5.postman_collection.json
```

修改：

```text
ChatRequest.java
ChatStreamService.java
ChatStreamSession.java
ChatPromptBuilder.java
ChatProvider.java
LocalExtractiveChatProvider.java
OpenAiChatProvider.java
DocumentPipelineService.java
KnowFlowProperties.java
application.yml
SecurityConfig.java
OpenApiDocumentationTest.java
API-CONVENTIONS.md
README.md
```

未修改 V1/V2/V3，未新增 V4。

---

## 7. 测试

```text
mvn test
Tests run: 93, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

```text
mvn package
Tests run: 93, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

新增测试：

- local lexical rerank 排序/阈值；
- 应用 CRUD、重名、发布前无 KB 409；
- 成员只读已发布应用、成员不能创建；
- Chat 绑定应用 + Rerank，SSE 返回 rerankScore；
- Chat 用量统计（KPI/趋势/模型分布/KB 排名为空）。

---

## 8. 实际 HTTP 验证

真实 jar + 开发库：

```text
doc=4 status=COMPLETED chunks=1 app=1 published=True
sseMeta=True token=11 citations=True done=True rerankScore=True
usage=200 kpis=4 trend=7 models=3
CHAT=1
EMBEDDING=1
RERANK=1
```

验证后已停止进程，开发库用户/应用/用量/会话均为 0 行。

---

## 9. 已知边界

1. `local-lexical` 是 token 重叠重排，不是 cross-encoder；生产必须配置真实 Rerank。
2. local chat 仍是抽取式回答，不是生成式。
3. Usage 的 Token 数为估算（字符/4 或 Provider usage），不是精确计费。
4. `ai_usage_record` 无 KB 字段，KB 排名返回空数组。
5. 不做计费、账单、配额强限制。
6. 应用 `llmModel` 对 local provider 只影响展示，真实覆盖依赖 OpenAI-compatible provider。
7. 未做应用 systemPrompt 内容安全审核。
8. 前端完整真实数据切换仍留到 Phase 6。

---

## 10. 下一步

Phase 6：前端 Mock→真实 API 适配、认证/租户联调、设置页、最终 E2E。

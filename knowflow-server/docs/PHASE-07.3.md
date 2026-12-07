# Phase 7.3 实施报告：Settings LLM 参数真实注入

> 日期：2026-12-06  
> 状态：已完成  
> 后端测试：116 个通过  
> 前端：type-check / build 通过  
> 真实浏览器 Settings 保存/刷新 E2E 通过

---

## 1. 交付能力

| 能力 | 状态 |
| --- | --- |
| 租户 llmTemperature 注入 Provider | ✅ |
| 租户 llmMaxTokens 注入 Provider | ✅ |
| 默认值回退 | ✅ |
| 历史非法 JSON 回退 | ✅ |
| API 输入范围校验 | ✅ |
| JWT 请求参数 | ✅ |
| API Key 请求参数 | ✅ |
| SSE 正常输出 | ✅ |
| 两租户并发参数隔离 | ✅ |
| 修改 Settings 实时生效 | ✅ |
| 116 个后端测试 | ✅ |

---

## 2. 实际调用链

```text
POST /api/v1/chat/stream
  -> ChatController
  -> ChatStreamService.start()
       -> TenantModelConfigService.current()
            -> tenant_setting.models
            -> llmTemperature / llmMaxTokens
       -> ChatStreamSession 保存本次参数
  -> StreamingResponseBody（异步线程）
  -> ChatStreamService.write(session)
       -> ChatRequestContext(question, prompt, chunks, temp, maxTokens)
       -> ChatProvider.complete(...)
       -> OpenAiChatProvider
       -> RestClient POST /chat/completions
```

关键点：

- `start()` 是请求线程，可以安全读取 `TenantContextHolder`；
- `write()` 是异步线程，只读 session 字段；
- JWT / API Key 都通过可信 TenantContext 进入同一条链路。

---

## 3. temperature / maxTokens 注入位置

### 来源

```text
tenant_setting.models.llmTemperature
tenant_setting.models.llmMaxTokens
```

### 参数解析

`TenantModelConfigService`：

- temperature 0–2；非法回退 `knowflow.chat.temperature`；
- maxTokens 1–32768；非法回退 `knowflow.chat.max-tokens`；
- 不使用缓存，每次 Chat 重新读取。

### 会话传递

`ChatStreamService.start()` 写入：

```java
session.llmTemperature()
session.llmMaxTokens()
```

### HTTP 请求体

`OpenAiChatProvider.complete()`：

```java
double requestTemperature = ...
int requestMaxTokens = ...
```

最终写入：

```json
{
  "temperature": requestTemperature,
  "max_tokens": requestMaxTokens
}
```

Provider 的构造字段仍作为默认值，不会被请求覆盖或修改。

---

## 4. 多租户与并发测试

`LlmParameterIntegrationTest` 使用记录型 `ChatProvider`：

- 租户 A：`0.2 / 1024`；
- 租户 B：`0.8 / 2048`；
- 默认租户：`0.2 / 1024`；
- 修改 Settings 后下一次请求立即使用新值；
- API Key 请求 B 使用 B 的参数；
- 两个租户并发请求分别保持 `0.15/1111` 与 `0.85/2222`；
- 历史非法 JSON 回退默认值；
- 边界输入返回 400；
- SSE 包含 `meta/citations/token/done`。

Provider 测试使用 JDK `HttpServer` 捕获真实 HTTP 请求体，验证：

```text
temperature = 0.8
max_tokens  = 2048
```

以及默认/非法回退。

---

## 5. 测试结果

```text
mvn test
Tests run: 116, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS

mvn package
BUILD SUCCESS

pnpm type-check
✔ vue-tsc --noEmit

pnpm build
✔ built in 7.49s
```

新增测试：

```text
OpenAiChatProviderTest（2）
LlmParameterIntegrationTest（4）
```

总数：110 → 116。

---

## 6. 前端 Settings E2E

真实浏览器验证：

```text
Temperature 从默认值调整为 1.6
最大输出 Token 从 1024 调整为 4096
点击“保存模型配置”
GET /settings/models 返回 1.6 / 4096
刷新页面后仍显示 Temperature · 1.6 和 4096
BAD_RESPONSES []
JS_ERRORS []
```

截图：

```text
knowflow-server/docs/screenshots/phase73-settings.png
```

---

## 7. 修改文件

### 后端

```text
settings/service/TenantModelConfigService.java
chat/provider/ChatRequestContext.java
chat/service/ChatStreamSession.java
chat/service/ChatStreamService.java
chat/provider/OpenAiChatProvider.java
```

### 前端

```text
src/views/settings/SettingsView.vue
```

### 测试

```text
src/test/java/com/knowflow/chat/provider/OpenAiChatProviderTest.java
src/test/java/com/knowflow/chat/LlmParameterIntegrationTest.java
```

### 文档

```text
docs/PHASE-07.3-DESIGN.md
docs/PHASE-07.3.md
```

---

## 8. 边界

1. 不引入 Spring AI `ChatClient/ChatModel`；项目实际使用自研 ChatProvider。
2. `llmEndpoint` 仍只保存/回显，不用于租户任意 URL 调用，避免 SSRF。
3. `Reindex` 不影响此参数。
4. 本地 `LocalExtractiveChatProvider` 不使用 temperature/maxTokens；确定性测试 Provider 不伪造真实模型输出。
5. 无新数据库迁移，V1–V4 未修改。

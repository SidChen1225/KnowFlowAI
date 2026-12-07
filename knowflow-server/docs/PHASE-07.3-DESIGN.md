# Phase 7.3 设计：Settings LLM 参数真实注入

> 状态：已实现  
> 依赖：Phase 7.2（110 tests）  
> 目标：让租户 `llmTemperature/llmMaxTokens` 真正进入 Chat Provider 的 HTTP 请求体  
> 不包含：Spring AI 接入、租户自定义 endpoint、数据库迁移

---

## 1. 现状结论

项目声明了 Spring AI BOM `1.1.8`，但实际没有：

```text
spring-ai-starter
ChatClient
ChatModel
```

真实链路是自研抽象：

```text
ChatController
  -> ChatStreamService
  -> ChatProvider
  -> OpenAiChatProvider
  -> RestClient POST /chat/completions
```

本阶段保持该抽象，不引入 Spring AI。

---

## 2. 参数来源

```text
tenant_setting.models JSONB
  llmTemperature
  llmMaxTokens
```

系统默认值：

```text
KnowFlowProperties.Chat
  temperature = 0.2
  maxTokens = 1024
```

有效范围：

| 参数 | 范围 |
| --- | --- |
| temperature | 0.0 – 2.0 |
| maxTokens | 1 – 32768 |

### API 输入校验

`ModelSettingsRequest`：

```text
@Min(0) @Max(2) llmTemperature
@Min(1) @Max(32768) llmMaxTokens
```

非法新输入返回 400。

### 历史非法数据回退

`TenantModelConfigService` 每次读取都校验：

- 缺失；
- 类型异常；
- 越界；

任一情况回退部署默认值。

---

## 3. 无缓存设计

`TenantModelConfigService` 当前没有 `@Cacheable`、本地 Map 或 Caffeine 缓存。

因此：

```text
Settings 保存
-> 下一次 Chat 的 current() 直接重新读取 tenant_setting
-> 立即生效
```

本阶段不新增缓存，也不存在缓存失效问题。

---

## 4. 异步线程安全

`ChatStreamService.start()` 在请求线程执行，此时 `TenantContextHolder` 有效。

`ChatStreamService.write()` 在 SSE 异步线程执行，**不重新访问 ThreadLocal**。

设计：

```text
start():
  TenantModelConfig config = modelConfigService.current()
  session = new ChatStreamSession(..., config.llmTemperature(), config.llmMaxTokens(), ...)

write():
  new ChatRequestContext(..., session.llmTemperature(), session.llmMaxTokens())
```

参数随 session 传递，避免异步线程丢失租户上下文。

---

## 5. Provider 注入

`ChatRequestContext` 增加：

```java
Double temperature;
Integer maxTokens;
```

`OpenAiChatProvider.complete`：

```java
double requestTemperature = context.temperature() == null
        ? this.temperature
        : context.temperature();
int requestMaxTokens = context.maxTokens() == null
        ? this.maxTokens
        : context.maxTokens();
```

并做 Provider 层兜底。

最终 HTTP 请求体：

```json
{
  "model": "tenant-model",
  "messages": [...],
  "temperature": 0.8,
  "max_tokens": 2048
}
```

没有全局共享可变参数；每次请求使用局部变量。

---

## 6. 验收

- Provider HTTP 请求体包含租户参数；
- JWT / API Key 都使用正确租户；
- A/B 并发请求不串参数；
- Settings 修改后不重启即生效；
- SSE / citations / token 用量不回归；
- 无 V5，无框架升级。

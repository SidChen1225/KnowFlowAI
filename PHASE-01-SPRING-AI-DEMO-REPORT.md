# PHASE-01-SPRING-AI-DEMO-REPORT

> KnowFlow AI — Spring AI Phase 1 独立 Demo  
> 日期：2026-12-07  
> 状态：**完成**  
> 现有业务链路未切换，仍使用 legacy ChatProvider。

---

## 1. 实际增加的 Maven 依赖

`pom.xml` 新增：

```xml
<dependency>
    <groupId>org.springframework.ai</groupId>
    <artifactId>spring-ai-starter-model-openai</artifactId>
</dependency>
```

版本由已有 Spring AI BOM 管理。

## 2. Spring AI BOM 版本

```text
org.springframework.ai:spring-ai-bom:1.1.8
```

依赖树实际解析：

```text
spring-ai-starter-model-openai:1.1.8
spring-ai-openai:1.1.8
spring-ai-model:1.1.8
spring-ai-client-chat:1.1.8
spring-ai-autoconfigure-model-openai:1.1.8
```

未升级 Spring Boot，仍为：

```text
Spring Boot 3.5.16
Java 21
```

没有发现版本冲突。

## 3. 新增文件列表

```text
src/main/java/com/knowflow/ai/integration/springai/config/SpringAiDemoConfig.java
src/main/java/com/knowflow/ai/integration/springai/controller/SpringAiDemoController.java
src/main/java/com/knowflow/ai/integration/springai/service/SpringAiDemoService.java
src/main/java/com/knowflow/ai/integration/springai/dto/SpringAiDemoRequest.java
src/main/java/com/knowflow/ai/integration/springai/dto/SpringAiDemoResponse.java

src/main/resources/application-spring-ai-demo.yml
```

修改：

```text
pom.xml
src/main/resources/application.yml
```

`application.yml` 只增加了 OpenAI AutoConfiguration 排除项，避免 Starter 在默认环境创建无关的 Audio/Image/Embedding Bean。

没有修改：

```text
ChatProvider.java
OpenAiChatProvider.java
EmbeddingProvider.java
OpenAiEmbeddingProvider.java
ChatStreamService.java
ChatController.java
RagRetriever.java
RerankService.java
ChatPromptBuilder.java
Flyway V1–V5
数据库结构
SSE 实现
```

## 4. 配置说明

Demo 使用独立 Profile：

```text
spring-ai-demo
```

启动：

```powershell
java -jar target/knowflow-server-0.1.0-SNAPSHOT.jar `
  --spring.profiles.active=dev,spring-ai-demo `
  --server.port=8081
```

Demo 配置：

```yaml
spring:
  ai:
    model:
      chat: none
      embedding: none
```

实际 `OpenAiChatModel` / `ChatClient` 由 `SpringAiDemoConfig` 显式创建，原因是需要复用项目的 `HTTP_PROXY_HOST/PORT` 代理配置。

不设置全局 `CHAT_FRAMEWORK`，本阶段默认行为仍是 legacy：

```text
无 spring-ai-demo Profile
-> 没有 Demo Controller
-> 没有 Spring AI ChatClient Bean
-> ChatStreamService 仍使用 legacy ChatProvider
```

## 5. Gemini API 最终请求地址

配置：

```text
base-url = https://generativelanguage.googleapis.com/v1beta/openai
completions-path = /chat/completions
```

最终请求：

```text
https://generativelanguage.googleapis.com/v1beta/openai/chat/completions
```

没有重复 `/v1`，也没有重复 `/chat/completions`。

`SpringAiDemoConfig` 使用：

```java
OpenAiApi.builder()
    .baseUrl(baseUrl)
    .apiKey(apiKey)
    .completionsPath("/chat/completions")
    .restClientBuilder(restClientBuilder)
    .build();
```

## 6. 代理实现方式

没有修改现有 `OutboundHttp`。

`SpringAiDemoConfig` 单独创建：

```java
HttpClient.newBuilder()
    .connectTimeout(Duration.ofSeconds(20))
    .proxy(ProxySelector.of(new InetSocketAddress(proxyHost, proxyPort)))

JdkClientHttpRequestFactory requestFactory =
    new JdkClientHttpRequestFactory(httpClient.build());
requestFactory.setReadTimeout(Duration.ofSeconds(120));

RestClient.Builder restClientBuilder =
    RestClient.builder().requestFactory(requestFactory);
```

实际 Gemini 调用成功，证明代理生效。

## 7. 真实调用结果

接口：

```http
POST /api/v1/internal/spring-ai/demo/chat
Authorization: Bearer <JWT>
X-Tenant-Id: 27
```

请求：

```json
{
  "message": "请用中文解释 RAG 的工作原理，并给出一个简短例子。"
}
```

结果：

```text
HTTP 200
success = true
model = gemini-3.5-flash-lite
content = 真实 RAG 中文回答
```

模型真实返回内容，`isMock=false`。

返回结构：

```json
{
  "success": true,
  "model": "gemini-3.5-flash-lite",
  "content": "……",
  "promptTokens": 18,
  "completionTokens": 643,
  "totalTokens": 661,
  "usageSource": "provider"
}
```

第二次调用：

```text
promptTokens = 18
completionTokens = 551
totalTokens = 569
```

长文本调用：

```text
promptTokens = 1533
completionTokens = 24
totalTokens = 1557
```

中文内容正常，没有乱码或截断。

## 8. Token usage 验证结果

Spring AI 返回了真实 usage：

```text
Prompt Tokens      = 18 / 1533
Completion Tokens  = 643 / 551 / 24
Total Tokens       = 661 / 569 / 1557
```

`usageSource = provider`。

没有把估算值伪装成真实 Token。

Demo 不写 `ai_usage_record`，本阶段未修改用量表。

## 9. 错误处理结果

### API Key 错误

启动独立实例：

```powershell
$env:CHAT_API_KEY='invalid-demo-key'
--server.port=8082
```

调用结果：

```text
HTTP 503
Spring AI demo 调用失败:
NonTransientAiException - 400
Please pass a valid API key
```

### 模型名称错误

启动独立实例：

```powershell
$env:CHAT_MODEL='definitely-not-a-gemini-model'
--server.port=8083
```

调用结果：

```text
HTTP 503
NonTransientAiException - 404
models/definitely-not-a-gemini-model is not found
```

### 网络失败 / 超时

使用不可达代理端口测试时，客户端在 120 秒读取窗口内未返回结果，测试被中止，未把它记录为通过。

当前 Demo 的代理连接超时为 20 秒，读取超时为 120 秒。

### 429 / 503

未构造供应商限流响应，未形成独立测试结果。

### 结论

- Spring AI 的异常会穿透为 `NonTransientAiException` 或传输异常；
- Demo Service 将其转换为 `BusinessException(503)`；
- 错误详情包含供应商 HTTP 状态，不包含 API Key；
- 未对 429/503 做专门重试验证。

## 10. Legacy 回归结果

### 自动化测试

```text
mvn test
Tests run: 138, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

原 138 个测试全部通过。

### 现有 RAG/SSE

在 `spring-ai-demo` 实例上调用 legacy：

```text
POST /api/v1/chat/stream
kbIds=[13]
```

返回：

```text
event: meta
event: citations
event: token
event: done
data: {"messageId":57,"isMock":false}
```

说明：

- `ChatStreamService` 未被替换；
- 原 `OpenAiChatProvider` 仍可用；
- RAG、Rerank、引用、SSE 正常；
- Spring AI Demo 与 legacy 业务链路互不影响。

### 默认 Profile

默认启动没有 Demo Controller，也没有切换 `ChatProvider`。

### 测试隔离

普通 `mvn test` 仍然强制：

```yaml
knowflow:
  chat:
    provider: local
  embedding:
    provider: local
  rerank:
    provider: local
```

普通测试不依赖真实 Gemini。

## 11. 遗留问题

1. `spring-ai-starter-model-openai` 的 AutoConfiguration 默认会创建 Audio/Image/Embedding Bean，导致无 API Key 时启动失败；Phase 1 通过全局排除 6 个 OpenAI AutoConfiguration 解决。
2. Demo 使用手工 `OpenAiApi`/`OpenAiChatModel`，没有使用 Spring AI 自动配置，因此 `spring.ai.openai.*` 配置并非最终生效来源。
3. 网络失败/超时测试没有形成稳定自动化结果。
4. 429/503 未构造真实供应商响应。
5. Demo 是同步调用，不是真正流式。
6. Demo 没有写 `ai_usage_record`，Phase 2 需要接入现有用量服务。
7. Demo 接口需要 JWT + `X-Tenant-Id`，当前由现有安全链保护。

## 12. Phase 2 改造建议

Phase 2 只做同步 `SpringAiChatProvider`，不直接做流式：

```text
ChatProvider 保持不变
新增 SpringAiChatProvider implements ChatProvider
新增 CHAT_FRAMEWORK=legacy|spring-ai
默认 legacy
```

要求：

- Spring AI 只替换 `complete()`；
- 不修改 `ChatStreamService` 调用签名；
- 不修改 RAG/ACL/Embedding；
- 确保容器中只有一个 `ChatProvider`；
- 一次提问只调用一次 Gemini；
- 将 Spring AI usage 写入现有 `ai_usage_record`；
- 增加 Demo 与 legacy 的双跑对比；
- 真实调用仍需手工/独立 Profile，不进入普通 `mvn test`。

Phase 3 再改 ChatStreamService，Phase 4 再做真正 Flux 流式。

---

## 结论

```text
Spring AI 1.1.8 + Spring Boot 3.5.16 + Java 21   ✅
真实 Gemini ChatClient 调用                      ✅
真实 Token usage                                 ✅
代理生效                                         ✅
中文/长文本                                      ✅
错误处理                                        部分验证
Legacy 138 测试                                  ✅
Legacy RAG/SSE                                   ✅
默认业务链路未切换                               ✅
```

**Phase 1 完成。停止，不进入 Phase 2。**

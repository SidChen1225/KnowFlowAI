# SPRING-AI-INTEGRATION-ANALYSIS

> KnowFlow AI — Spring AI 渐进式接入技术评估  
> 阶段：Phase 0（只读技术调研）  
> 日期：2026-12-07  
> 结论：**值得有条件引入，但不建议一次性替换自研 RAG / Provider 抽象**

---

## 1. 当前项目架构分析

### 1.1 运行基线

| 项目 | 当前值 |
|---|---|
| Java | 21 |
| Spring Boot | 3.5.16 |
| Spring Framework | 6.2.19 |
| Maven | 3.9.x |
| 数据库 | PostgreSQL 17.12 + pgvector 0.8.7 |
| 缓存 | Redis 7.4.12 |
| 消息 | RabbitMQ 4.1 |
| 前端 | Vue 3 + TypeScript + Vite |
| 后端测试 | 138 个通过 |

`pom.xml` 已经导入：

```xml
<spring-ai.version>1.1.8</spring-ai.version>

<dependencyManagement>
  <dependency>
    <groupId>org.springframework.ai</groupId>
    <artifactId>spring-ai-bom</artifactId>
    <version>1.1.8</version>
    <type>pom</type>
    <scope>import</scope>
  </dependency>
</dependencyManagement>
```

但当前**没有任何 Spring AI 直接依赖，也没有 Spring AI Bean**。BOM 是为未来阶段预留的。

### 1.2 当前 Chat 链路

```text
ChatController
  -> ChatStreamService.start
     -> ApplicationService
     -> SettingsService
     -> TenantModelConfigService
     -> ConversationService / MessageMapper
     -> RagRetriever
     -> RerankService
     -> ChatPromptBuilder
     -> ChatMessage(STREAMING) 落库
  -> ChatStreamService.write
     -> ChatProvider.complete
     -> SSE meta / citations / token / done
     -> ChatMessage(COMPLETED) 落库
     -> ChatSource 落库
     -> ai_usage_record 落库
```

关键代码：

- `ChatController` 使用 `StreamingResponseBody`，不是 WebFlux；
- `ChatStreamService` 是一个同步阻塞方法，由 Servlet 异步线程执行；
- `ChatStreamService.write` 在模型返回完整内容后，按 12 个字符切片发送 `token` 事件；
- 这是**伪流式**，不是供应商 token 流。

### 1.3 当前 Provider 抽象

```java
public interface ChatProvider {
    String model();
    boolean local();
    ChatCompletion complete(ChatRequestContext context, String modelOverride);
}
```

`ChatCompletion`：

```java
public record ChatCompletion(
    String content,
    String model,
    int inputTokens,
    int outputTokens,
    boolean local
) {}
```

实现：

- `LocalExtractiveChatProvider`
- `OpenAiChatProvider`

`ChatConfig` 在启动时根据 `knowflow.chat.provider` 创建唯一 Bean：

```text
local      -> LocalExtractiveChatProvider
openai     -> OpenAiChatProvider（OpenAI-compatible / Gemini 兼容层）
```

### 1.4 当前 Embedding 链路

```text
DocumentPipelineService
  -> EmbeddingProvider.embed
  -> pgvector document_chunk.embedding

RagRetriever
  -> EmbeddingProvider.embed(question)
  -> pgvector / pg_trgm
```

实现：

- `LocalHashEmbeddingProvider`
- `OpenAiEmbeddingProvider`

当前配置：

```dotenv
EMBEDDING_PROVIDER=openai
EMBEDDING_MODEL=gemini-embedding-001
EMBEDDING_DIMENSION=768
```

真实 Gemini Embedding 已验证：

```text
5 个 chunk
vector_dims = 768
model = gemini-embedding-001
```

### 1.5 当前 RAG 能力

保留在项目内部：

```text
KnowledgeAccessService
RagRetriever
RerankService
ChatPromptBuilder
ChatStreamService
ChatSource
ai_usage_record
```

当前没有使用：

- Spring AI `VectorStore`
- Spring AI `QuestionAnswerAdvisor`
- Spring AI `ChatMemory`
- Spring AI `EmbeddingModel`

---

## 2. Spring Boot 和 Java 版本

| 项目 | 当前版本 | Spring AI 1.1.8 要求 |
|---|---|---|
| Java | 21 | 17+，Java 21 可用 |
| Spring Boot | 3.5.16 | 官方文档支持 3.4.x / 3.5.x |
| Spring Framework | 6.2.19 | 由 Boot 3.5.16 管理 |

**不需要升级 Spring Boot。**

Spring AI 1.1.8 是当前 BOM 版本，和 Boot 3.5.x 属于同一兼容线。实施时应保持：

```text
Spring Boot 3.5.16 不变
Spring AI 1.1.8 不变
只新增 Spring AI starter
```

如果后续需要升级 Spring AI，必须单独做兼容性验证，不能和业务改造混在一起。

---

## 3. Spring AI 版本兼容性

### 3.1 推荐版本

```xml
<spring-ai.version>1.1.8</spring-ai.version>
```

当前 BOM 已存在，建议继续使用 1.1.8，不直接追最新 2.x。

### 3.2 推荐 starter

首选：

```xml
<dependency>
    <groupId>org.springframework.ai</groupId>
    <artifactId>spring-ai-starter-model-openai</artifactId>
</dependency>
```

原因：

- 当前 Gemini 已经通过 OpenAI-compatible 接口跑通；
- 可以复用现有 `CHAT_BASE_URL` / `CHAT_API_KEY` / `CHAT_MODEL` 语义；
- 未来切 OpenAI、DeepSeek、Ollama 等 OpenAI-compatible 服务更容易；
- 不需要把业务绑定到 Google GenAI SDK。

备选：

```xml
<dependency>
    <groupId>org.springframework.ai</groupId>
    <artifactId>spring-ai-starter-model-google-genai</artifactId>
</dependency>
```

适用于需要 Gemini 原生能力时：

- 原生 tool calling；
- Gemini 3 thinking；
- Google GenAI 缓存；
- Vertex AI 认证。

但代价是：

- 与 Google GenAI SDK 绑定更深；
- 当前自定义 HTTP 代理策略需要重新验证；
- 多供应商抽象需要额外适配。

### 3.3 版本兼容结论

```text
Spring Boot 3.5.16 + Spring AI 1.1.8 + Java 21
= 版本线兼容，可以进入 Phase 1 试验
```

但不能直接上线，必须先验证：

- Gemini OpenAI-compatible `/chat/completions` 路径；
- `completions-path` 配置；
- 代理；
- 流式响应；
- usage metadata；
- tool calling 是否被 Gemini OpenAI 兼容层支持。

---

## 4. Gemini 接入方案对比

### 方案 A：Spring AI OpenAI-compatible Starter

配置示意：

```yaml
spring:
  ai:
    openai:
      base-url: https://generativelanguage.googleapis.com/v1beta/openai
      api-key: ${CHAT_API_KEY}
      chat:
        completions-path: /chat/completions
        options:
          model: ${CHAT_MODEL}
          temperature: 0.2
```

需要注意：

Spring AI OpenAI 默认 completions path 是：

```text
/v1/chat/completions
```

而 Gemini 的 OpenAI-compatible base 是：

```text
https://generativelanguage.googleapis.com/v1beta/openai
```

如果直接使用默认 path，会拼成错误的：

```text
/v1beta/openai/v1/chat/completions
```

因此必须显式设置：

```yaml
spring.ai.openai.chat.completions-path=/chat/completions
```

这是 Phase 1 必须验证的第一项。

优点：

- 复用当前 Gemini OpenAI-compatible 接入；
- 未来可切 OpenAI / DeepSeek / Ollama；
- `ChatClient`、streaming、tool calling 都能用统一 API；
- 不绑定 Google SDK。

风险：

- Gemini 的 OpenAI-compatible 层对 tool calling / usage / streaming 的支持程度需要实测；
- Spring AI 自动配置的 HTTP 客户端是否继承当前 `HTTP_PROXY_HOST/PORT` 需要验证；
- 默认 path 与 Gemini base 不匹配。

### 方案 B：Spring AI Google GenAI Starter

配置示意：

```yaml
spring:
  ai:
    model:
      chat: google-genai
    google:
      genai:
        api-key: ${GEMINI_API_KEY}
        chat:
          options:
            model: gemini-3.5-flash-lite
```

优点：

- Gemini 原生能力完整；
- 官方 SDK；
- 原生 streaming / tool calling / thinking；
- 不需要 OpenAI 兼容层。

风险：

- 与 Google GenAI SDK 绑定；
- 当前项目自定义 `OutboundHttp` 代理不会自动生效，需要确认 SDK 代理配置；
- 未来切换 OpenAI/DeepSeek 需要第二套配置和适配；
- 与当前 `CHAT_BASE_URL` 语义不一致。

### 4.1 推荐

```text
第一阶段：OpenAI-compatible Starter
原因：当前 Gemini 已验证 OpenAI-compatible 接口，且保留多供应商能力。
后续阶段：如有 Gemini 原生 tool/MCP 需求，再评估 Google GenAI Starter。
```

---

## 5. ChatProvider 改造方案

### 5.1 保留 ChatProvider

建议保留：

```java
public interface ChatProvider {
    String model();
    boolean local();
    ChatCompletion complete(ChatRequestContext context, String modelOverride);
}
```

它是业务层和具体框架之间的**防腐层**。

不要让 `ChatStreamService` 直接依赖 `ChatClient` 或 `ChatModel`。

### 5.2 新增 SpringAiChatProvider

新增：

```text
com.knowflow.chat.provider.SpringAiChatProvider
```

实现：

```java
public class SpringAiChatProvider implements ChatProvider {
    private final ChatClient chatClient;
    private final String defaultModel;
    private final boolean local; // false

    @Override
    public ChatCompletion complete(ChatRequestContext context, String modelOverride) {
        ChatResponse response = chatClient.prompt()
            .user(context.prompt())
            .options(OpenAiChatOptions.builder()
                .model(resolveModel(modelOverride))
                .temperature(context.temperature())
                .maxTokens(context.maxTokens())
                .build())
            .call()
            .chatResponse();
        ...
    }
}
```

映射：

```text
response.getResult().getOutput().getText() -> content
response.getMetadata().getUsage().getPromptTokens() -> inputTokens
response.getMetadata().getUsage().getCompletionTokens() -> outputTokens
```

### 5.3 配置切换

不要复用 `CHAT_PROVIDER=openai` 作为框架开关，因为它当前表示“OpenAI-compatible HTTP”。

建议新增：

```dotenv
CHAT_FRAMEWORK=legacy        # legacy | spring-ai
```

或：

```yaml
knowflow:
  chat:
    framework: ${CHAT_FRAMEWORK:legacy}
```

规则：

```text
legacy   -> 当前 OpenAiChatProvider / LocalExtractiveChatProvider
spring-ai -> SpringAiChatProvider
```

默认必须是 `legacy`，避免 Phase 1 直接改变生产行为。

### 5.4 避免重复调用

必须保证：

```text
ChatConfig 只创建一个 ChatProvider Bean
```

不能出现：

```text
SpringAiChatProvider + OpenAiChatProvider
同时被注入 ChatStreamService
```

推荐：

```java
@Bean
@ConditionalOnProperty(
    name = "knowflow.chat.framework",
    havingValue = "spring-ai"
)
public ChatProvider springAiChatProvider(...) { ... }

@Bean
@ConditionalOnProperty(
    name = "knowflow.chat.framework",
    havingValue = "legacy",
    matchIfMissing = true
)
public ChatProvider legacyChatProvider(...) { ... }
```

并在测试中验证：

- 容器中只有一个 `ChatProvider`；
- 一次 Chat 只产生一次供应商请求；
- 用量记录只产生一条 CHAT 记录。

### 5.5 兼容现有调用方

`ChatStreamService` 暂时不改调用签名：

```java
ChatCompletion completion = chatProvider.complete(context, model);
```

这样 Phase 2 可以先切同步调用，不碰 SSE。

---

## 6. 真正流式 SSE 改造方案

### 6.1 Spring AI 的流式 API

Spring AI 1.1.8 提供：

```java
Flux<ChatResponse> stream = chatClient.prompt()
    .user(prompt)
    .stream()
    .chatResponse();
```

或：

```java
Flux<String> content = chatClient.prompt()
    .user(prompt)
    .stream()
    .content();
```

底层由 `StreamingChatModel` 实现。

### 6.2 与当前 Servlet SSE 的适配

当前项目是 Spring MVC，不是 WebFlux。

当前 `ChatController`：

```java
ResponseEntity<StreamingResponseBody>
```

建议保留当前事件格式：

```text
event: meta
event: citations
event: token
event: done
event: error
```

Phase 4 可选两种实现：

#### 方案 1：保留 StreamingResponseBody

`ChatStreamService.write` 内部订阅 `Flux`：

```java
Flux<ChatResponse> flux = streamingProvider.stream(context, model);

for (ChatResponse chunk : flux.toIterable()) {
    String token = chunk.getResult().getOutput().getText();
    if (token != null && !token.isEmpty()) {
        event(output, "token", Map.of("content", token));
        full.append(token);
    }
}
```

优点：

- 改动小；
- 保持现有 Controller 和前端 fetch；
- 仍能获得供应商 token 流；
- 现有 SSE 格式不变。

缺点：

- Servlet 异步线程仍被阻塞；
- 客户端断开通过 IOException 处理；
- 需要正确取消 Flux 订阅。

#### 方案 2：SseEmitter

改成 `SseEmitter` + `Flux.subscribe()`：

- 异步非阻塞；
- 客户端断开可 `Disposable.dispose()`；
- 但 Controller、测试、错误处理都要改。

建议：

```text
Phase 4 先采用 StreamingResponseBody + Flux.toIterable()
Phase 5 再评估 SseEmitter
```

### 6.3 消息持久化

当前流程：

```text
start -> 插入 assistant(STREAMING)
write -> 完成后设置 COMPLETED
```

真实流式必须调整：

```text
start       -> assistant(STREAMING)
每收到 token -> 追加内存 buffer；可周期性更新 content
正常结束     -> 设置 COMPLETED、tokens、latency、sources、usage
上游异常     -> 设置 FAILED，不设置 COMPLETED
客户端断开   -> 设置 STOPPED，不设置 COMPLETED
```

不得在流结束前写 `COMPLETED`。

### 6.4 Token 用量

Spring AI `ChatResponse` 的 metadata 可能包含 usage；流式场景要确认：

- 是否每个 chunk 都有 usage；
- 是否只在最后一个 chunk 有 usage；
- Gemini OpenAI-compatible 是否返回 usage。

建议：

```text
累计 token 文本
-> 从最后一个有效 usage 读取 input/output tokens
-> 无 usage 时回退估算，但记录 usageSource
```

当前 `ai_usage_record` 没有 `usage_source`，如果后续需要区分真实/估算，应新增字段；不要静默把估算当真实。

### 6.5 客户端断开

通过 `IOException` 捕获：

```java
catch (IOException io) {
    disposable.dispose(); // 如果使用 Flux 订阅
    markStopped(session);
    throw io;
}
```

不能把断开记录成 COMPLETED。

### 6.6 不重复调用

流式 Provider 只能调用一次供应商：

```text
ChatStreamService.write
  -> StreamingChatProvider.stream
  -> 一次 ChatClient.stream
```

不能在 `complete` 和 `stream` 中各自调用一次。

### 6.7 现有测试影响

当前 `ChatIntegrationTest` 断言：

- meta/citations/token/done；
- 消息持久化；
- `isMock`；
- 用量。

Phase 4 必须新增：

- token 顺序；
- 中途异常 -> FAILED；
- 客户端断开 -> STOPPED；
- usage 映射；
- done 只在完成后发送。

---

## 7. 自研 RAG 与 Spring AI 的职责划分

### 7.1 继续自研

```text
KnowledgeAccessService   租户与 ACL
RagRetriever             自定义 pgvector / lexical 检索
RerankService            自定义 Rerank
ChatPromptBuilder        自定义 Prompt 与引用编号
ChatSource / Citation    自定义引用溯源
ai_usage_record          自定义用量
document / chunk         自定义文档与向量管理
```

### 7.2 Spring AI 负责

```text
ChatClient / ChatModel
底层供应商 HTTP
流式 Chat
Tool Calling
MCP Client / Server（后续）
```

### 7.3 不使用的 Spring AI RAG 组件

本阶段明确不使用：

- `VectorStore`
- `QuestionAnswerAdvisor`
- `RetrievalAugmentationAdvisor`
- Spring AI 自动文档 ETL

原因：

- 当前 ACL 是数据库级多租户 + 部门 ACL；
- 当前 pgvector 查询是手写 SQL，包含 `tenant_id + kbIds`；
- 当前引用编号与 Prompt 格式已经稳定；
- 换成 Advisor 会重复实现 RAG，且容易绕过 ACL。

### 7.4 传递给 ChatClient

`ChatPromptBuilder` 继续生成最终 Prompt：

```java
String prompt = promptBuilder.build(question, rerank.ragChunks(), systemPrompt);
```

`SpringAiChatProvider` 只接收这个 Prompt：

```java
chatClient.prompt()
    .user(context.prompt())
    .options(...)
    .call();
```

不把 `RagChunk` 列表交给 Spring AI Advisor。

---

## 8. Embedding 迁移建议

### 8.1 当前不建议迁移

保留：

```text
EmbeddingProvider
OpenAiEmbeddingProvider
LocalHashEmbeddingProvider
DocumentPipelineService
RagRetriever
```

原因：

- 当前维度、模型、引用链路已经稳定；
- V6 正在设计 chunk 级模型隔离；
- 真实 Gemini Embedding 已验证 768 维；
- 迁移到 Spring AI `EmbeddingModel` 不会自动解决历史向量混用问题；
- 现在迁移会增加模型名称、维度、usage 和代理的不确定性。

### 8.2 未来可迁移的条件

如果未来迁移，必须同时满足：

```text
1. 入库和查询使用同一个 Spring AI EmbeddingModel
2. 模型名准确写入 document_chunk.embedding_model
3. 维度固定 768，并在启动时校验
4. 历史 chunk 通过迁移任务重新生成
5. 不允许新旧模型向量混查
6. usage 信息可从 Spring AI metadata 获取
```

### 8.3 V6 优先级

V6 的：

```text
document_chunk.embedding_model
document_chunk.embedding_dimension
document_chunk.embedding_status
```

比 Spring AI Embedding 迁移更优先。

---

## 9. MCP 和 Tool Calling 扩展设计

本阶段不实施。

### 9.1 Tool Calling

未来可使用：

```java
@Tool(description = "查询当前用户可访问的知识库")
List<KnowledgeBaseSummary> listKnowledgeBases(ToolContext context) { ... }
```

```java
chatClient.prompt()
    .tools(knowledgeTools)
    .user(question)
    .call();
```

工具执行时必须：

- 从显式 `ToolContext` 获取 `tenantId` / `userId`；
- 重新查询 `sys_tenant_member`；
- 调用 `KnowledgeAccessService`；
- 不信任模型参数中的 tenantId；
- 不通过 ThreadLocal 继承 HTTP 请求上下文；
- 所有工具只读优先，写工具需要独立权限。

### 9.2 MCP Client

未来可接入：

```text
spring-ai-starter-mcp-client
```

用于调用外部 MCP Server：

- 文件系统；
- 内部运维工具；
- 其他知识服务。

必须：

- 工具白名单；
- 外部 MCP Server 身份认证；
- 不允许模型直接访问数据库；
- 不允许把 API Key 传给 MCP Server。

### 9.3 MCP Server

可将 KnowFlow 的只读能力暴露为 MCP Server：

```text
list_knowledge_bases
search_knowledge_base
get_document_status
```

每个工具都要经过：

```text
认证 -> 租户校验 -> 成员校验 -> 部门 ACL -> 业务查询
```

不能只靠 MCP 传输层认证。

### 9.4 Agent

后续再考虑：

- 多步工具调用；
- 计划/执行；
- 审批；
- 写操作。

本阶段不引入 Agent 框架。

---

## 10. 分阶段实施计划

### Phase 0：技术调研与兼容性确认

状态：**当前阶段**

修改：

```text
无 Java / pom / SQL / 配置修改
仅新增本报告
```

验收：

- 版本兼容结论；
- Gemini 接入方案对比；
- ChatProvider 改造方案；
- 流式方案；
- 风险清单。

### Phase 1：引入依赖 + 独立 Demo

新增：

```text
pom.xml（仅新增 starter，不接业务）
src/test/java/.../SpringAiProviderSmokeTest.java
```

建议依赖：

```xml
<dependency>
  <groupId>org.springframework.ai</groupId>
  <artifactId>spring-ai-starter-model-openai</artifactId>
</dependency>
```

配置：

```yaml
spring:
  ai:
    openai:
      base-url: https://generativelanguage.googleapis.com/v1beta/openai
      api-key: ${CHAT_API_KEY}
      chat:
        completions-path: /chat/completions
```

要求：

- 不接入生产 ChatStreamService；
- 使用独立测试或临时 CommandLineRunner；
- 验证真实 Gemini 请求；
- 验证代理；
- 验证 path；
- 验证 usage；
- 验证流式。

验收：

```text
一次真实 Gemini 调用成功
一次 Flux 流式调用成功
无业务代码切换
```

回滚：

```text
删除依赖和 Demo 类
```

### Phase 2：SpringAiChatProvider（同步）

新增：

```text
SpringAiChatProvider.java
SpringAiChatConfig.java
```

修改：

```text
ChatConfig（条件分支）
KnowFlowProperties（framework 配置）
```

不改：

```text
ChatStreamService
RAG
Embedding
```

测试：

- ChatClient 请求体；
- model/temperature/maxTokens；
- usage 映射；
- Gemini 真实调用；
- 只有一个 ChatProvider Bean；
- 一次请求只调用一次供应商。

验收：

```text
CHAT_FRAMEWORK=spring-ai 时走 ChatClient
CHAT_FRAMEWORK=legacy 时走旧实现
```

回滚：

```text
CHAT_FRAMEWORK=legacy
```

### Phase 3：切换 ChatStreamService

修改：

```text
ChatStreamService
ChatStreamSession（如需要）
```

目标：

- 通过 `ChatProvider` 调用；
- 不直接依赖 ChatClient；
- 保持非流式行为不变；
- 增加双跑对比测试。

测试：

- Chat 集成测试；
- 参数注入；
- 应用级 Prompt；
- 引用；
- 用量；
- 租户隔离。

验收：

```text
旧行为完全兼容
Spring AI 只替换底层 Chat 调用
```

回滚：

```text
切换配置回 legacy
```

### Phase 4：真正流式 SSE

新增：

```text
StreamingChatProvider.java
ChatStreamChunk.java
```

修改：

```text
SpringAiChatProvider
ChatStreamService.write
ChatController（可能改为 SseEmitter）
```

要求：

- 真流式；
- 保留 meta/citations/token/done/error；
- 完成后才 COMPLETED；
- 断开 STOPPED；
- 异常 FAILED；
- usage 真实。

测试：

- token 顺序；
- 中途取消；
- 上游 429/500；
- 客户端断开；
- 消息最终状态；
- 用量。

回滚：

```text
关闭 use-streaming，回到完整响应后切片
```

### Phase 5：回归与性能

测试：

- 全量 138 测试 + 新增；
- 真实 Gemini Chat；
- 真实 Gemini Embedding；
- RAG/ACL/API Key/SSE；
- 并发/超时/限流；
- 内存和线程；
- 慢客户端。

### Phase 6：MCP / Tool Calling

单独评估，不纳入本次。

可能新增：

```text
spring-ai-starter-mcp-client
spring-ai-starter-mcp-server-webmvc
KnowledgeTool
KnowledgeToolContext
```

---

## 11. 风险分析

### P0/P1

1. **重复调用供应商**
   - 如果 Spring AI 和旧 Provider 同时装配，可能一次提问调用两次。
   - 必须通过条件 Bean 和唯一 `ChatProvider` 测试防止。

2. **Gemini OpenAI-compatible 路径错误**
   - 默认 `/v1/chat/completions` 与 `/v1beta/openai` 组合可能拼接错误。
   - 必须显式设置 `completions-path`。

3. **代理不生效**
   - Spring AI 自动配置的 HTTP 客户端未必继承当前 `HTTP_PROXY_HOST/PORT`。
   - Phase 1 必须先验证代理。

4. **流式状态错误**
   - 当前 `write` 在完成后才 COMPLETED；
   - 改成 Flux 后，任何异常都不能提前 COMPLETED。

5. **usage 不准确**
   - 当前 Chat usage 来自供应商；
   - 流式 usage 可能只在最后一个 chunk；
   - 需要回退策略和 `usageSource` 标记。

6. **Embedding 历史混用**
   - 当前旧 KB 是 local-hash；
   - 不能因为引入 Spring AI 而忽略 V6 模型隔离。

### P2

- Spring AI 依赖引入 Reactor，增加包体和线程模型；
- 自动配置可能创建不需要的 Bean；
- 多供应商配置复杂度增加；
- 1.1.8 的 API 与未来 2.x 存在迁移成本；
- Tool Calling 是否被 Gemini OpenAI 兼容层完整支持需要实测。

---

## 12. 测试与验收标准

### 12.1 Phase 1 验收

```text
Spring AI starter 可启动
ChatClient 可注入
真实 Gemini 非流式请求 200
真实 Gemini 流式请求可消费
代理生效
usage 可读取
不改变生产 ChatStreamService
```

### 12.2 Phase 2 验收

```text
legacy / spring-ai 配置切换
只有一个 ChatProvider Bean
一次 Chat 只有一次供应商请求
模型/温度/maxTokens 正确
usage 正确落库
```

### 12.3 Phase 3 验收

```text
现有 ChatIntegrationTest 通过
RAG/ACL/引用/用量/租户隔离不回归
```

### 12.4 Phase 4 验收

```text
token 真实流式
done 只在完成后
error 正确
客户端断开 STOPPED
上游异常 FAILED
usage 正确
```

### 12.5 全局验收

```text
138+ 现有测试通过
真实 Gemini Chat 通过
真实 Gemini Embedding 通过
V6 历史向量隔离通过
API Key / 部门 ACL 通过
```

---

## 13. 最终推荐架构图

```mermaid
flowchart LR
    WEB[Vue 3] --> CTRL[ChatController]
    CTRL --> SVC[ChatStreamService]
    SVC --> ACL[KnowledgeAccessService]
    ACL --> RET[RagRetriever 自研]
    RET --> RR[RerankService 自研]
    RR --> PB[ChatPromptBuilder 自研]
    PB --> CP[ChatProvider 防腐层]
    CP -->|legacy| OLD[OpenAiChatProvider]
    CP -->|spring-ai| SAI[SpringAiChatProvider]
    SAI --> CC[ChatClient / ChatModel]
    CC --> GEM[Gemini API]
    OLD --> GEM

    RET --> PG[(PostgreSQL + pgvector)]
    SVC --> DB[(chat_message / chat_source / ai_usage_record)]
```

---

## 14. 最终结论

### 是否值得引入 Spring AI？

**值得，但有条件。**

值得的部分：

- 真正流式 Chat；
- 统一 ChatModel/ChatClient；
- 未来 Tool Calling；
- MCP Client/Server；
- 多供应商适配；
- 减少底层 HTTP 维护成本。

不值得现在替换的部分：

- 自研 RAG；
- 多租户 ACL；
- 部门 ACL；
- pgvector 检索；
- 文档解析/切片；
- Embedding 数据管理；
- Rerank；
- 引用溯源；
- ChatPromptBuilder；
- 用量记录。

### 推荐接入方式

```text
1. 保留 ChatProvider 作为防腐层
2. 新增 SpringAiChatProvider
3. 使用 spring-ai-starter-model-openai
4. 对接当前 Gemini OpenAI-compatible 接口
5. 默认 CHAT_FRAMEWORK=legacy
6. Phase 1 先独立 Demo 验证代理/path/usage/streaming
7. Phase 2 再切换 Provider
8. 不引入 VectorStore / QuestionAnswerAdvisor
9. 不迁移 Embedding
10. MCP/Tool Calling 放 Phase 6
```

### 推荐结论

```text
Spring AI 适合作为“模型调用层”引入。
不适合作为“RAG/ACL/向量数据层”引入。
```

**Phase 0 到此停止，不进入 Phase 1，不修改 Java、pom、Flyway、数据库或配置。**

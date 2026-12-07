package com.knowflow.chat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.knowflow.chat.provider.ChatCompletion;
import com.knowflow.chat.provider.ChatProvider;
import com.knowflow.chat.provider.ChatRequestContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class LlmParameterIntegrationTest {

    private static final String TENANT_HEADER = "X-Tenant-Id";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private ChatProvider chatProvider;

    private final List<ChatRequestContext> captured = new CopyOnWriteArrayList<>();

    @BeforeEach
    void setUpProvider() {
        captured.clear();
        when(chatProvider.model()).thenReturn("recording-model");
        when(chatProvider.complete(any(), anyString())).thenAnswer(invocation -> {
            ChatRequestContext context = invocation.getArgument(0);
            captured.add(context);
            return new ChatCompletion("mock answer", "recording-model", 12, 4, false);
        });
    }

    @AfterEach
    void cleanup() {
        jdbcTemplate.update("""
                DELETE FROM sys_refresh_token
                WHERE user_id IN (SELECT id FROM sys_user WHERE username LIKE 'p73llm_%')
                """);
        jdbcTemplate.update("""
                DELETE FROM sys_tenant
                WHERE owner_user_id IN (SELECT id FROM sys_user WHERE username LIKE 'p73llm_%')
                """);
        jdbcTemplate.update("DELETE FROM sys_user WHERE username LIKE 'p73llm_%'");
    }

    @Test
    void defaultsRealtimeUpdateAndApiKeyUseTenantValues() throws Exception {
        JsonNode tenantA = register();
        long a = tenantA.path("workspaces").path(0).path("id").asLong();
        String tokenA = tenantA.path("accessToken").asText();

        String defaultSse = chatJwt(tokenA, a, "default-tenant-a");
        assertThat(defaultSse).contains("event: meta", "event: citations", "event: token", "event: done");
        assertThat(captured.getFirst().temperature()).isEqualTo(0.2);
        assertThat(captured.getFirst().maxTokens()).isEqualTo(1024);

        configure(tokenA, a, 0.9, 2048);
        chatJwt(tokenA, a, "updated-tenant-a");
        assertThat(captured.get(1).temperature()).isEqualTo(0.9);
        assertThat(captured.get(1).maxTokens()).isEqualTo(2048);

        JsonNode tenantB = register();
        long b = tenantB.path("workspaces").path(0).path("id").asLong();
        String tokenB = tenantB.path("accessToken").asText();
        configure(tokenB, b, 0.3, 700);
        String key = createApiKey(tokenB, b);
        String keySse = chatApiKey(key, "api-key-tenant-b");
        assertThat(keySse).contains("event: token", "event: done");
        ChatRequestContext apiKeyContext = captured.getLast();
        assertThat(apiKeyContext.temperature()).isEqualTo(0.3);
        assertThat(apiKeyContext.maxTokens()).isEqualTo(700);
    }

    @Test
    void multiTenantValuesAndInvalidInputBoundariesAreEnforced() throws Exception {
        JsonNode tenantA = register();
        JsonNode tenantB = register();
        long a = tenantA.path("workspaces").path(0).path("id").asLong();
        long b = tenantB.path("workspaces").path(0).path("id").asLong();
        String tokenA = tenantA.path("accessToken").asText();
        String tokenB = tenantB.path("accessToken").asText();

        configure(tokenA, a, 0.2, 1024);
        configure(tokenB, b, 0.8, 2048);
        chatJwt(tokenA, a, "multi-a");
        chatJwt(tokenB, b, "multi-b");

        assertThat(valueFor("multi-a").temperature()).isEqualTo(0.2);
        assertThat(valueFor("multi-a").maxTokens()).isEqualTo(1024);
        assertThat(valueFor("multi-b").temperature()).isEqualTo(0.8);
        assertThat(valueFor("multi-b").maxTokens()).isEqualTo(2048);

        assertThat(putModels(tokenA, a, -0.01, 1024)).isEqualTo(400);
        assertThat(putModels(tokenA, a, 2.01, 1024)).isEqualTo(400);
        assertThat(putModels(tokenA, a, 0.5, 0)).isEqualTo(400);
        assertThat(putModels(tokenA, a, 0.5, 32_769)).isEqualTo(400);
    }

    @Test
    void concurrentTenantRequestsDoNotMixParameters() throws Exception {
        JsonNode tenantA = register();
        JsonNode tenantB = register();
        long a = tenantA.path("workspaces").path(0).path("id").asLong();
        long b = tenantB.path("workspaces").path(0).path("id").asLong();
        String tokenA = tenantA.path("accessToken").asText();
        String tokenB = tenantB.path("accessToken").asText();
        configure(tokenA, a, 0.15, 1111);
        configure(tokenB, b, 0.85, 2222);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Future<String> first = pool.submit(() -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                return chatJwt(tokenA, a, "concurrent-a");
            });
            Future<String> second = pool.submit(() -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                return chatJwt(tokenB, b, "concurrent-b");
            });
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            go.countDown();
            assertThat(first.get(15, TimeUnit.SECONDS)).contains("event: done");
            assertThat(second.get(15, TimeUnit.SECONDS)).contains("event: done");
        } finally {
            pool.shutdownNow();
        }

        assertThat(valueFor("concurrent-a").temperature()).isEqualTo(0.15);
        assertThat(valueFor("concurrent-a").maxTokens()).isEqualTo(1111);
        assertThat(valueFor("concurrent-b").temperature()).isEqualTo(0.85);
        assertThat(valueFor("concurrent-b").maxTokens()).isEqualTo(2222);
    }

    @Test
    void historicalInvalidDatabaseConfigFallsBackToDefaults() throws Exception {
        JsonNode tenant = register();
        long tenantId = tenant.path("workspaces").path(0).path("id").asLong();
        jdbcTemplate.update("""
                INSERT INTO tenant_setting (tenant_id, setting_key, setting_value)
                VALUES (?, 'models', ?::jsonb)
                """, tenantId, """
                {"llmTemperature": 9.0, "llmMaxTokens": 0}
                """);
        chatJwt(tenant.path("accessToken").asText(), tenantId, "invalid-history");
        assertThat(captured.getFirst().temperature()).isEqualTo(0.2);
        assertThat(captured.getFirst().maxTokens()).isEqualTo(1024);
    }

    private ChatRequestContext valueFor(String question) {
        return captured.stream()
                .filter(context -> question.equals(context.question()))
                .findFirst()
                .orElseThrow();
    }

    private String chatJwt(String token, long tenantId, String question) throws Exception {
        MvcResult initial = mockMvc.perform(post("/api/v1/chat/stream")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header(TENANT_HEADER, tenantId)
                        .accept(MediaType.TEXT_EVENT_STREAM)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("question", question))))
                .andExpect(request().asyncStarted())
                .andReturn();
        return mockMvc.perform(asyncDispatch(initial))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private String chatApiKey(String key, String question) throws Exception {
        MvcResult initial = mockMvc.perform(post("/api/v1/chat/stream")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + key)
                        .accept(MediaType.TEXT_EVENT_STREAM)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("question", question))))
                .andExpect(request().asyncStarted())
                .andReturn();
        return mockMvc.perform(asyncDispatch(initial))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private void configure(String token, long tenantId, double temperature, int maxTokens)
            throws Exception {
        assertThat(putModels(token, tenantId, temperature, maxTokens)).isEqualTo(200);
    }

    private int putModels(String token, long tenantId, double temperature, int maxTokens)
            throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("llmModel", "gpt-4o-mini");
        body.put("llmEndpoint", "https://example.invalid/v1");
        body.put("llmTemperature", temperature);
        body.put("llmMaxTokens", maxTokens);
        body.put("rerankEnabled", false);
        body.put("rerankModel", "local-lexical");
        body.put("rerankScoreThreshold", 0.0);
        body.put("topK", 5);
        body.put("chunkSize", 512);
        body.put("chunkOverlap", 64);
        return mockMvc.perform(put("/api/v1/settings/models")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andReturn().getResponse().getStatus();
    }

    private String createApiKey(String token, long tenantId) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/settings/api-keys")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header(TENANT_HEADER, tenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "LLM Parameter Key",
                                "scopes", java.util.List.of("chat:use", "knowledge:read")
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("secret").asText();
    }

    private JsonNode register() throws Exception {
        String username = "p73llm_" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult result = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", username,
                                "email", username + "@example.com",
                                "password", "Test123456"
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).path("data");
    }
}

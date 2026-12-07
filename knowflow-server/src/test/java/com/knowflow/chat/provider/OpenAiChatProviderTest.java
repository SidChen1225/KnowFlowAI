package com.knowflow.chat.provider;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

class OpenAiChatProviderTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final List<JsonNode> requests = new CopyOnWriteArrayList<>();
    private HttpServer server;
    private OpenAiChatProvider provider;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            requests.add(objectMapper.readTree(exchange.getRequestBody()));
            byte[] body = """
                    {"choices":[{"message":{"content":"ok"}}],
                     "usage":{"prompt_tokens":3,"completion_tokens":2}}
                    """.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        provider = new OpenAiChatProvider(
                "http://127.0.0.1:" + server.getAddress().getPort() + "/v1",
                "test-key",
                "deployment-model",
                0.2,
                1024
        );
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void requestOverridesAreWrittenToHttpBody() {
        provider.complete(new ChatRequestContext(
                "q", "prompt", List.of(), 0.8, 2048
        ), "tenant-model");

        assertThat(requests).hasSize(1);
        JsonNode body = requests.getFirst();
        assertThat(body.path("model").asText()).isEqualTo("tenant-model");
        assertThat(body.path("temperature").asDouble()).isEqualTo(0.8);
        assertThat(body.path("max_tokens").asInt()).isEqualTo(2048);
    }

    @Test
    void nullAndInvalidOverridesFallBackToProviderDefaults() {
        provider.complete(new ChatRequestContext("q", "prompt", List.of()), null);
        provider.complete(new ChatRequestContext(
                "q", "prompt", List.of(), 9.0, 0
        ), null);

        assertThat(requests).hasSize(2);
        for (JsonNode body : requests) {
            assertThat(body.path("temperature").asDouble()).isEqualTo(0.2);
            assertThat(body.path("max_tokens").asInt()).isEqualTo(1024);
        }
    }
}

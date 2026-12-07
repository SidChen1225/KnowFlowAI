package com.knowflow.chat.provider;

import com.fasterxml.jackson.databind.JsonNode;
import com.knowflow.common.config.KnowFlowProperties;
import com.knowflow.common.exception.BusinessException;
import com.knowflow.common.exception.ErrorCode;
import com.knowflow.common.http.OutboundHttp;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.List;
import java.util.Map;

public class OpenAiChatProvider implements ChatProvider {

    private static final int MAX_ATTEMPTS = 3;

    private final RestClient client;
    private final String model;
    private final double temperature;
    private final int maxTokens;

    public OpenAiChatProvider(
            String baseUrl,
            String apiKey,
            String model,
            double temperature,
            int maxTokens
    ) {
        this(baseUrl, apiKey, model, temperature, maxTokens, null);
    }

    public OpenAiChatProvider(
            String baseUrl,
            String apiKey,
            String model,
            double temperature,
            int maxTokens,
            KnowFlowProperties.HttpProxy proxy
    ) {
        this.client = OutboundHttp.restClient(baseUrl, apiKey, proxy);
        this.model = model;
        this.temperature = temperature;
        this.maxTokens = maxTokens;
    }

    @Override
    public String model() {
        return model;
    }

    @Override
    public boolean local() {
        return false;
    }

    @Override
    public ChatCompletion complete(ChatRequestContext context, String modelOverride) {
        String targetModel = modelOverride == null || modelOverride.isBlank()
                ? model
                : modelOverride;
        double requestTemperature = context.temperature() == null
                ? temperature
                : context.temperature();
        if (requestTemperature < 0 || requestTemperature > 2) {
            requestTemperature = temperature;
        }
        int requestMaxTokens = context.maxTokens() == null
                ? maxTokens
                : context.maxTokens();
        if (requestMaxTokens < 1 || requestMaxTokens > 32_768) {
            requestMaxTokens = maxTokens;
        }

        RestClientResponseException lastHttp = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                return invoke(targetModel, context.prompt(), requestTemperature, requestMaxTokens);
            } catch (BusinessException ex) {
                throw ex;
            } catch (RestClientResponseException ex) {
                lastHttp = ex;
                if (attempt < MAX_ATTEMPTS && isRetryable(ex.getStatusCode().value())) {
                    sleep(400L * attempt);
                    continue;
                }
                break;
            } catch (Exception ex) {
                Throwable root = rootCause(ex);
                throw new BusinessException(
                        ErrorCode.SERVICE_UNAVAILABLE,
                        "Chat 服务不可用: " + root.getClass().getSimpleName()
                                + (root.getMessage() == null || root.getMessage().isBlank()
                                ? ""
                                : (" - " + root.getMessage())),
                        ex
                );
            }
        }
        String detail = lastHttp == null
                ? ""
                : (": " + lastHttp.getStatusCode().value() + " " + truncate(lastHttp.getResponseBodyAsString()));
        throw new BusinessException(
                ErrorCode.SERVICE_UNAVAILABLE,
                "Chat 服务不可用" + detail,
                lastHttp
        );
    }

    private ChatCompletion invoke(
            String targetModel,
            String prompt,
            double requestTemperature,
            int requestMaxTokens
    ) {
        JsonNode response = client.post()
                .uri("/chat/completions")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of(
                        "model", targetModel,
                        "messages", List.of(Map.of(
                                "role", "user",
                                "content", prompt
                        )),
                        "temperature", requestTemperature,
                        "max_tokens", requestMaxTokens
                ))
                .retrieve()
                .body(JsonNode.class);
        if (response == null) {
            throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, "Chat 服务响应为空");
        }
        String content = response.path("choices").path(0)
                .path("message").path("content").asText("");
        if (content.isBlank()) {
            throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, "Chat 服务未返回内容");
        }
        int input = response.path("usage").path("prompt_tokens").asInt(0);
        int output = response.path("usage").path("completion_tokens").asInt(0);
        return new ChatCompletion(content, targetModel, input, output, false);
    }

    private static boolean isRetryable(int status) {
        return status == 429 || status == 503;
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private static String truncate(String body) {
        if (body == null || body.isBlank()) {
            return "";
        }
        String compact = body.replace('\n', ' ').trim();
        return compact.length() <= 240 ? compact : compact.substring(0, 240) + "...";
    }

    private static Throwable rootCause(Throwable ex) {
        Throwable current = ex;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        return current;
    }
}

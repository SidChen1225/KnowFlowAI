package com.knowflow.embedding;

import com.fasterxml.jackson.databind.JsonNode;
import com.knowflow.common.config.KnowFlowProperties;
import com.knowflow.common.exception.BusinessException;
import com.knowflow.common.exception.ErrorCode;
import com.knowflow.common.http.OutboundHttp;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class OpenAiEmbeddingProvider implements EmbeddingProvider {

    private final RestClient client;
    private final String model;
    private final int dimension;

    public OpenAiEmbeddingProvider(String baseUrl, String apiKey, String model, int dimension) {
        this(baseUrl, apiKey, model, dimension, null);
    }

    public OpenAiEmbeddingProvider(
            String baseUrl,
            String apiKey,
            String model,
            int dimension,
            KnowFlowProperties.HttpProxy proxy
    ) {
        this.client = OutboundHttp.restClient(baseUrl, apiKey, proxy);
        this.model = model;
        this.dimension = dimension;
    }

    @Override
    public String model() {
        return model;
    }

    @Override
    public int dimension() {
        return dimension;
    }

    @Override
    public List<float[]> embed(List<String> texts) {
        return embedWithUsage(texts).vectors();
    }

    @Override
    public EmbeddingBatch embedWithUsage(List<String> texts) {
        try {
            // Send dimensions so Matryoshka models (e.g. gemini-embedding-001)
            // match EMBEDDING_DIMENSION / pgvector column size instead of their
            // full native width (3072).
            JsonNode response = client.post()
                    .uri("/embeddings")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of(
                            "model", model,
                            "input", texts,
                            "dimensions", dimension
                    ))
                    .retrieve()
                    .body(JsonNode.class);
            if (response == null || !response.path("data").isArray()) {
                throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, "Embedding 服务响应无效");
            }
            List<float[]> vectors = new ArrayList<>();
            for (JsonNode item : response.path("data")) {
                JsonNode embedding = item.path("embedding");
                if (!embedding.isArray() || embedding.size() != dimension) {
                    throw new BusinessException(
                            ErrorCode.SERVICE_UNAVAILABLE,
                            "Embedding 维度与配置不一致"
                    );
                }
                float[] vector = new float[dimension];
                for (int i = 0; i < dimension; i++) {
                    vector[i] = (float) embedding.get(i).asDouble();
                }
                vectors.add(vector);
            }
            if (vectors.size() != texts.size()) {
                throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, "Embedding 返回数量不一致");
            }

            int providerTokens = response.path("usage").path("prompt_tokens").asInt(-1);
            if (providerTokens < 0) {
                providerTokens = response.path("usage").path("total_tokens").asInt(-1);
            }
            if (providerTokens >= 0) {
                return new EmbeddingBatch(vectors, providerTokens, "provider");
            }
            int estimated = texts.stream()
                    .mapToInt(text -> Math.max(1, (text == null ? 0 : text.length()) / 4))
                    .sum();
            return new EmbeddingBatch(vectors, estimated, "estimated");
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            Throwable root = rootCause(ex);
            throw new BusinessException(
                    ErrorCode.SERVICE_UNAVAILABLE,
                    "Embedding 服务不可用: " + root.getClass().getSimpleName()
                            + (root.getMessage() == null || root.getMessage().isBlank()
                            ? ""
                            : (" - " + root.getMessage())),
                    ex
            );
        }
    }

    private static Throwable rootCause(Throwable ex) {
        Throwable current = ex;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        return current;
    }
}

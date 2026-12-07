package com.knowflow.rerank;

import com.fasterxml.jackson.databind.JsonNode;
import com.knowflow.chat.rag.RagChunk;
import com.knowflow.common.config.KnowFlowProperties;
import com.knowflow.common.exception.BusinessException;
import com.knowflow.common.exception.ErrorCode;
import com.knowflow.common.http.OutboundHttp;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class OpenAiRerankProvider implements RerankProvider {

    private final RestClient client;
    private final String model;

    public OpenAiRerankProvider(String baseUrl, String apiKey, String model) {
        this(baseUrl, apiKey, model, null);
    }

    public OpenAiRerankProvider(
            String baseUrl,
            String apiKey,
            String model,
            KnowFlowProperties.HttpProxy proxy
    ) {
        this.client = OutboundHttp.restClient(baseUrl, apiKey, proxy);
        this.model = model;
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
    public List<RerankScore> rerank(String query, List<RagChunk> chunks, int topN) {
        try {
            JsonNode response = client.post()
                    .uri("/rerank")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of(
                            "model", model,
                            "query", query,
                            "documents", chunks.stream().map(RagChunk::content).toList(),
                            "top_n", topN
                    ))
                    .retrieve()
                    .body(JsonNode.class);
            if (response == null || !response.path("results").isArray()) {
                throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, "Rerank 服务响应无效");
            }
            List<RerankScore> scores = new ArrayList<>();
            for (JsonNode item : response.path("results")) {
                scores.add(new RerankScore(
                        item.path("index").asInt(),
                        clamp(item.path("relevance_score").asDouble())
                ));
            }
            return scores;
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, "Rerank 服务不可用", ex);
        }
    }

    private double clamp(double value) {
        return Math.max(0.0, Math.min(1.0, value));
    }
}

package com.knowflow.embedding;

import com.knowflow.common.config.KnowFlowProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

@Configuration
public class EmbeddingConfig {

    @Bean
    public EmbeddingProvider embeddingProvider(KnowFlowProperties properties) {
        KnowFlowProperties.Embedding config = properties.getEmbedding();
        String provider = config.getProvider() == null
                ? "local"
                : config.getProvider().trim().toLowerCase();
        if ("openai".equals(provider)) {
            if (!StringUtils.hasText(config.getBaseUrl())
                    || !StringUtils.hasText(config.getApiKey())
                    || !StringUtils.hasText(config.getModel())) {
                throw new IllegalStateException(
                        "EMBEDDING_BASE_URL / EMBEDDING_API_KEY / EMBEDDING_MODEL are required"
                );
            }
            return new OpenAiEmbeddingProvider(
                    config.getBaseUrl(),
                    config.getApiKey(),
                    config.getModel(),
                    properties.getEmbeddingDimension(),
                    properties.getHttpProxy()
            );
        }

        boolean production = "prod".equalsIgnoreCase(properties.getEnvironment())
                || "production".equalsIgnoreCase(properties.getEnvironment());
        if (production && !config.isAllowLocalInProduction()) {
            throw new IllegalStateException(
                    "local-hash embeddings are forbidden in production; configure EMBEDDING_PROVIDER=openai"
            );
        }
        return new LocalHashEmbeddingProvider(properties.getEmbeddingDimension());
    }
}

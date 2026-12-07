package com.knowflow.rerank;

import com.knowflow.common.config.KnowFlowProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

@Configuration
public class RerankConfig {

    @Bean
    public RerankProvider rerankProvider(KnowFlowProperties properties) {
        KnowFlowProperties.Rerank config = properties.getRerank();
        String provider = config.getProvider() == null
                ? "local"
                : config.getProvider().trim().toLowerCase();
        if ("openai".equals(provider)) {
            if (!StringUtils.hasText(config.getBaseUrl())
                    || !StringUtils.hasText(config.getApiKey())
                    || !StringUtils.hasText(config.getModel())) {
                throw new IllegalStateException(
                        "RERANK_BASE_URL / RERANK_API_KEY / RERANK_MODEL are required"
                );
            }
            return new OpenAiRerankProvider(
                    config.getBaseUrl(),
                    config.getApiKey(),
                    config.getModel(),
                    properties.getHttpProxy()
            );
        }
        boolean production = "prod".equalsIgnoreCase(properties.getEnvironment())
                || "production".equalsIgnoreCase(properties.getEnvironment());
        if (production && !config.isAllowLocalInProduction()) {
            throw new IllegalStateException(
                    "local lexical rerank is forbidden in production; configure RERANK_PROVIDER=openai"
            );
        }
        return new LocalLexicalRerankProvider(config.getModel());
    }
}

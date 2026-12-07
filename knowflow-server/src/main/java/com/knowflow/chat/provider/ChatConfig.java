package com.knowflow.chat.provider;

import com.knowflow.common.config.KnowFlowProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

@Configuration
public class ChatConfig {

    @Bean
    public ChatProvider chatProvider(KnowFlowProperties properties) {
        KnowFlowProperties.Chat config = properties.getChat();
        String provider = config.getProvider() == null
                ? "local"
                : config.getProvider().trim().toLowerCase();
        if ("openai".equals(provider)) {
            if (!StringUtils.hasText(config.getBaseUrl())
                    || !StringUtils.hasText(config.getApiKey())
                    || !StringUtils.hasText(config.getModel())) {
                throw new IllegalStateException(
                        "CHAT_BASE_URL / CHAT_API_KEY / CHAT_MODEL are required"
                );
            }
            return new OpenAiChatProvider(
                    config.getBaseUrl(),
                    config.getApiKey(),
                    config.getModel(),
                    config.getTemperature(),
                    config.getMaxTokens(),
                    properties.getHttpProxy()
            );
        }

        boolean production = "prod".equalsIgnoreCase(properties.getEnvironment())
                || "production".equalsIgnoreCase(properties.getEnvironment());
        if (production && !config.isAllowLocalInProduction()) {
            throw new IllegalStateException(
                    "local extractive chat is forbidden in production; configure CHAT_PROVIDER=openai"
            );
        }
        return new LocalExtractiveChatProvider(config.getModel());
    }
}

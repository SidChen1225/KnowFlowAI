package com.knowflow.ai.integration.springai.config;

import com.knowflow.common.config.KnowFlowProperties;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

import java.net.InetSocketAddress;
import java.net.ProxySelector;
import java.net.http.HttpClient;
import java.time.Duration;

/**
 * Isolated Spring AI demo wiring.
 *
 * <p>This profile never supplies the application's ChatProvider bean and is not
 * used by ChatStreamService. The legacy provider remains the production path.</p>
 */
@Configuration
@Profile("spring-ai-demo")
public class SpringAiDemoConfig {

    @Bean
    public OpenAiApi springAiDemoOpenAiApi(KnowFlowProperties properties) {
        KnowFlowProperties.Chat chat = properties.getChat();
        if (!StringUtils.hasText(chat.getBaseUrl())
                || !StringUtils.hasText(chat.getApiKey())
                || !StringUtils.hasText(chat.getModel())) {
            throw new IllegalStateException(
                    "CHAT_BASE_URL / CHAT_API_KEY / CHAT_MODEL are required for spring-ai-demo"
            );
        }

        HttpClient.Builder httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(20));
        KnowFlowProperties.HttpProxy proxy = properties.getHttpProxy();
        if (proxy != null
                && StringUtils.hasText(proxy.getHost())
                && proxy.getPort() > 0
                && proxy.getPort() <= 65535) {
            httpClient.proxy(ProxySelector.of(
                    new InetSocketAddress(proxy.getHost().trim(), proxy.getPort())
            ));
        }
        JdkClientHttpRequestFactory requestFactory =
                new JdkClientHttpRequestFactory(httpClient.build());
        requestFactory.setReadTimeout(Duration.ofSeconds(120));
        RestClient.Builder restClientBuilder = RestClient.builder()
                .requestFactory(requestFactory);

        return OpenAiApi.builder()
                .baseUrl(chat.getBaseUrl().replaceAll("/+$", ""))
                .apiKey(chat.getApiKey())
                // Gemini's OpenAI-compatible base already contains /v1beta/openai.
                .completionsPath("/chat/completions")
                .restClientBuilder(restClientBuilder)
                .build();
    }

    @Bean
    public OpenAiChatModel springAiDemoChatModel(
            OpenAiApi openAiApi,
            KnowFlowProperties properties
    ) {
        KnowFlowProperties.Chat chat = properties.getChat();
        return OpenAiChatModel.builder()
                .openAiApi(openAiApi)
                .defaultOptions(OpenAiChatOptions.builder()
                        .model(chat.getModel())
                        .temperature(chat.getTemperature())
                        .maxTokens(chat.getMaxTokens())
                        .build())
                .build();
    }

    @Bean
    public ChatClient springAiDemoChatClient(OpenAiChatModel chatModel) {
        return ChatClient.builder(chatModel).build();
    }
}

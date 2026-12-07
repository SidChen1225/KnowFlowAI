package com.knowflow.ai.integration.springai.service;

import com.knowflow.ai.integration.springai.dto.SpringAiDemoResponse;
import com.knowflow.common.config.KnowFlowProperties;
import com.knowflow.common.exception.BusinessException;
import com.knowflow.common.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

@Service
@Profile("spring-ai-demo")
@RequiredArgsConstructor
public class SpringAiDemoService {

    private final ChatClient chatClient;
    private final KnowFlowProperties properties;

    public SpringAiDemoResponse chat(String message) {
        try {
            ChatResponse response = chatClient.prompt()
                    .user(message)
                    .call()
                    .chatResponse();
            if (response == null || response.getResult() == null
                    || response.getResult().getOutput() == null) {
                throw new IllegalStateException("Spring AI returned an empty response");
            }

            String content = response.getResult().getOutput().getText();
            if (content == null || content.isBlank()) {
                throw new IllegalStateException("Spring AI returned empty content");
            }

            String responseModel = response.getMetadata() == null
                    ? null
                    : response.getMetadata().getModel();
            String model = responseModel == null || responseModel.isBlank()
                    ? properties.getChat().getModel()
                    : responseModel;

            Usage usage = response.getMetadata() == null
                    ? null
                    : response.getMetadata().getUsage();
            Integer promptTokens = usage == null ? null : usage.getPromptTokens();
            Integer completionTokens = usage == null ? null : usage.getCompletionTokens();
            Integer totalTokens = usage == null ? null : usage.getTotalTokens();
            boolean usageAvailable = promptTokens != null || completionTokens != null;

            return new SpringAiDemoResponse(
                    true,
                    model,
                    content,
                    promptTokens,
                    completionTokens,
                    totalTokens,
                    usageAvailable ? "provider" : "unavailable"
            );
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            Throwable root = rootCause(ex);
            throw new BusinessException(
                    ErrorCode.SERVICE_UNAVAILABLE,
                    "Spring AI demo 调用失败: " + root.getClass().getSimpleName()
                            + (root.getMessage() == null || root.getMessage().isBlank()
                            ? ""
                            : " - " + root.getMessage()),
                    ex
            );
        }
    }

    private Throwable rootCause(Throwable ex) {
        Throwable current = ex;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        return current;
    }
}

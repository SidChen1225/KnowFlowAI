package com.knowflow.chat.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.knowflow.application.entity.AiApplication;
import com.knowflow.application.service.ApplicationService;
import com.knowflow.chat.dto.ChatRequest;
import com.knowflow.chat.entity.ChatConversation;
import com.knowflow.chat.entity.ChatMessage;
import com.knowflow.chat.entity.ChatSource;
import com.knowflow.chat.enums.ChatMessageStatus;
import com.knowflow.chat.enums.ChatRole;
import com.knowflow.chat.enums.ConversationStatus;
import com.knowflow.chat.mapper.ChatConversationMapper;
import com.knowflow.chat.mapper.ChatMessageMapper;
import com.knowflow.chat.mapper.ChatSourceMapper;
import com.knowflow.chat.provider.ChatCompletion;
import com.knowflow.chat.provider.ChatProvider;
import com.knowflow.chat.provider.ChatRequestContext;
import com.knowflow.chat.rag.RagChunk;
import com.knowflow.chat.rag.RagRetriever;
import com.knowflow.chat.rag.RetrievalResult;
import com.knowflow.chat.vo.CitationVO;
import com.knowflow.chat.vo.PipelineTraceVO;
import com.knowflow.common.exception.BusinessException;
import com.knowflow.common.exception.ErrorCode;
import com.knowflow.knowledge.service.KnowledgeAccessService;
import com.knowflow.rerank.RerankResult;
import com.knowflow.rerank.RerankService;
import com.knowflow.rerank.RerankedChunk;
import com.knowflow.settings.service.SettingsService;
import com.knowflow.settings.service.TenantModelConfigService;
import com.knowflow.settings.vo.ModelSettingsVO;
import com.knowflow.usage.service.UsageService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class ChatStreamService {

    private final ConversationService conversationService;
    private final ChatConversationMapper conversationMapper;
    private final ChatMessageMapper messageMapper;
    private final ChatSourceMapper sourceMapper;
    private final RagRetriever ragRetriever;
    private final RerankService rerankService;
    private final ChatPromptBuilder promptBuilder;
    private final ChatProvider chatProvider;
    private final ApplicationService applicationService;
    private final SettingsService settingsService;
    private final TenantModelConfigService modelConfigService;
    private final UsageService usageService;
    private final ObjectMapper objectMapper;

    @Transactional(rollbackFor = Exception.class)
    public ChatStreamSession start(
            Long tenantId,
            Long userId,
            KnowledgeAccessService.Actor actor,
            ChatRequest request
    ) {
        AiApplication application = request.applicationId() == null
                ? null
                : applicationService.forChat(tenantId, actor, request.applicationId());
        ModelSettingsVO modelSettings = settingsService.getModels();
        TenantModelConfigService.TenantModelConfig modelConfig =
                modelConfigService.current();

        ChatConversation conversation;
        boolean newConversation = request.conversationId() == null;
        if (newConversation) {
            conversation = new ChatConversation();
            conversation.setTenantId(tenantId);
            conversation.setUserId(userId);
            conversation.setApplicationId(application == null ? null : application.getId());
            conversation.setTitle(titleFrom(request.question()));
            conversation.setStatus(ConversationStatus.ACTIVE);
            conversationMapper.insert(conversation);
        } else {
            conversation = conversationService.requireOwned(
                    tenantId, userId, request.conversationId()
            );
            if (application != null
                    && conversation.getApplicationId() != null
                    && !conversation.getApplicationId().equals(application.getId())) {
                throw new BusinessException(ErrorCode.CONFLICT, "会话已绑定其他应用");
            }
            if (application != null && conversation.getApplicationId() == null) {
                conversation.setApplicationId(application.getId());
                conversationMapper.updateById(conversation);
            }
        }

        ChatMessage userMessage = new ChatMessage();
        userMessage.setTenantId(tenantId);
        userMessage.setConversationId(conversation.getId());
        userMessage.setRole(ChatRole.USER);
        userMessage.setContent(request.question());
        userMessage.setStatus(ChatMessageStatus.COMPLETED);
        messageMapper.insert(userMessage);

        RetrievalResult retrieval = ragRetriever.retrieve(
                tenantId, actor, request.kbIds(), request.question(), modelConfig.topK()
        );
        String applicationRerankModel = application != null
                && application.getRerankModel() != null
                && !application.getRerankModel().isBlank()
                ? application.getRerankModel()
                : modelSettings.rerankModel();
        long rerankStart = System.nanoTime();
        RerankResult rerank = rerankService.apply(
                request.question(),
                retrieval.chunks(),
                Boolean.TRUE.equals(request.rerankEnabled()),
                applicationRerankModel,
                modelConfig.rerankScoreThreshold()
        );
        if (rerank.enabled()) {
            int rerankTokens = retrieval.chunks().stream()
                    .mapToInt(chunk -> Math.max(1, chunk.content().length() / 4))
                    .sum();
            usageService.recordRerank(
                    tenantId,
                    userId,
                    application == null ? null : application.getId(),
                    conversation.getId(),
                    rerank.model(),
                    rerankTokens,
                    (int) ((System.nanoTime() - rerankStart) / 1_000_000),
                    true
            );
        }
        String systemPrompt = application == null ? null : application.getSystemPrompt();
        String prompt = promptBuilder.build(
                request.question(), rerank.ragChunks(), systemPrompt
        );
        String llmModel = application != null
                && application.getLlmModel() != null
                && !application.getLlmModel().isBlank()
                ? application.getLlmModel()
                : modelSettings.llmModel() == null || modelSettings.llmModel().isBlank()
                        ? chatProvider.model()
                        : modelSettings.llmModel();

        ChatMessage assistant = new ChatMessage();
        assistant.setTenantId(tenantId);
        assistant.setConversationId(conversation.getId());
        assistant.setRole(ChatRole.ASSISTANT);
        assistant.setContent("");
        assistant.setStatus(ChatMessageStatus.STREAMING);
        assistant.setModel(llmModel);
        messageMapper.insert(assistant);

        return new ChatStreamSession(
                tenantId,
                userId,
                conversation,
                assistant,
                retrieval,
                rerank,
                application,
                prompt,
                request.question(),
                llmModel,
                modelConfig.llmTemperature(),
                modelConfig.llmMaxTokens(),
                System.nanoTime()
        );
    }

    public void write(ChatStreamSession session, OutputStream output) throws IOException {
        long providerStart = System.nanoTime();
        try {
            PipelineTraceVO trace = new PipelineTraceVO(
                    String.valueOf(session.tenantId()),
                    session.question(),
                    session.retrieval().embeddingModel(),
                    session.retrieval().embeddingLatencyMs() + "ms",
                    session.retrieval().sqlFilter(),
                    session.retrieval().recalledRawCount(),
                    session.retrieval().aclFilteredCount(),
                    session.rerank().enabled(),
                    session.rerank().model(),
                    session.rerank().scoreShift(),
                    session.llmModel(),
                    "0ms",
                    session.prompt()
            );
            event(output, "meta", Map.of(
                    "conversationId", session.conversation().getId(),
                    "messageId", session.assistantMessage().getId(),
                    "pipelineTrace", trace
            ));

            List<CitationVO> citations = citations(
                    session.rerank().chunks(), session.rerank().enabled()
            );
            event(output, "citations", citations);

            ChatCompletion completion = chatProvider.complete(new ChatRequestContext(
                    session.question(),
                    session.prompt(),
                    session.rerank().ragChunks(),
                    session.llmTemperature(),
                    session.llmMaxTokens()
            ), session.llmModel());

            int chunkSize = 12;
            String content = completion.content();
            for (int start = 0; start < content.length(); start += chunkSize) {
                int end = Math.min(content.length(), start + chunkSize);
                event(output, "token", Map.of("content", content.substring(start, end)));
            }

            int latency = (int) ((System.nanoTime() - providerStart) / 1_000_000);
            session.assistantMessage().setContent(content);
            session.assistantMessage().setStatus(ChatMessageStatus.COMPLETED);
            session.assistantMessage().setModel(completion.model());
            session.assistantMessage().setInputTokens(completion.inputTokens());
            session.assistantMessage().setOutputTokens(completion.outputTokens());
            session.assistantMessage().setLatencyMs(latency);
            session.assistantMessage().setErrorMessage(null);
            messageMapper.updateById(session.assistantMessage());

            saveSources(
                    session.tenantId(),
                    session.assistantMessage().getId(),
                    session.rerank().chunks(),
                    session.rerank().enabled()
            );
            updateConversation(session);
            usageService.recordChat(
                    session.tenantId(),
                    session.userId(),
                    session.application() == null ? null : session.application().getId(),
                    session.conversation().getId(),
                    completion.model(),
                    completion.inputTokens(),
                    completion.outputTokens(),
                    latency,
                    true,
                    null
            );
            event(output, "done", Map.of(
                    "messageId", session.assistantMessage().getId(),
                    "isMock", completion.local()
            ));
        } catch (IOException io) {
            markStopped(session);
            throw io;
        } catch (Exception ex) {
            markFailed(session, ex);
            try {
                event(output, "error", Map.of(
                        "code", "CHAT_FAILED",
                        "message", safeMessage(ex)
                ));
            } catch (IOException ignored) {
                // Client already disconnected.
            }
        }
    }

    private void saveSources(
            Long tenantId,
            Long messageId,
            List<RerankedChunk> chunks,
            boolean reranked
    ) {
        int rank = 1;
        for (RerankedChunk ranked : chunks) {
            RagChunk chunk = ranked.chunk();
            ChatSource source = new ChatSource();
            source.setTenantId(tenantId);
            source.setMessageId(messageId);
            source.setKnowledgeBaseId(chunk.knowledgeBaseId());
            source.setDocumentId(chunk.documentId());
            source.setChunkId(chunk.chunkId());
            source.setDocumentGroupId(chunk.documentGroupId());
            source.setDocumentVersionNumber(chunk.versionNumber());
            source.setDocumentName(chunk.documentName());
            source.setPageNumber(chunk.pageNumber());
            String snippet = chunk.content().replaceAll("\\s+", " ").trim();
            if (snippet.length() > 500) {
                snippet = snippet.substring(0, 500);
            }
            source.setContentSnippet(snippet);
            double finalScore = reranked ? ranked.rerankScore() : ranked.vectorScore();
            source.setRelevanceScore(new BigDecimal(finalScore)
                    .setScale(5, RoundingMode.HALF_UP));
            source.setRankNo(rank++);
            sourceMapper.insert(source);
        }
    }

    private void updateConversation(ChatStreamSession session) {
        ChatConversation conversation = session.conversation();
        conversation.setLastMessageAt(OffsetDateTime.now());
        if ("新对话".equals(conversation.getTitle())) {
            conversation.setTitle(titleFrom(session.question()));
        }
        conversationMapper.updateById(conversation);
    }

    private void markStopped(ChatStreamSession session) {
        session.assistantMessage().setStatus(ChatMessageStatus.STOPPED);
        messageMapper.updateById(session.assistantMessage());
    }

    private void markFailed(ChatStreamSession session, Exception ex) {
        session.assistantMessage().setStatus(ChatMessageStatus.FAILED);
        session.assistantMessage().setErrorMessage(safeMessage(ex));
        messageMapper.updateById(session.assistantMessage());
        usageService.recordChat(
                session.tenantId(),
                session.userId(),
                session.application() == null ? null : session.application().getId(),
                session.conversation().getId(),
                session.llmModel(),
                0,
                0,
                0,
                false,
                "CHAT_FAILED"
        );
    }

    private List<CitationVO> citations(
            List<RerankedChunk> chunks,
            boolean reranked
    ) {
        List<CitationVO> result = new ArrayList<>();
        int index = 1;
        for (RerankedChunk ranked : chunks) {
            RagChunk chunk = ranked.chunk();
            String snippet = chunk.content().replaceAll("\\s+", " ").trim();
            if (snippet.length() > 500) {
                snippet = snippet.substring(0, 500);
            }
            result.add(new CitationVO(
                    index,
                    chunk.knowledgeBaseId(),
                    String.valueOf(chunk.documentId()),
                    chunk.documentName(),
                    chunk.knowledgeBaseName(),
                    chunk.pageNumber() == null ? "" : String.valueOf(chunk.pageNumber()),
                    String.format("%.4f", ranked.vectorScore()),
                    reranked ? String.format("%.4f", ranked.rerankScore()) : "",
                    snippet,
                    chunk.documentGroupId(),
                    chunk.versionNumber()
            ));
            index++;
        }
        return result;
    }

    private void event(OutputStream output, String name, Object data) throws IOException {
        String payload = objectMapper.writeValueAsString(data);
        output.write(("event: " + name + "\ndata: " + payload + "\n\n")
                .getBytes(StandardCharsets.UTF_8));
        output.flush();
    }

    private String titleFrom(String question) {
        String title = question.replaceAll("\\s+", " ").trim();
        return title.length() > 40 ? title.substring(0, 40) : title;
    }

    private String safeMessage(Exception ex) {
        String message = ex.getMessage();
        if (message == null || message.isBlank()) {
            message = "AI 回答生成失败";
        }
        return message.length() > 300 ? message.substring(0, 300) : message;
    }
}

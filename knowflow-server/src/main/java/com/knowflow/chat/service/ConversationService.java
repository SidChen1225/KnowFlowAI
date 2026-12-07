package com.knowflow.chat.service;

import com.knowflow.chat.entity.ChatConversation;
import com.knowflow.chat.entity.ChatMessage;
import com.knowflow.chat.entity.ChatSource;
import com.knowflow.chat.enums.ConversationStatus;
import com.knowflow.chat.mapper.ChatConversationMapper;
import com.knowflow.chat.mapper.ChatMessageMapper;
import com.knowflow.chat.mapper.ChatSourceMapper;
import com.knowflow.chat.vo.ChatMessageVO;
import com.knowflow.chat.vo.CitationVO;
import com.knowflow.chat.vo.ConversationDetailVO;
import com.knowflow.chat.vo.ConversationVO;
import com.knowflow.common.exception.BusinessException;
import com.knowflow.common.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class ConversationService {

    private final ChatConversationMapper conversationMapper;
    private final ChatMessageMapper messageMapper;
    private final ChatSourceMapper sourceMapper;

    @PreAuthorize("hasAuthority('chat:use')")
    public List<ConversationVO> list(Long tenantId, Long userId) {
        return conversationMapper.selectByOwner(tenantId, userId).stream()
                .map(this::toSummary)
                .toList();
    }

    @PreAuthorize("hasAuthority('chat:use')")
    @Transactional(rollbackFor = Exception.class)
    public ConversationVO create(Long tenantId, Long userId) {
        ChatConversation conversation = new ChatConversation();
        conversation.setTenantId(tenantId);
        conversation.setUserId(userId);
        conversation.setTitle("新对话");
        conversation.setStatus(ConversationStatus.ACTIVE);
        conversationMapper.insert(conversation);
        return toSummary(conversation);
    }

    @PreAuthorize("hasAuthority('chat:use')")
    public ConversationDetailVO get(Long tenantId, Long userId, Long conversationId) {
        ChatConversation conversation = requireOwned(tenantId, userId, conversationId);
        List<ChatMessageVO> messages = messageMapper.selectByConversation(
                        conversationId, tenantId
                ).stream()
                .map(message -> toMessage(message, tenantId))
                .toList();
        return new ConversationDetailVO(
                conversation.getId(),
                conversation.getTitle(),
                messages.size(),
                conversation.getLastMessageAt(),
                conversation.getCreatedAt(),
                conversation.getUpdatedAt(),
                messages
        );
    }

    @PreAuthorize("hasAuthority('chat:use')")
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long tenantId, Long userId, Long conversationId) {
        requireOwned(tenantId, userId, conversationId);
        conversationMapper.deleteById(conversationId);
    }

    @PreAuthorize("hasAuthority('chat:use')")
    @Transactional(rollbackFor = Exception.class)
    public void clear(Long tenantId, Long userId, Long conversationId) {
        ChatConversation conversation = requireOwned(tenantId, userId, conversationId);
        messageMapper.deleteByConversation(conversationId, tenantId);
        conversation.setLastMessageAt(null);
        conversationMapper.updateById(conversation);
    }

    public ChatConversation requireOwned(Long tenantId, Long userId, Long conversationId) {
        ChatConversation conversation = conversationMapper.selectOwned(
                conversationId, tenantId, userId
        );
        if (conversation == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "会话不存在");
        }
        return conversation;
    }

    private ConversationVO toSummary(ChatConversation conversation) {
        long count = messageMapper.countByConversation(
                conversation.getId(), conversation.getTenantId()
        );
        return new ConversationVO(
                conversation.getId(),
                conversation.getTitle(),
                (int) count,
                conversation.getLastMessageAt(),
                conversation.getCreatedAt(),
                conversation.getUpdatedAt()
        );
    }

    private ChatMessageVO toMessage(ChatMessage message, Long tenantId) {
        List<CitationVO> citations = sourceMapper.selectByMessage(
                        message.getId(), tenantId
                ).stream()
                .map(this::toCitation)
                .toList();
        return new ChatMessageVO(
                message.getId(),
                message.getRole().name().toLowerCase(Locale.ROOT),
                message.getContent(),
                message.getStatus().name(),
                message.getModel(),
                message.getInputTokens(),
                message.getOutputTokens(),
                message.getLatencyMs(),
                message.getErrorMessage(),
                message.getCreatedAt(),
                citations
        );
    }

    private CitationVO toCitation(ChatSource source) {
        return new CitationVO(
                source.getRankNo(),
                source.getKnowledgeBaseId(),
                String.valueOf(source.getDocumentId()),
                source.getDocumentName(),
                "",
                source.getPageNumber() == null ? "" : String.valueOf(source.getPageNumber()),
                source.getRelevanceScore() == null
                        ? ""
                        : String.format("%.4f", source.getRelevanceScore()),
                "",
                source.getContentSnippet(),
                source.getDocumentGroupId(),
                source.getDocumentVersionNumber()
        );
    }
}

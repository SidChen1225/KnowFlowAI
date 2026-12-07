package com.knowflow.dashboard.vo;

import com.knowflow.chat.vo.ConversationVO;
import com.knowflow.usage.vo.UsageTrendPointVO;

import java.util.List;

public record DashboardStatsVO(
        long knowledgeBaseCount,
        long tenantKnowledgeBaseCount,
        long documentCount,
        long searchableDocumentCount,
        long runningDocumentCount,
        long failedDocumentCount,
        long conversationCount,
        long queryCount,
        long chunkCount,
        String activeLlmModel,
        boolean rerankEnabled,
        String activeRerankModel,
        List<UsageTrendPointVO> trend,
        List<DashboardKbVO> recentKnowledgeBases,
        List<DashboardDocumentVO> recentDocuments,
        List<ConversationVO> recentConversations
) {
}

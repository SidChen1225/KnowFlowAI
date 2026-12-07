package com.knowflow.rerank;

import com.knowflow.chat.rag.RagChunk;
import com.knowflow.common.config.KnowFlowProperties;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RerankServiceTest {

    private final KnowFlowProperties properties = new KnowFlowProperties();
    private final RerankService service = new RerankService(
            new LocalLexicalRerankProvider("local-lexical"),
            properties
    );

    @Test
    void localRerankSortsByTokenOverlap() {
        RagChunk relevant = chunk(1, "Refund policy within 7 days");
        RagChunk irrelevant = chunk(2, "Company holiday calendar");

        RerankResult result = service.apply(
                "What is the refund policy?",
                List.of(irrelevant, relevant),
                true,
                "local-lexical"
        );

        assertThat(result.enabled()).isTrue();
        assertThat(result.chunks()).isNotEmpty();
        assertThat(result.chunks().getFirst().chunk().chunkId()).isEqualTo(1L);
        assertThat(result.chunks().getFirst().rerankScore()).isGreaterThan(0.5);
    }

    @Test
    void disabledRerankKeepsVectorScores() {
        RagChunk chunk = chunk(1, "some content");
        RerankResult result = service.apply("query", List.of(chunk), false, null);

        assertThat(result.enabled()).isFalse();
        assertThat(result.chunks().getFirst().vectorScore()).isEqualTo(chunk.score());
        assertThat(result.chunks().getFirst().rerankScore()).isEqualTo(chunk.score());
    }

    private RagChunk chunk(long id, String content) {
        return new RagChunk(
                id, 10L, 20L, 1, content, "doc.pdf", "KB", 0.4, null, null
        );
    }
}

package com.knowflow.document;

import com.knowflow.document.chunk.TextChunk;
import com.knowflow.document.chunk.TextChunker;
import com.knowflow.document.parser.ParsedDocument;
import com.knowflow.document.parser.ParsedPage;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TextChunkerTest {

    private final TextChunker chunker = new TextChunker();

    @Test
    void splitsWithOverlapAndPreservesPage() {
        String text = "0123456789".repeat(4);
        ParsedDocument document = new ParsedDocument(
                1,
                List.of(new ParsedPage(1, text))
        );

        List<TextChunk> chunks = chunker.chunk(document, 20, 5, 100);

        assertThat(chunks).isNotEmpty();
        assertThat(chunks.getFirst().content()).hasSize(20);
        assertThat(chunks.getFirst().pageNumber()).isEqualTo(1);
        assertThat(chunks.get(1).content().substring(0, 5))
                .isEqualTo(chunks.getFirst().content().substring(15));
    }

    @Test
    void skipsBlankPagesAndRejectsTooManyChunks() {
        ParsedDocument document = new ParsedDocument(
                2,
                List.of(
                        new ParsedPage(1, "   "),
                        new ParsedPage(2, "abcdefghij")
                )
        );

        List<TextChunk> chunks = chunker.chunk(document, 4, 0, 100);

        assertThat(chunks).hasSize(3);
        assertThat(chunks).allMatch(chunk -> chunk.pageNumber() == 2);

        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> chunker.chunk(document, 2, 0, 1)
        ).isInstanceOf(IllegalStateException.class);
    }
}

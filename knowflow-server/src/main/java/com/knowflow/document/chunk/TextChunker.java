package com.knowflow.document.chunk;

import com.knowflow.document.parser.ParsedDocument;
import com.knowflow.document.parser.ParsedPage;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component
public class TextChunker {

    public List<TextChunk> chunk(
            ParsedDocument document,
            int chunkSize,
            int overlap,
            int maxChunks
    ) {
        if (chunkSize < 1 || overlap < 0 || overlap >= chunkSize) {
            throw new IllegalArgumentException("invalid chunk size/overlap");
        }
        List<TextChunk> chunks = new ArrayList<>();
        int index = 0;
        for (ParsedPage page : document.pages()) {
            String text = normalize(page.text());
            if (text.isEmpty()) {
                continue;
            }
            int start = 0;
            while (start < text.length()) {
                int end = Math.min(text.length(), start + chunkSize);
                String content = text.substring(start, end).trim();
                if (!content.isEmpty()) {
                    chunks.add(new TextChunk(index++, page.pageNumber(), content));
                    if (chunks.size() > maxChunks) {
                        throw new IllegalStateException("too many chunks");
                    }
                }
                if (end == text.length()) {
                    break;
                }
                start = end - overlap;
            }
        }
        return chunks;
    }

    private String normalize(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("\r\n", "\n").replace('\r', '\n').trim();
    }
}

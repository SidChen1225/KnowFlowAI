package com.knowflow.document.chunk;

public record TextChunk(
        int index,
        Integer pageNumber,
        String content
) {
}

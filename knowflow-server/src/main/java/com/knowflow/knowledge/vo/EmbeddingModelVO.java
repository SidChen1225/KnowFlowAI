package com.knowflow.knowledge.vo;

public record EmbeddingModelVO(
        String id,
        String name,
        String provider,
        int dimension,
        boolean recommended
) {
}

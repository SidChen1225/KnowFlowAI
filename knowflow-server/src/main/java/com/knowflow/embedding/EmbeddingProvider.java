package com.knowflow.embedding;

import java.util.List;

public interface EmbeddingProvider {

    String model();

    int dimension();

    List<float[]> embed(List<String> texts);

    /**
     * Returns vectors plus token usage. Providers that expose a real usage
     * object must override this method; the default is explicitly estimated.
     */
    default EmbeddingBatch embedWithUsage(List<String> texts) {
        List<float[]> vectors = embed(texts);
        int estimated = texts.stream()
                .mapToInt(text -> Math.max(1, (text == null ? 0 : text.length()) / 4))
                .sum();
        return new EmbeddingBatch(vectors, estimated, "estimated");
    }
}

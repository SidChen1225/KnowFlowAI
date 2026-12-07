package com.knowflow.embedding;

import java.util.List;

/**
 * Embedding result with usage provenance.
 *
 * <p>usageSource is "provider" only when the provider returned real usage;
 * otherwise tokens are a local estimate and must be treated as such.</p>
 */
public record EmbeddingBatch(
        List<float[]> vectors,
        int inputTokens,
        String usageSource
) {
}

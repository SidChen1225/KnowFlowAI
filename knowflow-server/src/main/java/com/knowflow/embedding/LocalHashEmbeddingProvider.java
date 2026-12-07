package com.knowflow.embedding;

import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

/**
 * Deterministic development/test embedding. It is intentionally non-semantic;
 * production must use a real provider.
 */
public class LocalHashEmbeddingProvider implements EmbeddingProvider {

    private final int dimension;

    public LocalHashEmbeddingProvider(int dimension) {
        this.dimension = dimension;
    }

    @Override
    public String model() {
        return "local-hash-" + dimension;
    }

    @Override
    public int dimension() {
        return dimension;
    }

    @Override
    public List<float[]> embed(List<String> texts) {
        List<float[]> vectors = new ArrayList<>(texts.size());
        for (String text : texts) {
            vectors.add(vector(text == null ? "" : text));
        }
        return vectors;
    }

    private float[] vector(String text) {
        byte[] digest = sha256(text);
        long seed = ByteBuffer.wrap(digest).getLong();
        SplittableRandom random = new SplittableRandom(seed);
        float[] vector = new float[dimension];
        double norm = 0;
        for (int i = 0; i < dimension; i++) {
            vector[i] = (float) (random.nextDouble() * 2.0 - 1.0);
            norm += (double) vector[i] * vector[i];
        }
        double length = Math.sqrt(norm);
        if (length > 0) {
            for (int i = 0; i < dimension; i++) {
                vector[i] = (float) (vector[i] / length);
            }
        }
        return vector;
    }

    private byte[] sha256(String text) {
        try {
            return MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}

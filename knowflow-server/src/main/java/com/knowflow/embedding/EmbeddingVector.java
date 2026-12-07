package com.knowflow.embedding;

import java.util.StringJoiner;

public final class EmbeddingVector {

    private EmbeddingVector() {
    }

    public static String literal(float[] vector) {
        StringJoiner joiner = new StringJoiner(",", "[", "]");
        for (float value : vector) {
            joiner.add(Float.toString(value));
        }
        return joiner.toString();
    }
}

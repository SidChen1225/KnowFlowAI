package com.knowflow.rerank;

import com.knowflow.chat.rag.RagChunk;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Development/test rerank based on query-token overlap. It is not a
 * cross-encoder; production must use a real rerank service.
 */
public class LocalLexicalRerankProvider implements RerankProvider {

    private static final Pattern SPLIT = Pattern.compile("[^\\p{L}\\p{N}]+");

    private final String model;

    public LocalLexicalRerankProvider(String model) {
        this.model = model;
    }

    @Override
    public String model() {
        return model;
    }

    @Override
    public boolean local() {
        return true;
    }

    @Override
    public List<RerankScore> rerank(String query, List<RagChunk> chunks, int topN) {
        Set<String> queryTokens = tokens(query);
        List<RerankScore> scores = new ArrayList<>();
        for (int i = 0; i < chunks.size(); i++) {
            Set<String> documentTokens = tokens(chunks.get(i).content());
            if (queryTokens.isEmpty()) {
                scores.add(new RerankScore(i, 0));
                continue;
            }
            long overlap = queryTokens.stream().filter(documentTokens::contains).count();
            scores.add(new RerankScore(i, (double) overlap / queryTokens.size()));
        }
        return scores.stream()
                .sorted(Comparator.comparingDouble(RerankScore::score).reversed())
                .limit(Math.max(1, topN))
                .toList();
    }

    private Set<String> tokens(String value) {
        Set<String> result = new HashSet<>();
        if (value == null) {
            return result;
        }
        for (String token : SPLIT.split(value.toLowerCase(Locale.ROOT))) {
            if (token.length() >= 2 && !Set.of("the", "and", "is", "are", "of", "to")
                    .contains(token)) {
                result.add(token);
            }
        }
        return result;
    }
}

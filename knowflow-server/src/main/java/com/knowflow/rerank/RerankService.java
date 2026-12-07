package com.knowflow.rerank;

import com.knowflow.chat.rag.RagChunk;
import com.knowflow.common.config.KnowFlowProperties;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;

@Service
public class RerankService {

    private final RerankProvider provider;
    private final KnowFlowProperties properties;

    public RerankService(RerankProvider provider, KnowFlowProperties properties) {
        this.provider = provider;
        this.properties = properties;
    }

    public RerankResult apply(
            String query,
            List<RagChunk> chunks,
            boolean requested,
            String modelOverride
    ) {
        return apply(
                query, chunks, requested, modelOverride,
                properties.getRerank().getScoreThreshold()
        );
    }

    public RerankResult apply(
            String query,
            List<RagChunk> chunks,
            boolean requested,
            String modelOverride,
            double tenantThreshold
    ) {
        boolean enabled = requested || StringUtils.hasText(modelOverride);
        if (!enabled || chunks.isEmpty()) {
            List<RerankedChunk> unchanged = chunks.stream()
                    .map(chunk -> new RerankedChunk(chunk, chunk.score(), chunk.score()))
                    .toList();
            return new RerankResult(unchanged, false, "", "");
        }

        int topN = Math.max(1, Math.min(
                20,
                properties.getRerank().getTopN()
        ));
        List<RerankScore> scores = provider.rerank(query, chunks, chunks.size());
        double threshold = Math.max(0.0, Math.min(1.0, tenantThreshold));
        List<RerankedChunk> ranked = new ArrayList<>();
        for (RerankScore score : scores) {
            if (score.index() < 0 || score.index() >= chunks.size()) {
                continue;
            }
            if (score.score() < threshold) {
                continue;
            }
            RagChunk chunk = chunks.get(score.index());
            ranked.add(new RerankedChunk(chunk, chunk.score(), score.score()));
        }
        ranked = ranked.stream()
                .sorted((left, right) -> Double.compare(
                        right.rerankScore(), left.rerankScore()
                ))
                .limit(topN)
                .toList();

        double before = chunks.stream().mapToDouble(RagChunk::score).average().orElse(0);
        double after = ranked.stream().mapToDouble(RerankedChunk::rerankScore)
                .average().orElse(0);
        String shift = String.format("%.4f→%.4f", before, after);
        String model = StringUtils.hasText(modelOverride)
                ? modelOverride
                : provider.model();
        return new RerankResult(ranked, true, model, shift);
    }
}

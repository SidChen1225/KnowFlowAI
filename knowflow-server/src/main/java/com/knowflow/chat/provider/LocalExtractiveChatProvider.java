package com.knowflow.chat.provider;

import com.knowflow.chat.rag.RagChunk;

import java.util.List;

/**
 * Development/test fallback. It only extracts from retrieved chunks and is not a
 * generative model; production must use a real ChatProvider.
 */
public class LocalExtractiveChatProvider implements ChatProvider {

    private final String model;

    public LocalExtractiveChatProvider(String model) {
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
    public ChatCompletion complete(ChatRequestContext context, String modelOverride) {
        List<RagChunk> chunks = context.chunks();
        StringBuilder answer = new StringBuilder();
        if (chunks.isEmpty()) {
            answer.append("未在当前可访问的知识库中找到与问题相关的资料。");
        } else {
            answer.append("根据知识库资料，");
            int limit = Math.min(3, chunks.size());
            for (int i = 0; i < limit; i++) {
                String snippet = chunks.get(i).content()
                        .replaceAll("\\s+", " ")
                        .trim();
                if (snippet.length() > 180) {
                    snippet = snippet.substring(0, 180) + "…";
                }
                answer.append(snippet).append(" [").append(i + 1).append("]");
                if (i < limit - 1) {
                    answer.append("；");
                }
            }
            answer.append("。");
        }
        int tokens = Math.max(1, answer.length() / 4);
        return new ChatCompletion(answer.toString(), model, tokens, tokens, true);
    }
}

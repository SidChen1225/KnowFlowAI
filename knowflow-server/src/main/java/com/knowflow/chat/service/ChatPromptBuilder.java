package com.knowflow.chat.service;

import com.knowflow.chat.rag.RagChunk;
import com.knowflow.common.config.KnowFlowProperties;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class ChatPromptBuilder {

    private final KnowFlowProperties properties;

    public ChatPromptBuilder(KnowFlowProperties properties) {
        this.properties = properties;
    }

    public String build(String question, List<RagChunk> chunks) {
        return build(question, chunks, null);
    }

    public String build(String question, List<RagChunk> chunks, String systemPrompt) {
        StringBuilder prompt = new StringBuilder();
        if (systemPrompt != null && !systemPrompt.isBlank()) {
            prompt.append(systemPrompt.trim()).append("\n\n");
        }
        prompt.append("你是一个企业知识库助手。只依据给定资料回答。\n")
                .append("如果资料不足，明确说明不知道，不要编造。\n")
                .append("回答使用简洁中文，并在句末标注引用编号 [1]。\n\n")
                .append("资料：\n");

        int budget = Math.max(1000, properties.getChat().getMaxContextChars());
        int used = prompt.length();
        for (int i = 0; i < chunks.size(); i++) {
            RagChunk chunk = chunks.get(i);
            String header = "[" + (i + 1) + "] 文件名: " + chunk.documentName()
                    + (chunk.pageNumber() == null ? "" : ", 页码: " + chunk.pageNumber())
                    + "\n";
            int available = budget - used - header.length() - 4;
            if (available <= 0) {
                break;
            }
            String content = chunk.content();
            if (content.length() > available) {
                content = content.substring(0, available);
            }
            prompt.append(header).append(content).append("\n\n");
            used = prompt.length();
        }
        if (chunks.isEmpty()) {
            prompt.append("（没有检索到资料）\n");
        }
        prompt.append("问题：").append(question).append("\n回答：");
        return prompt.toString();
    }
}

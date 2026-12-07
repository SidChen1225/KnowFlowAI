package com.knowflow.chat.provider;

public interface ChatProvider {
    String model();

    boolean local();

    ChatCompletion complete(ChatRequestContext context, String modelOverride);
}

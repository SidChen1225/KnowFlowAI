package com.knowflow.document.messaging;

public final class DocumentTaskRoutingKey {

    public static final String PROCESS = "knowflow.document.process";
    public static final String DEAD = "knowflow.document.dead";

    private DocumentTaskRoutingKey() {
    }
}

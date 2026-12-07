package com.knowflow.document.enums;

public enum DocumentStage {
    UPLOAD(1, 5),
    SAVE(2, 15),
    PARSE(3, 30),
    CHUNK(4, 50),
    EMBEDDING(5, 75),
    INDEX(6, 90),
    DONE(7, 100);

    private final int step;
    private final int progress;

    DocumentStage(int step, int progress) {
        this.step = step;
        this.progress = progress;
    }

    public int getStep() {
        return step;
    }

    public int getProgress() {
        return progress;
    }
}

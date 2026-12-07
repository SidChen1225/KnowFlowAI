package com.knowflow.storage;

public record StoredFile(
        String storageKey,
        long size,
        String checksumSha256,
        String extension
) {
}

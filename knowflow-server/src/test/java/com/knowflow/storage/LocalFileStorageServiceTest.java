package com.knowflow.storage;

import com.knowflow.common.config.KnowFlowProperties;
import com.knowflow.common.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LocalFileStorageServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void storesUnderTenantAndKbDirectoryWithChecksum() throws Exception {
        KnowFlowProperties properties = new KnowFlowProperties();
        properties.getFileStorage().setRoot(tempDir.toString());
        LocalFileStorageService storage = new LocalFileStorageService(properties);

        StoredFile stored = storage.store(
                10L,
                20L,
                new MockMultipartFile(
                        "file", "hello.txt", "text/plain",
                        "hello".getBytes(StandardCharsets.UTF_8)
                )
        );

        assertThat(stored.storageKey()).startsWith("tenant-10/kb-20/");
        assertThat(stored.checksumSha256()).hasSize(64);
        assertThat(Files.readString(storage.resolve(stored.storageKey())))
                .isEqualTo("hello");

        storage.delete(stored.storageKey());
        assertThat(Files.exists(storage.resolve(stored.storageKey()))).isFalse();
    }

    @Test
    void rejectsPathTraversalAndUnsupportedExtension() {
        KnowFlowProperties properties = new KnowFlowProperties();
        properties.getFileStorage().setRoot(tempDir.toString());
        LocalFileStorageService storage = new LocalFileStorageService(properties);

        assertThatThrownBy(() -> storage.resolve("../outside"))
                .isInstanceOf(BusinessException.class);

        assertThatThrownBy(() -> storage.store(
                1L,
                2L,
                new MockMultipartFile(
                        "file", "bad.exe", "application/octet-stream",
                        new byte[]{1}
                )
        )).isInstanceOf(BusinessException.class);
    }
}

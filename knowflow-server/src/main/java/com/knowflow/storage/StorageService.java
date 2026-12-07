package com.knowflow.storage;

import org.springframework.web.multipart.MultipartFile;

import java.nio.file.Path;

public interface StorageService {

    StoredFile store(Long tenantId, Long knowledgeBaseId, MultipartFile file);

    Path resolve(String storageKey);

    void delete(String storageKey);
}

package com.knowflow.storage;

import com.knowflow.common.config.KnowFlowProperties;
import com.knowflow.common.exception.BusinessException;
import com.knowflow.common.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class LocalFileStorageService implements StorageService {

    private static final long MAX_SIZE = 50L * 1024 * 1024;
    private static final Set<String> ALLOWED_EXTENSIONS =
            Set.of("pdf", "docx", "doc", "txt");

    private static final java.util.Map<String, Set<String>> ALLOWED_MIME = java.util.Map.of(
            "pdf", Set.of("application/pdf", "application/x-pdf", "application/octet-stream"),
            "docx", Set.of(
                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                    "application/zip",
                    "application/octet-stream"
            ),
            "doc", Set.of("application/msword", "application/octet-stream"),
            "txt", Set.of("text/plain", "application/octet-stream")
    );

    private final KnowFlowProperties properties;

    @Override
    public StoredFile store(Long tenantId, Long knowledgeBaseId, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "文件不能为空");
        }
        if (file.getSize() > MAX_SIZE) {
            throw new BusinessException(ErrorCode.PAYLOAD_TOO_LARGE, "文件不能超过 50MB");
        }

        String extension = extensionOf(file.getOriginalFilename());
        if (!ALLOWED_EXTENSIONS.contains(extension)) {
            throw new BusinessException(
                    ErrorCode.UNPROCESSABLE_ENTITY,
                    "仅支持 PDF、DOCX、DOC、TXT 文件"
            );
        }
        String contentType = file.getContentType();
        if (StringUtils.hasText(contentType)) {
            String mime = contentType.split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
            if (!ALLOWED_MIME.getOrDefault(extension, Set.of()).contains(mime)) {
                throw new BusinessException(
                        ErrorCode.UNPROCESSABLE_ENTITY,
                        "文件 MIME 类型与扩展名不匹配"
                );
            }
        }

        String storageKey = "tenant-" + tenantId
                + "/kb-" + knowledgeBaseId
                + "/" + UUID.randomUUID().toString().replace("-", "")
                + "." + extension;
        Path target = resolve(storageKey);
        Path parent = target.getParent();
        try {
            Files.createDirectories(parent);
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream source = new DigestInputStream(file.getInputStream(), digest)) {
                Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
            }
            long size = Files.size(target);
            if (size == 0) {
                Files.deleteIfExists(target);
                throw new BusinessException(ErrorCode.UNPROCESSABLE_ENTITY, "文件内容为空");
            }
            String checksum = HexFormat.of().formatHex(digest.digest());
            return new StoredFile(storageKey, size, checksum, extension);
        } catch (BusinessException ex) {
            throw ex;
        } catch (IOException | NoSuchAlgorithmException ex) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "文件保存失败", ex);
        }
    }

    @Override
    public Path resolve(String storageKey) {
        if (!StringUtils.hasText(storageKey) || storageKey.contains("\0")) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "非法存储路径");
        }
        Path root = Path.of(properties.getFileStorage().getRoot())
                .toAbsolutePath()
                .normalize();
        Path target = root.resolve(storageKey).normalize();
        if (!target.startsWith(root)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "非法存储路径");
        }
        return target;
    }

    @Override
    public void delete(String storageKey) {
        if (!StringUtils.hasText(storageKey)) {
            return;
        }
        try {
            Files.deleteIfExists(resolve(storageKey));
        } catch (IOException ignored) {
            // Best effort; DB deletion remains the source of truth.
        }
    }

    private String extensionOf(String fileName) {
        if (!StringUtils.hasText(fileName)) {
            return "";
        }
        String clean = Path.of(fileName).getFileName().toString();
        int dot = clean.lastIndexOf('.');
        if (dot < 0 || dot == clean.length() - 1) {
            return "";
        }
        return clean.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
}

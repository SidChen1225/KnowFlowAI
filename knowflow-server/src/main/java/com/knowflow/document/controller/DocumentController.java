package com.knowflow.document.controller;

import com.knowflow.common.response.ApiResponse;
import com.knowflow.common.response.PageResponse;
import com.knowflow.document.enums.DocumentStatus;
import com.knowflow.document.service.DocumentGroupService;
import com.knowflow.document.service.DocumentService;
import com.knowflow.document.vo.DocumentStatusVO;
import com.knowflow.document.vo.DocumentVersionVO;
import com.knowflow.document.vo.DocumentVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@Tag(name = "Documents", description = "文档上传与处理流水线")
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class DocumentController {

    private final DocumentService documentService;
    private final DocumentGroupService documentGroupService;

    @Operation(summary = "知识库文档列表")
    @GetMapping("/knowledge-bases/{knowledgeBaseId:\\d+}/documents")
    public ApiResponse<PageResponse<DocumentVO>> list(
            @PathVariable Long knowledgeBaseId,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) DocumentStatus status
    ) {
        return ApiResponse.success(documentService.list(
                knowledgeBaseId, page, size, keyword, status
        ));
    }

    @Operation(summary = "上传文档", description = "保存文件并创建异步处理任务")
    @PostMapping("/knowledge-bases/{knowledgeBaseId:\\d+}/documents")
    public ApiResponse<DocumentVO> upload(
            @PathVariable Long knowledgeBaseId,
            @RequestParam("file") MultipartFile file
    ) {
        return ApiResponse.success(documentService.upload(knowledgeBaseId, file));
    }

    @Operation(summary = "文档详情")
    @GetMapping("/documents/{documentId}")
    public ApiResponse<DocumentVO> get(@PathVariable Long documentId) {
        return ApiResponse.success(documentService.get(documentId));
    }

    @Operation(summary = "文档版本历史")
    @GetMapping("/documents/{documentId}/versions")
    public ApiResponse<java.util.List<DocumentVersionVO>> versions(
            @PathVariable Long documentId
    ) {
        return ApiResponse.success(documentGroupService.versions(documentId));
    }

    @Operation(summary = "文档处理状态")
    @GetMapping("/documents/{documentId}/status")
    public ApiResponse<DocumentStatusVO> status(@PathVariable Long documentId) {
        return ApiResponse.success(documentService.status(documentId));
    }

    @Operation(summary = "重试失败文档")
    @PostMapping("/documents/{documentId}/retry")
    public ApiResponse<DocumentVO> retry(@PathVariable Long documentId) {
        return ApiResponse.success(documentService.retry(documentId));
    }

    @Operation(summary = "删除文档")
    @DeleteMapping("/documents/{documentId}")
    public ApiResponse<Void> delete(@PathVariable Long documentId) {
        documentService.delete(documentId);
        return ApiResponse.success();
    }
}

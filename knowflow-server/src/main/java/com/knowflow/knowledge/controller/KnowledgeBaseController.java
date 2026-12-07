package com.knowflow.knowledge.controller;

import com.knowflow.common.response.ApiResponse;
import com.knowflow.common.response.PageResponse;
import com.knowflow.embedding.migration.EmbeddingReindexJob;
import com.knowflow.embedding.migration.EmbeddingReindexService;
import com.knowflow.knowledge.dto.KnowledgeBaseCreateRequest;
import com.knowflow.knowledge.dto.KnowledgeBaseUpdateRequest;
import com.knowflow.knowledge.service.KnowledgeBaseService;
import com.knowflow.knowledge.vo.EmbeddingModelVO;
import com.knowflow.knowledge.vo.KnowledgeBaseVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@Tag(name = "Knowledge Bases", description = "知识库与部门 ACL")
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/api/v1/knowledge-bases")
@RequiredArgsConstructor
public class KnowledgeBaseController {

    private final KnowledgeBaseService knowledgeBaseService;
    private final EmbeddingReindexService embeddingReindexService;

    @Operation(summary = "知识库列表", description = "需要 X-Tenant-Id，按 ACL 过滤")
    @GetMapping
    public ApiResponse<PageResponse<KnowledgeBaseVO>> list(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "updatedAt") String sort
    ) {
        return ApiResponse.success(knowledgeBaseService.list(page, size, keyword, sort));
    }

    @Operation(summary = "知识库详情")
    @GetMapping("/{knowledgeBaseId:\\d+}")
    public ApiResponse<KnowledgeBaseVO> get(@PathVariable Long knowledgeBaseId) {
        return ApiResponse.success(knowledgeBaseService.get(knowledgeBaseId));
    }

    @Operation(summary = "创建知识库")
    @PostMapping
    public ApiResponse<KnowledgeBaseVO> create(
            @Valid @RequestBody KnowledgeBaseCreateRequest request
    ) {
        return ApiResponse.success(knowledgeBaseService.create(request));
    }

    @Operation(summary = "修改知识库")
    @PutMapping("/{knowledgeBaseId:\\d+}")
    public ApiResponse<KnowledgeBaseVO> update(
            @PathVariable Long knowledgeBaseId,
            @Valid @RequestBody KnowledgeBaseUpdateRequest request
    ) {
        return ApiResponse.success(knowledgeBaseService.update(knowledgeBaseId, request));
    }

    @Operation(summary = "删除知识库", description = "有处理中文档时返回 409")
    @DeleteMapping("/{knowledgeBaseId:\\d+}")
    public ApiResponse<Void> delete(@PathVariable Long knowledgeBaseId) {
        knowledgeBaseService.delete(knowledgeBaseId);
        return ApiResponse.success();
    }

    @Operation(summary = "重建知识库索引")
    @PostMapping("/{knowledgeBaseId:\\d+}/reindex")
    public ApiResponse<Map<String, Object>> reindex(@PathVariable Long knowledgeBaseId) {
        int count = knowledgeBaseService.reindex(knowledgeBaseId);
        return ApiResponse.success(Map.of(
                "queued", count,
                "message", "重建任务已入队"
        ));
    }

    @Operation(summary = "开始历史向量迁移")
    @PostMapping("/{knowledgeBaseId:\\d+}/embedding-reindex")
    public ApiResponse<EmbeddingReindexJob> startEmbeddingReindex(
            @PathVariable Long knowledgeBaseId
    ) {
        return ApiResponse.success(embeddingReindexService.start(knowledgeBaseId));
    }

    @Operation(summary = "最近一次历史向量迁移任务")
    @GetMapping("/{knowledgeBaseId:\\d+}/embedding-reindex")
    public ApiResponse<EmbeddingReindexJob> latestEmbeddingReindex(
            @PathVariable Long knowledgeBaseId
    ) {
        return ApiResponse.success(embeddingReindexService.latest(knowledgeBaseId));
    }

    @Operation(summary = "可选 Embedding 模型")
    @GetMapping("/embedding-models")
    public ApiResponse<List<EmbeddingModelVO>> embeddingModels() {
        return ApiResponse.success(knowledgeBaseService.embeddingModels());
    }
}

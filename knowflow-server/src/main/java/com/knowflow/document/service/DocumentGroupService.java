package com.knowflow.document.service;

import com.knowflow.common.exception.BusinessException;
import com.knowflow.common.exception.ErrorCode;
import com.knowflow.document.entity.Document;
import com.knowflow.document.entity.DocumentGroup;
import com.knowflow.document.mapper.DocumentGroupMapper;
import com.knowflow.document.mapper.DocumentMapper;
import com.knowflow.document.vo.DocumentVersionVO;
import com.knowflow.knowledge.entity.KnowledgeBase;
import com.knowflow.knowledge.mapper.KnowledgeBaseMapper;
import com.knowflow.knowledge.service.KnowledgeAccessService;
import com.knowflow.tenant.context.TenantContext;
import com.knowflow.tenant.context.TenantContextHolder;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class DocumentGroupService {

    private final DocumentMapper documentMapper;
    private final DocumentGroupMapper groupMapper;
    private final KnowledgeBaseMapper knowledgeBaseMapper;
    private final KnowledgeAccessService accessService;

    @PreAuthorize("hasAuthority('knowledge:read')")
    public List<DocumentVersionVO> versions(Long documentId) {
        TenantContext context = TenantContextHolder.require();
        KnowledgeAccessService.Actor actor = accessService.requireActor(context);

        Document document = documentMapper.selectByIdAndTenant(documentId, context.tenantId());
        if (document == null || document.getDocumentGroupId() == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "文档不存在");
        }
        DocumentGroup group = groupMapper.selectByIdAndTenant(
                document.getDocumentGroupId(), context.tenantId()
        );
        if (group == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "逻辑文档不存在");
        }
        KnowledgeBase kb = knowledgeBaseMapper.selectByIdAndTenant(
                group.getKnowledgeBaseId(), context.tenantId()
        );
        accessService.requireReadable(actor, kb);

        return documentMapper.selectByGroupAndTenant(group.getId(), context.tenantId())
                .stream()
                .map(item -> toVO(item, group))
                .toList();
    }

    private DocumentVersionVO toVO(Document document, DocumentGroup group) {
        return new DocumentVersionVO(
                document.getId(),
                group.getId(),
                document.getVersionNumber(),
                document.getFileName(),
                document.getStatus(),
                document.getLifecycleStatus(),
                document.getId().equals(group.getCurrentPublishedVersionId()),
                document.getCreatedBy(),
                document.getCreatedAt(),
                document.getPublishedAt(),
                document.getChunkCount()
        );
    }
}

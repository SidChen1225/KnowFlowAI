package com.knowflow.document.service;

import com.knowflow.common.exception.BusinessException;
import com.knowflow.common.exception.ErrorCode;
import com.knowflow.document.entity.Document;
import com.knowflow.document.entity.DocumentGroup;
import com.knowflow.document.mapper.DocumentGroupMapper;
import com.knowflow.document.mapper.DocumentLifecycleEventMapper;
import com.knowflow.document.mapper.DocumentMapper;
import com.knowflow.knowledge.service.KnowledgeAccessService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * Phase 1.2 lifecycle bridge.
 *
 * <p>The full approval/publication workflow is intentionally not implemented
 * yet. New versions are kept as DRAFT until processing succeeds, then the
 * initial version is auto-published to preserve the current upload -> search
 * behavior. Phase 2 will replace this bridge with explicit approval/publish.</p>
 */
@Service
@RequiredArgsConstructor
public class DocumentLifecycleService {

    private final DocumentMapper documentMapper;
    private final DocumentGroupMapper groupMapper;
    private final DocumentLifecycleEventMapper eventMapper;

    @Transactional(rollbackFor = Exception.class)
    public void publishInitialVersion(Document document, DocumentGroup group) {
        if (group.getCurrentPublishedVersionId() != null
                || !"DRAFT".equals(document.getLifecycleStatus())) {
            return;
        }
        OffsetDateTime now = OffsetDateTime.now();
        document.setLifecycleStatus("PUBLISHED");
        document.setPublishedAt(now);
        documentMapper.updateById(document);

        group.setCurrentPublishedVersionId(document.getId());
        groupMapper.updateById(group);

        eventMapper.insertEvent(
                document.getTenantId(),
                group.getId(),
                document.getId(),
                "PUBLISH",
                "DRAFT",
                "PUBLISHED",
                "SYSTEM",
                null,
                null,
                "Phase 1.2 compatibility auto-publish after successful processing",
                "{\"source\":\"PHASE_1_2_AUTO_PUBLISH\"}"
        );
    }

    @Transactional(rollbackFor = Exception.class)
    public void softDelete(Document document, KnowledgeAccessService.Actor actor) {
        DocumentGroup group = groupMapper.selectByIdAndTenant(
                document.getDocumentGroupId(), document.getTenantId()
        );
        if (group == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "逻辑文档不存在");
        }

        OffsetDateTime now = OffsetDateTime.now();
        if (document.getId().equals(group.getCurrentPublishedVersionId())) {
            group.setCurrentPublishedVersionId(null);
            groupMapper.updateById(group);
        }
        document.setDeletedAt(now);
        documentMapper.updateById(document);

        List<Document> remaining = documentMapper.selectByGroupAndTenant(
                group.getId(), group.getTenantId()
        );
        if (remaining.isEmpty()) {
            group.setDeletedAt(now);
            groupMapper.updateById(group);
        }

        eventMapper.insertEvent(
                document.getTenantId(),
                group.getId(),
                document.getId(),
                "SOFT_DELETE",
                document.getLifecycleStatus(),
                "DELETED",
                "USER",
                actor.userId(),
                actor.role().name(),
                "Document version soft-deleted",
                "{\"chunksRetained\":true}"
        );
    }
}

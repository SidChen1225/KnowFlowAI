package com.knowflow.document.service;

import com.knowflow.common.config.KnowFlowProperties;
import com.knowflow.document.entity.DocumentTask;
import com.knowflow.document.mapper.DocumentTaskMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;

@Service
@RequiredArgsConstructor
public class DocumentTaskService {

    private final DocumentTaskMapper taskMapper;
    private final KnowFlowProperties properties;

    @Transactional(rollbackFor = Exception.class)
    public DocumentTask claimNext(String workerId) {
        DocumentTask candidate = taskMapper.claimCandidate();
        if (candidate == null) {
            return null;
        }
        int updated = taskMapper.claimById(
                candidate.getId(), candidate.getTenantId(), workerId
        );
        if (updated != 1) {
            return null;
        }
        return taskMapper.selectByIdAndTenant(
                candidate.getId(), candidate.getTenantId()
        );
    }

    /**
     * Message-driven claim. A message that loses the race is acknowledged by the
     * consumer without touching the pipeline.
     */
    @Transactional(rollbackFor = Exception.class)
    public DocumentTask claimById(Long taskId, Long tenantId, String workerId) {
        int updated = taskMapper.claimById(taskId, tenantId, workerId);
        if (updated != 1) {
            return null;
        }
        return taskMapper.selectByIdAndTenant(taskId, tenantId);
    }

    public DocumentTask findByIdAndTenant(Long taskId, Long tenantId) {
        return taskMapper.selectByIdAndTenant(taskId, tenantId);
    }

    @Transactional(rollbackFor = Exception.class)
    public int recoverStale() {
        OffsetDateTime cutoff = OffsetDateTime.now()
                .minus(properties.getProcessing().getStaleLockTimeout());
        return taskMapper.recoverStale(cutoff);
    }
}

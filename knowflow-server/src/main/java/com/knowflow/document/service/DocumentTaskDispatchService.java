package com.knowflow.document.service;

import com.knowflow.document.entity.DocumentTask;
import com.knowflow.document.mapper.DocumentTaskMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class DocumentTaskDispatchService {

    private final DocumentTaskMapper taskMapper;

    /**
     * Reserve a bounded batch with row locks and a short dispatch lease. The lease
     * is committed before the network call so a slow RabbitMQ broker does not hold a
     * database transaction open.
     */
    @Transactional(rollbackFor = Exception.class)
    public int resetStuckPublished(OffsetDateTime cutoff) {
        return taskMapper.resetStuckPublished(cutoff);
    }

    @Transactional(rollbackFor = Exception.class)
    public List<DocumentTask> reserveCandidates(int limit, OffsetDateTime leaseUntil) {
        List<DocumentTask> candidates = taskMapper.lockDispatchCandidates(limit);
        for (DocumentTask task : candidates) {
            taskMapper.reserveDispatch(task.getId(), leaseUntil);
        }
        return candidates;
    }

    @Transactional(rollbackFor = Exception.class)
    public boolean markPublished(Long taskId, OffsetDateTime publishedAt) {
        return taskMapper.markPublished(taskId, publishedAt) == 1;
    }

    @Transactional(rollbackFor = Exception.class)
    public boolean markPublishFailure(
            Long taskId,
            String error,
            OffsetDateTime nextPublishAt
    ) {
        return taskMapper.markPublishFailure(taskId, error, nextPublishAt) == 1;
    }
}

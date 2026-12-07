-- Phase 8: reliable RabbitMQ dispatch state for document tasks.
-- document_task remains the authoritative task state. The publish columns below
-- form a small transactional outbox: a task with published_at IS NULL is eligible
-- for the Dispatcher, and only a Publisher Confirm may set published_at.

ALTER TABLE document_task
    ADD COLUMN published_at TIMESTAMPTZ,
    ADD COLUMN next_publish_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    ADD COLUMN publish_attempts INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN last_publish_error TEXT,
    ADD COLUMN lock_version BIGINT NOT NULL DEFAULT 0;

ALTER TABLE document_task
    ADD CONSTRAINT ck_document_task_publish_attempts
        CHECK (publish_attempts >= 0),
    ADD CONSTRAINT ck_document_task_lock_version
        CHECK (lock_version >= 0);

-- Dispatch candidates: status=PENDING, published_at IS NULL, next_publish_at due.
CREATE INDEX idx_document_task_dispatch
    ON document_task (status, published_at, next_publish_at);

-- Stale PROCESSING recovery is based on locked_at; tenant/document remain indexed.
CREATE INDEX idx_document_task_stale
    ON document_task (status, locked_at);

COMMENT ON COLUMN document_task.published_at
    IS '最近一次 Publisher Confirm 成功时间；NULL 表示尚未成功投递';
COMMENT ON COLUMN document_task.next_publish_at
    IS 'Dispatcher 下次允许尝试投递的时间；与业务处理 available_at 独立';
COMMENT ON COLUMN document_task.publish_attempts
    IS '消息投递失败次数；不等于文档处理 attempts';
COMMENT ON COLUMN document_task.last_publish_error
    IS '最近一次消息投递失败原因，不包含文件内容或凭据';
COMMENT ON COLUMN document_task.lock_version
    IS '领取/恢复时递增的 fencing token，旧 Worker 不得覆盖新 Worker 的结果';

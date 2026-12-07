-- V6: embedding provenance, isolation and resumable embedding migration.
--
-- Existing vectors are intentionally backfilled from their owning knowledge
-- base. They must never be blindly labelled with the currently deployed model.

ALTER TABLE document_chunk
    ADD COLUMN embedding_model VARCHAR(120),
    ADD COLUMN embedding_dimension INTEGER,
    ADD COLUMN embedding_status VARCHAR(20) NOT NULL DEFAULT 'PENDING';

UPDATE document_chunk c
SET embedding_model = kb.embedding_model,
    embedding_dimension = kb.embedding_dimension,
    embedding_status = CASE
        WHEN c.embedding IS NULL THEN 'PENDING'
        ELSE 'READY'
    END
FROM knowledge_base kb
WHERE kb.id = c.knowledge_base_id
  AND kb.tenant_id = c.tenant_id;

ALTER TABLE document_chunk
    ADD CONSTRAINT ck_document_chunk_embedding_status
        CHECK (embedding_status IN ('PENDING', 'READY', 'FAILED'));

CREATE INDEX idx_document_chunk_embedding_lookup
    ON document_chunk (tenant_id, knowledge_base_id, embedding_model, embedding_status);

CREATE INDEX idx_document_chunk_embedding_dimension
    ON document_chunk (tenant_id, knowledge_base_id, embedding_dimension);

CREATE TABLE embedding_reindex_job (
    id BIGSERIAL PRIMARY KEY,
    tenant_id BIGINT NOT NULL,
    knowledge_base_id BIGINT NOT NULL,
    source_embedding_model VARCHAR(120) NOT NULL,
    target_embedding_model VARCHAR(120) NOT NULL,
    target_embedding_dimension INTEGER NOT NULL,
    total_chunks BIGINT NOT NULL DEFAULT 0,
    processed_chunks BIGINT NOT NULL DEFAULT 0,
    failed_chunks BIGINT NOT NULL DEFAULT 0,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    error_message TEXT,
    started_at TIMESTAMPTZ,
    finished_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_embedding_reindex_status
        CHECK (status IN ('PENDING', 'RUNNING', 'COMPLETED', 'FAILED', 'PAUSED')),
    CONSTRAINT fk_embedding_reindex_kb
        FOREIGN KEY (knowledge_base_id) REFERENCES knowledge_base(id)
);

-- One active migration per knowledge base. FAILED/COMPLETED jobs do not block
-- a later retry, while PENDING/RUNNING/PAUSED do.
CREATE UNIQUE INDEX uk_embedding_reindex_active
    ON embedding_reindex_job (tenant_id, knowledge_base_id)
    WHERE status IN ('PENDING', 'RUNNING', 'PAUSED');

CREATE INDEX idx_embedding_reindex_tenant_kb
    ON embedding_reindex_job (tenant_id, knowledge_base_id, created_at DESC);

CREATE INDEX idx_embedding_reindex_status
    ON embedding_reindex_job (status, created_at);

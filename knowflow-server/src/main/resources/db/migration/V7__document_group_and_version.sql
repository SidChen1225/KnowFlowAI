-- V7: logical documents, immutable document versions, and legacy migration.
--
-- document_group = logical document
-- document       = one concrete version
-- document_chunk.document_id = concrete version
--
-- This migration is deliberately conservative: only documents that were
-- already fully searchable under the V6 model are marked PUBLISHED. Everything
-- else remains DRAFT and is not silently exposed to RAG.

CREATE TABLE document_group (
    id                           BIGSERIAL PRIMARY KEY,
    tenant_id                    BIGINT NOT NULL,
    knowledge_base_id            BIGINT NOT NULL,
    title                        VARCHAR(255) NOT NULL,
    current_published_version_id BIGINT,
    lock_version                 INTEGER NOT NULL DEFAULT 0,
    created_by                   BIGINT NOT NULL,
    created_at                   TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at                   TIMESTAMPTZ NOT NULL DEFAULT now(),
    archived_at                  TIMESTAMPTZ,
    deleted_at                   TIMESTAMPTZ,
    -- Migration bookkeeping only. New groups leave this NULL. The unique
    -- index makes a rerun of the legacy backfill idempotent.
    legacy_document_id           BIGINT,

    CONSTRAINT uk_document_group_id_tenant UNIQUE (id, tenant_id),
    CONSTRAINT fk_document_group_kb
        FOREIGN KEY (knowledge_base_id, tenant_id)
        REFERENCES knowledge_base (id, tenant_id),
    CONSTRAINT fk_document_group_creator
        FOREIGN KEY (created_by) REFERENCES sys_user (id)
);

CREATE UNIQUE INDEX uk_document_group_legacy_document
    ON document_group (legacy_document_id)
    WHERE legacy_document_id IS NOT NULL;

CREATE INDEX idx_document_group_tenant_kb
    ON document_group (tenant_id, knowledge_base_id, deleted_at, updated_at DESC);

ALTER TABLE document
    ADD COLUMN document_group_id BIGINT,
    ADD COLUMN version_number INTEGER NOT NULL DEFAULT 1,
    ADD COLUMN lifecycle_status VARCHAR(30) NOT NULL DEFAULT 'DRAFT',
    ADD COLUMN lock_version INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN submitted_at TIMESTAMPTZ,
    ADD COLUMN approved_at TIMESTAMPTZ,
    ADD COLUMN published_at TIMESTAMPTZ,
    ADD COLUMN expires_at TIMESTAMPTZ,
    ADD COLUMN archived_at TIMESTAMPTZ,
    ADD COLUMN deleted_at TIMESTAMPTZ;

CREATE TABLE document_lifecycle_event (
    id                  BIGSERIAL PRIMARY KEY,
    tenant_id           BIGINT NOT NULL,
    document_group_id   BIGINT NOT NULL,
    document_id         BIGINT,
    event_type          VARCHAR(30) NOT NULL,
    from_status         VARCHAR(30),
    to_status           VARCHAR(30),
    actor_type          VARCHAR(20) NOT NULL DEFAULT 'USER',
    actor_id            BIGINT,
    actor_role          VARCHAR(20),
    comment             TEXT,
    metadata            JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT ck_document_lifecycle_event_type
        CHECK (event_type IN (
            'LEGACY_PUBLISH',
            'LEGACY_DRAFT',
            'PUBLISH',
            'SUPERSEDE',
            'EXPIRE',
            'ARCHIVE',
            'RESTORE',
            'SOFT_DELETE'
        )),
    CONSTRAINT ck_document_lifecycle_actor_type
        CHECK (actor_type IN ('USER', 'SYSTEM')),
    CONSTRAINT fk_document_lifecycle_group
        FOREIGN KEY (document_group_id, tenant_id)
        REFERENCES document_group (id, tenant_id)
);

CREATE INDEX idx_document_lifecycle_group
    ON document_lifecycle_event (tenant_id, document_group_id, created_at DESC);

CREATE INDEX idx_document_lifecycle_document
    ON document_lifecycle_event (tenant_id, document_id, created_at DESC);

CREATE UNIQUE INDEX uk_document_legacy_publish_event
    ON document_lifecycle_event (document_id)
    WHERE event_type = 'LEGACY_PUBLISH' AND document_id IS NOT NULL;

CREATE UNIQUE INDEX uk_document_legacy_draft_event
    ON document_lifecycle_event (document_id)
    WHERE event_type = 'LEGACY_DRAFT' AND document_id IS NOT NULL;

-- One group per historical document. Never merge by file_name or checksum.
INSERT INTO document_group (
    tenant_id,
    knowledge_base_id,
    title,
    created_by,
    legacy_document_id,
    created_at,
    updated_at
)
SELECT
    d.tenant_id,
    d.knowledge_base_id,
    d.file_name,
    d.created_by,
    d.id,
    d.created_at,
    d.updated_at
FROM document d
WHERE NOT EXISTS (
    SELECT 1
    FROM document_group g
    WHERE g.legacy_document_id = d.id
);

UPDATE document d
SET document_group_id = g.id,
    version_number = 1
FROM document_group g
WHERE g.legacy_document_id = d.id
  AND d.document_group_id IS NULL;

-- Eligibility is based on actual stored vectors, not only document.status.
-- The current deployment has no failed/pending historical documents, but this
-- predicate is intentionally valid for other deployments too.
UPDATE document d
SET lifecycle_status = 'PUBLISHED',
    published_at = coalesce(d.processed_at, d.created_at)
FROM knowledge_base kb
WHERE kb.id = d.knowledge_base_id
  AND kb.tenant_id = d.tenant_id
  AND d.status = 'COMPLETED'
  AND d.chunk_count > 0
  AND d.deleted_at IS NULL
  AND (SELECT count(*) FROM document_chunk c WHERE c.document_id = d.id)
      = d.chunk_count
  AND NOT EXISTS (
      SELECT 1
      FROM document_chunk c
      WHERE c.document_id = d.id
        AND (
            c.embedding IS NULL
            OR c.embedding_status <> 'READY'
            OR c.embedding_model IS DISTINCT FROM kb.embedding_model
            OR c.embedding_dimension IS DISTINCT FROM kb.embedding_dimension
        )
  )
  AND NOT EXISTS (
      SELECT 1
      FROM document_task t
      WHERE t.document_id = d.id
        AND t.status IN ('PENDING', 'PROCESSING')
  );

-- Only the unique PUBLISHED version becomes the current pointer.
UPDATE document_group g
SET current_published_version_id = d.id
FROM document d
WHERE d.document_group_id = g.id
  AND d.tenant_id = g.tenant_id
  AND d.lifecycle_status = 'PUBLISHED';

INSERT INTO document_lifecycle_event (
    tenant_id,
    document_group_id,
    document_id,
    event_type,
    from_status,
    to_status,
    actor_type,
    comment,
    metadata
)
SELECT
    d.tenant_id,
    d.document_group_id,
    d.id,
    'LEGACY_PUBLISH',
    NULL,
    'PUBLISHED',
    'SYSTEM',
    'Historical document was already searchable before V7',
    jsonb_build_object(
        'documentId', d.id,
        'chunkCount', d.chunk_count,
        'reason', 'MIGRATION_ELIGIBLE_V6_READY'
    )
FROM document d
WHERE d.lifecycle_status = 'PUBLISHED'
  AND NOT EXISTS (
      SELECT 1
      FROM document_lifecycle_event e
      WHERE e.document_id = d.id
        AND e.event_type = 'LEGACY_PUBLISH'
  );

INSERT INTO document_lifecycle_event (
    tenant_id,
    document_group_id,
    document_id,
    event_type,
    from_status,
    to_status,
    actor_type,
    comment,
    metadata
)
SELECT
    d.tenant_id,
    d.document_group_id,
    d.id,
    'LEGACY_DRAFT',
    NULL,
    'DRAFT',
    'SYSTEM',
    'Historical document did not satisfy V7 publish eligibility',
    jsonb_build_object(
        'documentId', d.id,
        'status', d.status,
        'chunkCount', d.chunk_count,
        'reason', 'MIGRATION_QUARANTINED_DRAFT'
    )
FROM document d
WHERE d.lifecycle_status = 'DRAFT'
  AND NOT EXISTS (
      SELECT 1
      FROM document_lifecycle_event e
      WHERE e.document_id = d.id
        AND e.event_type = 'LEGACY_DRAFT'
  );

ALTER TABLE document
    ALTER COLUMN document_group_id SET NOT NULL;

ALTER TABLE document
    ADD CONSTRAINT fk_document_group
        FOREIGN KEY (document_group_id, tenant_id)
        REFERENCES document_group (id, tenant_id),
    ADD CONSTRAINT ck_document_lifecycle
        CHECK (lifecycle_status IN (
            'DRAFT',
            'PENDING_APPROVAL',
            'APPROVED',
            'REJECTED',
            'PUBLISHED',
            'SUPERSEDED',
            'EXPIRED',
            'ARCHIVED'
        )),
    ADD CONSTRAINT uk_document_group_version
        UNIQUE (document_group_id, version_number),
    ADD CONSTRAINT uk_document_pointer_target
        UNIQUE (id, document_group_id, tenant_id, knowledge_base_id);

CREATE UNIQUE INDEX uk_document_one_published
    ON document (document_group_id)
    WHERE lifecycle_status = 'PUBLISHED'
      AND deleted_at IS NULL;

ALTER TABLE document_group
    ADD CONSTRAINT fk_group_current_published
        FOREIGN KEY (
            current_published_version_id,
            id,
            tenant_id,
            knowledge_base_id
        )
        REFERENCES document (
            id,
            document_group_id,
            tenant_id,
            knowledge_base_id
        )
        DEFERRABLE INITIALLY DEFERRED;

CREATE INDEX idx_document_group_version
    ON document (tenant_id, document_group_id, version_number DESC);

CREATE INDEX idx_document_lifecycle
    ON document (tenant_id, lifecycle_status, updated_at DESC);

CREATE INDEX idx_document_expiry
    ON document (expires_at)
    WHERE lifecycle_status = 'PUBLISHED' AND expires_at IS NOT NULL;

CREATE INDEX idx_document_deleted
    ON document (tenant_id, deleted_at);

-- The trigger is the final database guard for pointer/status consistency.
-- Application transactions still lock the group row and enforce the state
-- machine; this trigger protects against future code paths.
CREATE OR REPLACE FUNCTION knowflow_check_publish_pointer()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    g document_group%ROWTYPE;
    d document%ROWTYPE;
BEGIN
    IF TG_TABLE_NAME = 'document_group' THEN
        g := NEW;
    ELSE
        SELECT * INTO g
        FROM document_group
        WHERE id = NEW.document_group_id
          AND tenant_id = NEW.tenant_id;
        IF NOT FOUND THEN
            RETURN NULL;
        END IF;
    END IF;

    IF g.current_published_version_id IS NOT NULL THEN
        SELECT * INTO d
        FROM document
        WHERE id = g.current_published_version_id
          AND tenant_id = g.tenant_id;

        IF NOT FOUND THEN
            RAISE EXCEPTION 'current_published_version does not exist';
        END IF;
        IF d.document_group_id <> g.id
                OR d.knowledge_base_id <> g.knowledge_base_id
                OR d.tenant_id <> g.tenant_id THEN
            RAISE EXCEPTION 'current_published_version belongs to another group/kb/tenant';
        END IF;
        IF d.lifecycle_status <> 'PUBLISHED'
                OR d.status <> 'COMPLETED'
                OR d.deleted_at IS NOT NULL THEN
            RAISE EXCEPTION 'current_published_version must be PUBLISHED, COMPLETED and not deleted';
        END IF;
    ELSE
        IF EXISTS (
            SELECT 1
            FROM document x
            WHERE x.document_group_id = g.id
              AND x.lifecycle_status = 'PUBLISHED'
              AND x.deleted_at IS NULL
        ) THEN
            RAISE EXCEPTION 'PUBLISHED version exists without current_published_version';
        END IF;
    END IF;

    IF TG_TABLE_NAME = 'document'
            AND NEW.lifecycle_status = 'PUBLISHED'
            AND NEW.deleted_at IS NULL
            AND g.current_published_version_id IS DISTINCT FROM NEW.id THEN
        RAISE EXCEPTION 'PUBLISHED version must be the group current version';
    END IF;

    RETURN NULL;
END;
$$;

CREATE CONSTRAINT TRIGGER trg_document_group_publish_pointer
AFTER INSERT OR UPDATE OF current_published_version_id
ON document_group
DEFERRABLE INITIALLY DEFERRED
FOR EACH ROW EXECUTE FUNCTION knowflow_check_publish_pointer();

CREATE CONSTRAINT TRIGGER trg_document_publish_pointer
AFTER INSERT OR UPDATE OF lifecycle_status, status, deleted_at, document_group_id
ON document
DEFERRABLE INITIALLY DEFERRED
FOR EACH ROW EXECUTE FUNCTION knowflow_check_publish_pointer();

-- Citation snapshots must survive later version publication and soft deletion.
ALTER TABLE chat_source
    ADD COLUMN document_group_id BIGINT,
    ADD COLUMN document_version_number INTEGER;

CREATE INDEX idx_chat_source_group
    ON chat_source (tenant_id, document_group_id);

UPDATE chat_source s
SET document_group_id = d.document_group_id,
    document_version_number = d.version_number
FROM document d
WHERE d.id = s.document_id
  AND d.tenant_id = s.tenant_id
  AND s.document_group_id IS NULL;

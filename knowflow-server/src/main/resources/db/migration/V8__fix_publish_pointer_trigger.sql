-- V8: replace the V7 pointer-consistency trigger function.
--
-- The V7 function referenced NEW.lifecycle_status unconditionally. PostgreSQL
-- resolves composite fields even when the trigger is attached to
-- document_group, so it failed with "record new has no field lifecycle_status".
-- This replacement uses to_jsonb(NEW) so the same function can be attached to
-- both document_group and document.

CREATE OR REPLACE FUNCTION knowflow_check_publish_pointer()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    g document_group%ROWTYPE;
    d document%ROWTYPE;
    new_lifecycle TEXT;
    new_deleted_at TEXT;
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

    IF TG_TABLE_NAME = 'document' THEN
        new_lifecycle := to_jsonb(NEW)->>'lifecycle_status';
        new_deleted_at := to_jsonb(NEW)->>'deleted_at';
        IF new_lifecycle = 'PUBLISHED'
                AND new_deleted_at IS NULL
                AND g.current_published_version_id IS DISTINCT FROM NEW.id THEN
            RAISE EXCEPTION 'PUBLISHED version must be the group current version';
        END IF;
    END IF;

    RETURN NULL;
END;
$$;

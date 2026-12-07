-- V9: make destructive tenant/knowledge-base cleanup possible without
-- orphaning the Phase 1.2 group/version rows. Ordinary document deletion remains
-- soft deletion in the application; these cascades apply only when a tenant or
-- knowledge base is explicitly removed.

ALTER TABLE document_group
    DROP CONSTRAINT fk_document_group_kb,
    ADD CONSTRAINT fk_document_group_kb
        FOREIGN KEY (knowledge_base_id, tenant_id)
        REFERENCES knowledge_base (id, tenant_id)
        ON DELETE CASCADE;

ALTER TABLE document
    DROP CONSTRAINT fk_document_group,
    ADD CONSTRAINT fk_document_group
        FOREIGN KEY (document_group_id, tenant_id)
        REFERENCES document_group (id, tenant_id)
        ON DELETE CASCADE;

ALTER TABLE document_group
    DROP CONSTRAINT fk_group_current_published,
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
        ON DELETE CASCADE
        DEFERRABLE INITIALLY DEFERRED;

ALTER TABLE document_lifecycle_event
    DROP CONSTRAINT fk_document_lifecycle_group,
    ADD CONSTRAINT fk_document_lifecycle_group
        FOREIGN KEY (document_group_id, tenant_id)
        REFERENCES document_group (id, tenant_id)
        ON DELETE CASCADE;

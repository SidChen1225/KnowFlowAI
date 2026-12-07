-- =============================================================================
-- KnowFlow AI — Phase 2 V3
-- Authentication/session requirements and username support.
--
-- V1 and V2 are already applied and must never be edited.
-- This migration is additive and keeps existing rows valid:
--   * username is added nullable, backfilled, then made NOT NULL
--   * refresh-token family_id is added nullable, backfilled, then made NOT NULL
--   * duplicate PENDING invitations are revoked before the unique index is built
-- =============================================================================

-- -----------------------------------------------------------------------------
-- 1. Usernames
-- -----------------------------------------------------------------------------
ALTER TABLE sys_user ADD COLUMN username VARCHAR(50);

UPDATE sys_user
SET username = 'user_' || id
WHERE username IS NULL;

ALTER TABLE sys_user ALTER COLUMN username SET NOT NULL;

ALTER TABLE sys_user
    ADD CONSTRAINT ck_sys_user_username_format
    CHECK (username ~ '^[a-z0-9_]{3,32}$');

CREATE UNIQUE INDEX uk_sys_user_username_lower
    ON sys_user (lower(username));

COMMENT ON COLUMN sys_user.username IS
    '登录用户名，应用层统一 trim + lowercase；3-32 位小写字母/数字/下划线';

-- -----------------------------------------------------------------------------
-- 2. Refresh-token families and rotation audit
-- -----------------------------------------------------------------------------
ALTER TABLE sys_refresh_token ADD COLUMN family_id UUID;

UPDATE sys_refresh_token
SET family_id = gen_random_uuid()
WHERE family_id IS NULL;

ALTER TABLE sys_refresh_token ALTER COLUMN family_id SET NOT NULL;

ALTER TABLE sys_refresh_token ADD COLUMN used_at TIMESTAMPTZ;
ALTER TABLE sys_refresh_token ADD COLUMN revoked_reason VARCHAR(40);
ALTER TABLE sys_refresh_token ADD COLUMN replaced_by_token_id BIGINT;

ALTER TABLE sys_refresh_token
    ADD CONSTRAINT fk_refresh_token_replaced_by
    FOREIGN KEY (replaced_by_token_id)
    REFERENCES sys_refresh_token (id)
    ON DELETE SET NULL;

-- A refresh token belongs to a user session, not to a workspace.
ALTER TABLE sys_refresh_token ALTER COLUMN tenant_id DROP NOT NULL;

CREATE INDEX idx_refresh_token_family
    ON sys_refresh_token (family_id);

CREATE INDEX idx_refresh_token_family_active
    ON sys_refresh_token (family_id, expires_at)
    WHERE revoked_at IS NULL;

CREATE INDEX idx_refresh_token_replaced_by
    ON sys_refresh_token (replaced_by_token_id);

COMMENT ON COLUMN sys_refresh_token.family_id IS
    '登录会话族；轮换后的所有 Refresh Token 共享同一个 UUID';
COMMENT ON COLUMN sys_refresh_token.used_at IS
    '成功轮换时间；非空表示该 Token 已被使用';
COMMENT ON COLUMN sys_refresh_token.revoked_reason IS
    'ROTATED / LOGOUT / REUSE_DETECTED / EXPIRED / ADMIN_REVOKED';
COMMENT ON COLUMN sys_refresh_token.replaced_by_token_id IS
    '轮换后签发的新 Token；用于追踪家族链';
COMMENT ON COLUMN sys_refresh_token.tenant_id IS
    '登录时的初始工作空间快照，可为空；不作为任何授权依据';

-- -----------------------------------------------------------------------------
-- 3. Only one PENDING invitation per tenant/email
-- -----------------------------------------------------------------------------
-- Existing duplicates are revoked deterministically, keeping the oldest row.
WITH ranked AS (
    SELECT id,
           row_number() OVER (
               PARTITION BY tenant_id, lower(email)
               ORDER BY created_at, id
           ) AS rn
    FROM sys_tenant_invitation
    WHERE status = 'PENDING'
)
UPDATE sys_tenant_invitation invitation
SET status = 'REVOKED',
    updated_at = now()
FROM ranked
WHERE invitation.id = ranked.id
  AND ranked.rn > 1;

CREATE UNIQUE INDEX uk_tenant_invitation_pending_email
    ON sys_tenant_invitation (tenant_id, lower(email))
    WHERE status = 'PENDING';

COMMENT ON INDEX uk_tenant_invitation_pending_email IS
    '同一租户、同一邮箱最多一个待接受邀请';

-- Phase 7.1: API key scopes and usage counters.
-- Existing keys receive the read/chat scopes required by the data-plane allowlist.
ALTER TABLE tenant_api_key
    ADD COLUMN scopes VARCHAR(255) NOT NULL
        DEFAULT 'chat:use,knowledge:read';

ALTER TABLE tenant_api_key
    ADD COLUMN call_count BIGINT NOT NULL DEFAULT 0;

COMMENT ON COLUMN tenant_api_key.scopes IS '逗号分隔的 API Key 权限码，仅允许白名单 scope';
COMMENT ON COLUMN tenant_api_key.call_count IS 'API Key 认证成功累计次数，不是计费数据';

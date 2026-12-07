package com.knowflow.persistence;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that V3 can be applied on top of an existing V2 database that already
 * contains legacy users, refresh tokens and duplicate PENDING invitations.
 *
 * <p>Uses a dedicated local PostgreSQL database instead of Testcontainers because
 * the harness process cannot open the Windows Docker named pipe. The database is
 * reset at the start of the test and is never the development database.</p>
 */
class V3MigrationCompatibilityTest {

    private static final String DB_URL = System.getenv().getOrDefault(
            "TEST_MIGRATION_DB_URL",
            "jdbc:postgresql://localhost:5432/knowflow_migration_test"
    );
    private static final String DB_USER = System.getenv().getOrDefault(
            "TEST_DB_USERNAME", "knowflow"
    );
    private static final String DB_PASSWORD = System.getenv().getOrDefault(
            "TEST_DB_PASSWORD", "knowflow_pg_dev_2026"
    );

    @Test
    void upgradesLegacyV2RowsWithoutLosingData() throws Exception {
        resetSchema();

        Flyway.configure()
                .dataSource(DB_URL, DB_USER, DB_PASSWORD)
                .locations("classpath:db/migration")
                .placeholders(Map.of("embedding_dimension", "768"))
                .target(MigrationVersion.fromVersion("2"))
                .load()
                .migrate();

        long userId;
        long tenantId;
        long refreshTokenId;
        try (Connection connection = connect()) {
            userId = insertReturningId(connection, """
                    INSERT INTO sys_user (email, password_hash, display_name, status)
                    VALUES ('Legacy@Example.com', 'legacy-hash', 'Legacy User', 'ACTIVE')
                    RETURNING id
                    """);

            try (PreparedStatement statement = connection.prepareStatement("""
                    INSERT INTO sys_tenant (name, slug, plan, status, owner_user_id)
                    VALUES ('Legacy Workspace', 'legacy-workspace', 'TEAM', 'ACTIVE', ?)
                    RETURNING id
                    """)) {
                statement.setLong(1, userId);
                try (ResultSet resultSet = statement.executeQuery()) {
                    resultSet.next();
                    tenantId = resultSet.getLong(1);
                }
            }

            try (PreparedStatement statement = connection.prepareStatement("""
                    INSERT INTO sys_refresh_token (user_id, tenant_id, token_hash, expires_at)
                    VALUES (?, ?, 'legacy-refresh-token', now() + interval '1 day')
                    RETURNING id
                    """)) {
                statement.setLong(1, userId);
                statement.setLong(2, tenantId);
                try (ResultSet resultSet = statement.executeQuery()) {
                    resultSet.next();
                    refreshTokenId = resultSet.getLong(1);
                }
            }

            insertInvitation(connection, tenantId, userId, "Member@Example.com", "legacy-invitation-1");
            insertInvitation(connection, tenantId, userId, "member@example.com", "legacy-invitation-2");
        }

        Flyway.configure()
                .dataSource(DB_URL, DB_USER, DB_PASSWORD)
                .locations("classpath:db/migration")
                .placeholders(Map.of("embedding_dimension", "768"))
                .target(MigrationVersion.fromVersion("3"))
                .load()
                .migrate();

        try (Connection connection = connect()) {
            assertThat(queryString(connection, "SELECT username FROM sys_user WHERE id = " + userId))
                    .isEqualTo("user_" + userId);

            assertThat(queryString(connection, "SELECT family_id::text FROM sys_refresh_token WHERE id = " + refreshTokenId))
                    .isNotBlank();

            assertThat(queryString(connection, """
                    SELECT is_nullable
                    FROM information_schema.columns
                    WHERE table_schema = 'public'
                      AND table_name = 'sys_refresh_token'
                      AND column_name = 'tenant_id'
                    """))
                    .isEqualTo("YES");

            assertThat(queryInt(connection, """
                    SELECT count(*) FROM sys_tenant_invitation
                    WHERE tenant_id = %d AND status = 'PENDING'
                    """.formatted(tenantId)))
                    .isEqualTo(1);

            assertThat(queryInt(connection, """
                    SELECT count(*) FROM sys_tenant_invitation
                    WHERE tenant_id = %d AND status = 'REVOKED'
                    """.formatted(tenantId)))
                    .isEqualTo(1);

            assertThat(queryInt(connection, """
                    SELECT count(*) FROM pg_indexes
                    WHERE schemaname = 'public'
                      AND indexname = 'uk_tenant_invitation_pending_email'
                    """))
                    .isEqualTo(1);

            assertThat(queryString(connection, "SELECT version FROM flyway_schema_history ORDER BY installed_rank DESC LIMIT 1"))
                    .isEqualTo("3");
        }
    }

    private Connection connect() throws Exception {
        return DriverManager.getConnection(DB_URL, DB_USER, DB_PASSWORD);
    }

    private void resetSchema() throws Exception {
        try (Connection connection = connect();
             Statement statement = connection.createStatement()) {
            statement.execute("DROP SCHEMA IF EXISTS public CASCADE");
            statement.execute("CREATE SCHEMA public");
        }
    }

    private long insertReturningId(Connection connection, String sql) throws Exception {
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            resultSet.next();
            return resultSet.getLong(1);
        }
    }

    private void insertInvitation(
            Connection connection,
            long tenantId,
            long invitedBy,
            String email,
            String tokenHash
    ) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO sys_tenant_invitation
                    (tenant_id, email, role, token_hash, invited_by, status, expires_at)
                VALUES (?, ?, 'MEMBER', ?, ?, 'PENDING', now() + interval '2 days')
                """)) {
            statement.setLong(1, tenantId);
            statement.setString(2, email);
            statement.setString(3, tokenHash);
            statement.setLong(4, invitedBy);
            statement.executeUpdate();
        }
    }

    private String queryString(Connection connection, String sql) throws Exception {
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            resultSet.next();
            return resultSet.getString(1);
        }
    }

    private int queryInt(Connection connection, String sql) throws Exception {
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            resultSet.next();
            return resultSet.getInt(1);
        }
    }
}

package com.knowflow.common.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fails fast when the physical pgvector dimension differs from the configured embedding
 * model dimension. A mismatch would silently corrupt recall or make inserts fail later.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DatabaseMetadataVerifier implements ApplicationRunner {

    private static final Pattern VECTOR_TYPE = Pattern.compile("vector\\((\\d+)\\)");

    private final JdbcTemplate jdbcTemplate;
    private final KnowFlowProperties properties;

    @Override
    public void run(ApplicationArguments args) {
        String extensionVersion = vectorExtensionVersion();
        String columnType = embeddingColumnType();
        int actualDimension = parseDimension(columnType);

        if (actualDimension != properties.getEmbeddingDimension()) {
            throw new IllegalStateException("""
                    Embedding dimension mismatch: configuration is %d but database column is %s.
                    Set EMBEDDING_DIMENSION consistently BEFORE the first Flyway migration, or
                    create a new migration/reindex when changing the model dimension.
                    """.formatted(properties.getEmbeddingDimension(), columnType));
        }
        log.info(
                "Infrastructure verified: pgvector={}, embeddingColumn={}, configuredDimension={}",
                extensionVersion, columnType, properties.getEmbeddingDimension()
        );
    }

    public String vectorExtensionVersion() {
        List<String> versions = jdbcTemplate.queryForList(
                "SELECT extversion FROM pg_extension WHERE extname = 'vector'",
                String.class
        );
        if (versions.isEmpty()) {
            throw new IllegalStateException("pgvector extension is missing. Run Flyway migrations.");
        }
        return versions.getFirst();
    }

    public String embeddingColumnType() {
        List<String> types = jdbcTemplate.queryForList("""
                SELECT format_type(a.atttypid, a.atttypmod)
                FROM pg_attribute a
                JOIN pg_class c ON c.oid = a.attrelid
                JOIN pg_namespace n ON n.oid = c.relnamespace
                WHERE n.nspname = 'public'
                  AND c.relname = 'document_chunk'
                  AND a.attname = 'embedding'
                  AND a.attnum > 0
                  AND NOT a.attisdropped
                """, String.class);
        if (types.isEmpty()) {
            throw new IllegalStateException(
                    "document_chunk.embedding was not found. Flyway migration likely did not complete."
            );
        }
        return types.getFirst();
    }

    public int parseDimension(String columnType) {
        Matcher matcher = VECTOR_TYPE.matcher(columnType);
        if (!matcher.matches()) {
            throw new IllegalStateException("Unexpected pgvector column type: " + columnType);
        }
        return Integer.parseInt(matcher.group(1));
    }
}

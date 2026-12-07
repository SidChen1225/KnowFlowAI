package com.knowflow.system;

import com.knowflow.common.config.DatabaseMetadataVerifier;
import com.knowflow.common.config.KnowFlowProperties;
import com.knowflow.common.response.ApiResponse;
import com.knowflow.system.vo.SystemHealthVO;
import com.knowflow.system.vo.SystemInfoVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;

/**
 * Phase-1 infrastructure endpoints only. Business modules must not be placed here.
 */
@Slf4j
@Tag(name = "System", description = "服务健康与运行信息（第一阶段）")
@RestController
@RequestMapping("/api/v1/system")
@RequiredArgsConstructor
public class SystemController {

    private final JdbcTemplate jdbcTemplate;
    private final StringRedisTemplate stringRedisTemplate;
    private final DatabaseMetadataVerifier metadataVerifier;
    private final KnowFlowProperties properties;
    private final Environment environment;

    @Value("${spring.application.name:knowflow-server}")
    private String applicationName;

    @Value("${info.app.version:dev}")
    private String applicationVersion;

    @Operation(summary = "服务健康检查", description = "检查 PostgreSQL、Redis、pgvector 及实际向量维度")
    @GetMapping("/health")
    public ResponseEntity<ApiResponse<SystemHealthVO>> health() {
        String database = "UP";
        String redis = "UP";
        String vectorExtension = "UNKNOWN";
        String embeddingColumn = "UNKNOWN";
        int actualDimension = 0;

        try {
            Integer value = jdbcTemplate.queryForObject("SELECT 1", Integer.class);
            vectorExtension = metadataVerifier.vectorExtensionVersion();
            embeddingColumn = metadataVerifier.embeddingColumnType();
            actualDimension = metadataVerifier.parseDimension(embeddingColumn);
            if (value == null || value != 1) {
                database = "DOWN";
            }
        } catch (Exception ex) {
            database = "DOWN";
            log.error("Database health check failed", ex);
        }

        try {
            String pong = stringRedisTemplate.execute(
                    (RedisCallback<String>) connection -> connection.ping()
            );
            redis = "PONG".equalsIgnoreCase(pong) ? "UP" : "DEGRADED";
        } catch (Exception ex) {
            redis = "DOWN";
            log.error("Redis health check failed", ex);
        }

        boolean up = "UP".equals(database)
                && "UP".equals(redis)
                && actualDimension == properties.getEmbeddingDimension();
        String overall = up ? "UP" : "DOWN";
        HttpStatus httpStatus = up ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE;

        SystemHealthVO body = new SystemHealthVO(
                overall,
                database,
                redis,
                vectorExtension,
                embeddingColumn,
                actualDimension,
                OffsetDateTime.now(ZoneOffset.UTC)
        );
        return ResponseEntity.status(httpStatus).body(new ApiResponse<>(
                httpStatus.value(),
                up ? "success" : "service dependencies are unhealthy",
                body
        ));
    }

    @Operation(summary = "服务运行信息", description = "返回版本、环境、Java 与向量维度配置")
    @GetMapping("/info")
    public ApiResponse<SystemInfoVO> info() {
        List<String> profiles = Arrays.asList(environment.getActiveProfiles());
        return ApiResponse.success(new SystemInfoVO(
                applicationName,
                applicationVersion,
                Runtime.version().toString(),
                properties.getEnvironment(),
                profiles,
                properties.getEmbeddingDimension(),
                OffsetDateTime.now(ZoneOffset.UTC)
        ));
    }
}

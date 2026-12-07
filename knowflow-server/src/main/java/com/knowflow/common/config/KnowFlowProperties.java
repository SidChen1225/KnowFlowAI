package com.knowflow.common.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Application-level settings that are not secrets.
 *
 * <p>The embedding dimension is deliberately validated against both the configured
 * model output and the physical {@code document_chunk.embedding} column at startup.</p>
 */
@Getter
@Setter
@Validated
@ConfigurationProperties(prefix = "knowflow")
public class KnowFlowProperties {

    /**
     * Must match the Embedding model output and the Flyway-created vector dimension.
     * pgvector HNSW indexes support at most 2000 dimensions for the {@code vector} type.
     */
    @Min(128)
    @Max(2000)
    private int embeddingDimension = 768;

    @NotBlank
    private String environment = "dev";

    private Cors cors = new Cors();
    private FileStorage fileStorage = new FileStorage();
    private Invitation invitation = new Invitation();
    private HttpProxy httpProxy = new HttpProxy();
    private Embedding embedding = new Embedding();
    private Processing processing = new Processing();
    private Chat chat = new Chat();
    private Rerank rerank = new Rerank();
    private Usage usage = new Usage();

    @Getter
    @Setter
    public static class Cors {
        private List<String> allowedOrigins = new ArrayList<>(List.of("http://localhost:5173"));
    }

    @Getter
    @Setter
    public static class FileStorage {
        /**
         * Persistent path outside the operating-system temp directory.
         * Phase 3 will resolve it through StorageService and validate path traversal.
         */
        @NotBlank
        private String root = "./data/uploads";
    }

    @Getter
    @Setter
    public static class Invitation {
        /**
         * Dev-only convenience: return the raw invitation token once in the create
         * response because this phase has no email delivery integration.
         */
        private boolean exposeToken = false;

        private Duration ttl = Duration.ofHours(72);
    }

    /**
     * Outbound HTTP proxy for Chat / Embedding / Rerank providers.
     * Leave host empty to connect directly.
     */
    @Getter
    @Setter
    public static class HttpProxy {
        private String host = "";
        private int port = 0;
    }

    @Getter
    @Setter
    public static class Embedding {
        /**
         * local = deterministic hash provider (dev/test only);
         * openai = OpenAI-compatible /embeddings endpoint.
         */
        private String provider = "local";
        private String baseUrl = "";
        private String apiKey = "";
        private String model = "local-hash-768";
        private int batchSize = 32;
        private boolean allowLocalInProduction = false;
    }

    @Getter
    @Setter
    public static class Processing {
        /**
         * database = legacy PostgreSQL polling worker; rabbit = Dispatcher + AMQP
         * consumer. The two modes must never run in the same application context.
         */
        private String transport = "rabbit";
        private long workerIntervalMs = 2000;
        private int batchSize = 1;
        private int maxAttempts = 3;
        private Duration staleLockTimeout = Duration.ofMinutes(10);
        private int maxPages = 500;
        private int maxChars = 2_000_000;
        private int maxChunks = 20_000;
        private Rabbit rabbit = new Rabbit();
    }

    @Getter
    @Setter
    public static class Rabbit {
        private long dispatchIntervalMs = 1000;
        private int dispatchBatchSize = 20;
        private Duration dispatchLease = Duration.ofSeconds(30);
        private Duration confirmTimeout = Duration.ofSeconds(5);
        private Duration publishBackoffBase = Duration.ofSeconds(1);
        private Duration publishBackoffMax = Duration.ofSeconds(60);
        private Duration republishAfter = Duration.ofMinutes(5);
        private int prefetch = 1;
        private int concurrency = 1;
        private int maxConcurrency = 2;
    }

    @Getter
    @Setter
    public static class Chat {
        private String provider = "local";
        private String baseUrl = "";
        private String apiKey = "";
        private String model = "local-extractive";
        private double temperature = 0.2;
        private int maxTokens = 1024;
        private int topK = 5;
        private double minScore = 0.0;
        private int maxContextChars = 12_000;
        private boolean allowLocalInProduction = false;
    }

    @Getter
    @Setter
    public static class Rerank {
        private String provider = "local";
        private String baseUrl = "";
        private String apiKey = "";
        private String model = "local-lexical";
        private int topN = 5;
        private double scoreThreshold = 0.0;
        private boolean allowLocalInProduction = false;
    }

    @Getter
    @Setter
    public static class Usage {
        private long monthlyTokenLimit = 10_000_000;
        private int storageLimitGb = 10;
    }
}

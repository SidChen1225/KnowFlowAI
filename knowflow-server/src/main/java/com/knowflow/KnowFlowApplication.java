package com.knowflow;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.annotation.EnableTransactionManagement;

/**
 * KnowFlow AI backend entry point.
 *
 * <p>Phase 1 intentionally exposes only infrastructure/system endpoints. Authentication,
 * tenant isolation and business modules are implemented in the following phases.</p>
 */
@SpringBootApplication
@ConfigurationPropertiesScan
@EnableTransactionManagement
@EnableScheduling
public class KnowFlowApplication {

    public static void main(String[] args) {
        SpringApplication.run(KnowFlowApplication.class, args);
    }
}

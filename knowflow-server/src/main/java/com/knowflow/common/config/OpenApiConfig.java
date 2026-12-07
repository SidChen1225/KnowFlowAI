package com.knowflow.common.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    public static final String BEARER_AUTH = "bearerAuth";

    @Bean
    public OpenAPI knowFlowOpenApi(@Value("${spring.application.name}") String applicationName) {
        return new OpenAPI()
                .info(new Info()
                        .title("KnowFlow AI API")
                        .version("v1")
                        .description("""
                                KnowFlow AI 企业级智能知识库 SaaS 后端接口。

                                当前已开放系统健康、认证、工作空间、成员/RBAC、邀请与部门接口。
                                知识库、文档与 RAG 接口将在后续阶段按约定加入 /api/v1。
                                """)
                        .contact(new Contact().name("KnowFlow AI Engineering")))
                .components(new Components().addSecuritySchemes(
                        BEARER_AUTH,
                        new SecurityScheme()
                                .name(BEARER_AUTH)
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")
                                .description("Access Token 携带用户与会话标识；租户由经过校验的 X-Tenant-Id 提供")
                ))
                // Protected endpoints use the scheme; public auth endpoints override it.
                .addSecurityItem(new SecurityRequirement().addList(BEARER_AUTH));
    }
}

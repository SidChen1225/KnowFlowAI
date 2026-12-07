package com.knowflow.common.config;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OpenApiDocumentationTest {

    private static final List<String> PHASE_2_PATHS = List.of(
            "/api/v1/system/health",
            "/api/v1/auth/register",
            "/api/v1/auth/login",
            "/api/v1/auth/refresh",
            "/api/v1/auth/logout",
            "/api/v1/auth/me",
            "/api/v1/tenants",
            "/api/v1/tenants/current",
            "/api/v1/tenants/switch",
            "/api/v1/tenants/{tenantId}",
            "/api/v1/tenants/members",
            "/api/v1/tenants/members/{memberId}/role",
            "/api/v1/tenants/members/{memberId}",
            "/api/v1/tenants/members/invitations",
            "/api/v1/tenants/members/invitations/accept",
            "/api/v1/tenants/members/invitations/{invitationId}",
            "/api/v1/tenants/departments",
            "/api/v1/knowledge-bases",
            "/api/v1/knowledge-bases/{knowledgeBaseId}",
            "/api/v1/knowledge-bases/{knowledgeBaseId}/reindex",
            "/api/v1/knowledge-bases/embedding-models",
            "/api/v1/knowledge-bases/{knowledgeBaseId}/documents",
            "/api/v1/documents/{documentId}",
            "/api/v1/documents/{documentId}/status",
            "/api/v1/documents/{documentId}/retry",
            "/api/v1/chat/stream",
            "/api/v1/chat/conversations",
            "/api/v1/chat/conversations/{conversationId}",
            "/api/v1/chat/conversations/{conversationId}/messages",
            "/api/v1/applications",
            "/api/v1/applications/{applicationId}",
            "/api/v1/applications/{applicationId}/publish",
            "/api/v1/usage/stats",
            "/api/v1/settings/models",
            "/api/v1/settings/api-keys",
            "/api/v1/settings/api-keys/{id}",
            "/api/v1/settings/notifications",
            "/api/v1/dashboard/stats",
            "/api/v1/tenants/members/{memberId}/status"
    );

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void openApiContainsAllPhase2PathsAndBearerScheme() throws Exception {
        MvcResult result = mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode document = objectMapper.readTree(result.getResponse().getContentAsString());
        JsonNode paths = document.path("paths");
        assertThat(paths.isObject()).isTrue();

        PHASE_2_PATHS.forEach(path ->
                assertThat(paths.has(path))
                        .as("OpenAPI path %s", path)
                        .isTrue()
        );

        JsonNode bearer = document.path("components")
                .path("securitySchemes")
                .path("bearerAuth");
        assertThat(bearer.path("type").asText()).isEqualTo("http");
        assertThat(bearer.path("scheme").asText()).isEqualTo("bearer");
        assertThat(bearer.path("bearerFormat").asText()).isEqualTo("JWT");
    }
}

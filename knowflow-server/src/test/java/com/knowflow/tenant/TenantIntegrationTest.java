package com.knowflow.tenant;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class TenantIntegrationTest {

    private static final String TENANT_HEADER = "X-Tenant-Id";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void listCreateCurrentGetAndUpdateWorkspace() throws Exception {
        JsonNode auth = register();
        String access = auth.path("accessToken").asText();
        long defaultTenantId = auth.path("workspaces").path(0).path("id").asLong();

        mockMvc.perform(get("/api/v1/tenants")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + access))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1));

        MvcResult created = mockMvc.perform(post("/api/v1/tenants")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + access)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Second Workspace",
                                "industry", "Software"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.role").value("OWNER"))
                .andReturn();

        JsonNode second = objectMapper.readTree(created.getResponse().getContentAsString()).path("data");
        long secondTenantId = second.path("id").asLong();
        assertThat(second.path("name").asText()).isEqualTo("Second Workspace");
        assertThat(second.path("industry").asText()).isEqualTo("Software");

        mockMvc.perform(get("/api/v1/tenants")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + access))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2));

        mockMvc.perform(get("/api/v1/tenants/current")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + access)
                        .header(TENANT_HEADER, secondTenantId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(secondTenantId))
                .andExpect(jsonPath("$.data.role").value("OWNER"))
                .andExpect(jsonPath("$.data.permissions").isArray());

        mockMvc.perform(get("/api/v1/tenants/" + defaultTenantId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + access)
                        .header(TENANT_HEADER, defaultTenantId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(defaultTenantId));

        mockMvc.perform(get("/api/v1/tenants/" + secondTenantId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + access)
                        .header(TENANT_HEADER, defaultTenantId))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));

        mockMvc.perform(put("/api/v1/tenants/" + secondTenantId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + access)
                        .header(TENANT_HEADER, secondTenantId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Renamed Workspace"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Renamed Workspace"));
    }

    @Test
    void switchAndMeExposeCurrentWorkspaceRoleAndPermissions() throws Exception {
        JsonNode auth = register();
        String access = auth.path("accessToken").asText();
        long tenantId = auth.path("workspaces").path(0).path("id").asLong();

        mockMvc.perform(post("/api/v1/tenants/switch")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + access)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "tenantId", tenantId
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(tenantId))
                .andExpect(jsonPath("$.data.role").value("OWNER"));

        mockMvc.perform(get("/api/v1/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + access)
                        .header(TENANT_HEADER, tenantId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.currentWorkspace.id").value(tenantId))
                .andExpect(jsonPath("$.data.currentRole").value("OWNER"))
                .andExpect(jsonPath("$.data.permissions").isArray());

        mockMvc.perform(get("/api/v1/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + access))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.currentWorkspace").doesNotExist());
    }

    @Test
    void pathTenantMustMatchHeaderAndMissingHeaderIsForbidden() throws Exception {
        JsonNode auth = register();
        String access = auth.path("accessToken").asText();
        long tenantId = auth.path("workspaces").path(0).path("id").asLong();

        mockMvc.perform(get("/api/v1/tenants/current")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + access))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));

        mockMvc.perform(get("/api/v1/tenants/" + tenantId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + access))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));

        mockMvc.perform(get("/api/v1/tenants/" + tenantId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + access)
                        .header(TENANT_HEADER, backofficeTenantId(auth)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
    }

    @Test
    void userCannotSwitchToOrAddressAnotherTenantsWorkspace() throws Exception {
        JsonNode authA = register();
        JsonNode authB = register();
        String accessA = authA.path("accessToken").asText();
        long tenantB = authB.path("workspaces").path(0).path("id").asLong();

        mockMvc.perform(post("/api/v1/tenants/switch")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "tenantId", tenantB
                        ))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));

        mockMvc.perform(get("/api/v1/tenants/" + tenantB)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessA)
                        .header(TENANT_HEADER, tenantB))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));

        mockMvc.perform(put("/api/v1/tenants/" + tenantB)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessA)
                        .header(TENANT_HEADER, tenantB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Hijacked"
                        ))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
    }

    @Test
    void invalidTenantHeaderIsForbidden() throws Exception {
        JsonNode auth = register();
        String access = auth.path("accessToken").asText();

        mockMvc.perform(get("/api/v1/tenants/current")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + access)
                        .header(TENANT_HEADER, "not-a-number"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));

        mockMvc.perform(get("/api/v1/tenants/current")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + access)
                        .header(TENANT_HEADER, "999999999"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
    }

    private long backofficeTenantId(JsonNode auth) {
        // A numeric id that is not the user's tenant. The exact value is irrelevant;
        // the path/header mismatch must be rejected before tenant lookup.
        return auth.path("workspaces").path(0).path("id").asLong() + 10_000_000L;
    }

    private JsonNode register() throws Exception {
        String username = "ten_" + UUID.randomUUID().toString().substring(0, 8);
        String email = username + "@example.com";
        MvcResult result = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", username,
                                "email", email,
                                "password", "Test123456"
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).path("data");
    }
}

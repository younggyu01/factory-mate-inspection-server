package com.hanium.smartglass.api.inspection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Default profile (no "persistence"): the existing server must start and behave as before without a database. */
@SpringBootTest
@AutoConfigureMockMvc
class InspectionCaseDefaultProfileSecurityTest {
    private static final String USER = "inspection-user-" + UUID.randomUUID();
    private static final String PASSWORD = "inspection-password-" + UUID.randomUUID();
    private static final String ENDPOINT = "/api/v1/inspection-cases";
    private static final String KEY = "0b7c1f0e-5d1a-4c1e-9f6a-2b3c4d5e6f70";
    private static final String BODY = "{\"equipmentId\":\"CNC-MILL-01\"}";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ApplicationContext context;

    @DynamicPropertySource
    static void users(DynamicPropertyRegistry registry) {
        registry.add("spring.security.user.name", () -> USER);
        registry.add("spring.security.user.password", () -> PASSWORD);
    }

    @Test
    void noDataSourceOrFlywayIsCreatedWithoutThePersistenceProfile() {
        assertThat(context.getBeanNamesForType(DataSource.class)).isEmpty();
        assertThat(context.getBeanNamesForType(Flyway.class)).isEmpty();
    }

    @Test
    void healthStaysAnonymousAndUpWithoutADatabase() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void anonymousIsUnauthorized() throws Exception {
        mockMvc.perform(json(post(ENDPOINT)).with(csrf())).andExpect(status().isUnauthorized());
        mockMvc.perform(get(ENDPOINT + "/" + UUID.randomUUID())).andExpect(status().isUnauthorized());
    }

    @Test
    void authenticatedWithoutCsrfIsForbidden() throws Exception {
        mockMvc.perform(json(post(ENDPOINT)).with(httpBasic(USER, PASSWORD))).andExpect(status().isForbidden());
    }

    @Test
    void authenticatedValidRequestIsExplicitly503NotFakeSuccess() throws Exception {
        mockMvc.perform(json(post(ENDPOINT)).with(httpBasic(USER, PASSWORD)).with(csrf()))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.errorCode").value("INSPECTION_CASE_UNAVAILABLE"));
        mockMvc.perform(get(ENDPOINT + "/" + UUID.randomUUID()).with(httpBasic(USER, PASSWORD)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.errorCode").value("INSPECTION_CASE_UNAVAILABLE"));
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder builder) {
        return builder.contentType(MediaType.APPLICATION_JSON).header("Idempotency-Key", KEY).content(BODY);
    }
}

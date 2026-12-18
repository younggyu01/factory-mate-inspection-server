package com.hanium.smartglass.config;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest
@AutoConfigureMockMvc
class SecurityConfigTest {

    private static final String TEST_USERNAME = "test-user-" + UUID.randomUUID();
    private static final String TEST_PASSWORD = "test-password-" + UUID.randomUUID();
    private static final String SMART_GLASS_SIMULATION_ENDPOINT =
            "/api/v1/smart-glass/spindle-inspection-simulations";
    private static final String SMART_GLASS_SIMULATION_REQUEST = """
            {
              "correlationId": "rv101-security-correlation",
              "equipmentId": "CNC-MILL-01",
              "intent": "INSPECT",
              "inspectionTarget": "SPINDLE_AREA",
              "sceneCondition": "NOMINAL"
            }
            """;

    @Autowired
    private MockMvc mockMvc;

    @DynamicPropertySource
    static void configureTestUser(DynamicPropertyRegistry registry) {
        registry.add("spring.security.user.name", () -> TEST_USERNAME);
        registry.add("spring.security.user.password", () -> TEST_PASSWORD);
        registry.add("app.integrations.simulation.enabled", () -> false);
    }

    @Test
    void anonymousCanAccessActuatorHealth() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk());
    }

    @Test
    void anonymousCannotAccessOtherApplicationRequests() throws Exception {
        mockMvc.perform(get("/"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void anonymousWithCsrfIsUnauthorized() throws Exception {
        mockMvc.perform(multipart("/api/v1/demo/experiments/analyze")
                        .file(analyzeFile())
                        .param("equipmentId", "CNC-MILL-01")
                        .with(csrf()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void authenticatedWithoutCsrfIsForbidden() throws Exception {
        mockMvc.perform(multipart("/api/v1/demo/experiments/analyze")
                        .file(analyzeFile())
                        .param("equipmentId", "CNC-MILL-01")
                        .with(user("test-user")))
                .andExpect(status().isForbidden());
    }

    @Test
    void authenticatedWithCsrfReachesAnalyzeApplicationBoundary() throws Exception {
        mockMvc.perform(multipart("/api/v1/demo/experiments/analyze")
                        .file(analyzeFile())
                        .with(user("test-user"))
                        .with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode").value("INVALID_ANALYZE_REQUEST"))
                .andExpect(jsonPath("$.correlationId").isNotEmpty());
    }

    @Test
    void anonymousCsrfEndpointIsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/v1/security/csrf"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void validHttpBasicCanAcquireCsrfToken() throws Exception {
        mockMvc.perform(get("/api/v1/security/csrf")
                .with(httpBasic(TEST_USERNAME, TEST_PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.headerName").value("X-CSRF-TOKEN"))
                .andExpect(jsonPath("$.parameterName").value("_csrf"))
                .andExpect(jsonPath("$.token").isNotEmpty());
    }

    @Test
    void invalidHttpBasicCannotAcquireCsrfToken() throws Exception {
        mockMvc.perform(get("/api/v1/security/csrf")
                        .with(httpBasic(TEST_USERNAME, TEST_PASSWORD + "-invalid")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void acquiredCsrfTokenAndSameSessionWithHttpBasicReachAnalyzeApplicationBoundary()
            throws Exception {
        MvcResult csrfResult = mockMvc.perform(get("/api/v1/security/csrf")
                        .with(httpBasic(TEST_USERNAME, TEST_PASSWORD)))
                .andExpect(status().isOk())
                .andReturn();

        String csrfResponse = csrfResult.getResponse().getContentAsString();
        String headerName = JsonPath.read(csrfResponse, "$.headerName");
        String token = JsonPath.read(csrfResponse, "$.token");
        MockHttpSession session = (MockHttpSession) csrfResult.getRequest().getSession(false);

        assertThat(headerName).isEqualTo("X-CSRF-TOKEN");
        assertThat(token).isNotBlank();
        assertThat(session).isNotNull();

        mockMvc.perform(multipart("/api/v1/demo/experiments/analyze")
                        .file(analyzeFile())
                        .session(session)
                        .header(headerName, token)
                        .with(httpBasic(TEST_USERNAME, TEST_PASSWORD)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode").value("INVALID_ANALYZE_REQUEST"))
                .andExpect(jsonPath("$.correlationId").isNotEmpty());
    }

    @Test
    void unauthenticatedSmartGlassSimulationPostIsUnauthorized() throws Exception {
        mockMvc.perform(post(SMART_GLASS_SIMULATION_ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(SMART_GLASS_SIMULATION_REQUEST)
                        .with(csrf()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void authenticatedSmartGlassSimulationPostWithoutCsrfIsForbidden() throws Exception {
        mockMvc.perform(post(SMART_GLASS_SIMULATION_ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(SMART_GLASS_SIMULATION_REQUEST)
                        .with(user("test-user")))
                .andExpect(status().isForbidden());
    }

    @Test
    void authenticatedSmartGlassSimulationPostWithCsrfReachesDisabledApplicationPath()
            throws Exception {
        mockMvc.perform(post(SMART_GLASS_SIMULATION_ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(SMART_GLASS_SIMULATION_REQUEST)
                        .with(user("test-user"))
                        .with(csrf()))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode").value("SIMULATION_UNAVAILABLE"))
                .andExpect(jsonPath("$.correlationId")
                        .value("rv101-security-correlation"));
    }

    @Test
    void acquiredCsrfTokenAndSameSessionWithHttpBasicReachSmartGlassDisabledPath()
            throws Exception {
        MvcResult csrfResult = mockMvc.perform(get("/api/v1/security/csrf")
                        .with(httpBasic(TEST_USERNAME, TEST_PASSWORD)))
                .andExpect(status().isOk())
                .andReturn();

        String csrfResponse = csrfResult.getResponse().getContentAsString();
        String headerName = JsonPath.read(csrfResponse, "$.headerName");
        String token = JsonPath.read(csrfResponse, "$.token");
        MockHttpSession session = (MockHttpSession) csrfResult.getRequest().getSession(false);

        assertThat(headerName).isEqualTo("X-CSRF-TOKEN");
        assertThat(token).isNotBlank();
        assertThat(session).isNotNull();
        String sessionId = session.getId();

        MvcResult postResult = mockMvc.perform(post(SMART_GLASS_SIMULATION_ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(SMART_GLASS_SIMULATION_REQUEST)
                        .session(session)
                        .header(headerName, token)
                        .with(httpBasic(TEST_USERNAME, TEST_PASSWORD)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode").value("SIMULATION_UNAVAILABLE"))
                .andExpect(jsonPath("$.correlationId")
                        .value("rv101-security-correlation"))
                .andReturn();

        assertThat(postResult.getRequest().getSession(false)).isNotNull();
        assertThat(postResult.getRequest().getSession(false).getId()).isEqualTo(sessionId);
    }

    private static MockMultipartFile analyzeFile() {
        return new MockMultipartFile(
                "file",
                "experiment.csv",
                "text/csv",
                "data".getBytes(UTF_8));
    }
}

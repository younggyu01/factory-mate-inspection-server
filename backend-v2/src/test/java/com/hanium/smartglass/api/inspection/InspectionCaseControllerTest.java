package com.hanium.smartglass.api.inspection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.security.Principal;
import java.util.Map;
import java.util.UUID;

import com.hanium.smartglass.application.inspection.InMemoryInspectionCasePort;
import com.hanium.smartglass.application.inspection.InspectionCaseService;
import com.hanium.smartglass.application.inspection.port.out.InspectionCasePersistencePort;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class InspectionCaseControllerTest {
    private static final String ENDPOINT = "/api/v1/inspection-cases";
    private static final String KEY = "0b7c1f0e-5d1a-4c1e-9f6a-2b3c4d5e6f70";
    private static final String BODY = "{\"equipmentId\":\"CNC-MILL-01\",\"correlationId\":\"corr-1\"}";
    private static final String UUID_PATTERN = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";

    private InMemoryInspectionCasePort port;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        port = new InMemoryInspectionCasePort();
        mvc = mvc(port);
    }

    @Test
    void createReturns201WithServerIssuedCaseIdAndLocation() throws Exception {
        String json = create("alice", KEY, BODY)
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(header().doesNotExist("Idempotent-Replayed"))
                .andExpect(jsonPath("$.length()").value(6))
                .andExpect(jsonPath("$.caseId", matchesPattern(UUID_PATTERN)))
                .andExpect(jsonPath("$.equipmentId").value("CNC-MILL-01"))
                .andExpect(jsonPath("$.correlationId").value("corr-1"))
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.ownerPrincipal").doesNotExist())
                .andExpect(jsonPath("$.idempotencyKey").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        String caseId = JsonPath.read(json, "$.caseId");
        create("bob", "another-key-0123456789", BODY)
                .andExpect(header().string("Location", matchesPattern(ENDPOINT + "/" + UUID_PATTERN)));
        assertThat(port.rows()).extracting(row -> row.caseId()).contains(caseId);
    }

    @Test
    void retryAfterLostResponseReturnsSameCaseAs200Replay() throws Exception {
        String first = create("alice", KEY, BODY).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        String retry = create("alice", KEY, BODY)
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andReturn().getResponse().getContentAsString();

        assertThat(retry).isEqualTo(first);
        assertThat(port.rows()).hasSize(1);
    }

    @Test
    void sameKeyWithDifferentRequestIs409AndCreatesNothing() throws Exception {
        create("alice", KEY, BODY).andExpect(status().isCreated());

        create("alice", KEY, "{\"equipmentId\":\"CNC-MILL-02\",\"correlationId\":\"corr-2\"}")
                .andExpect(status().isConflict())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode").value("IDEMPOTENCY_KEY_CONFLICT"))
                .andExpect(jsonPath("$.correlationId").value("corr-2"));
        assertThat(port.rows()).hasSize(1);
    }

    @Test
    void sameKeyFromAnotherPrincipalCreatesAnIndependentCase() throws Exception {
        create("alice", KEY, BODY).andExpect(status().isCreated());
        create("bob", KEY, BODY).andExpect(status().isCreated());

        assertThat(port.rows()).hasSize(2);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "short-key", "key with spaces 0123", "key/with/slashes/0123", "키-0123456789abcdef"})
    void invalidIdempotencyKeyIs400(String key) throws Exception {
        create("alice", key, BODY)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_IDEMPOTENCY_KEY"));
        assertThat(port.rows()).isEmpty();
    }

    @Test
    void missingOrRepeatedIdempotencyKeyIs400() throws Exception {
        mvc.perform(post(ENDPOINT).principal(principal("alice")).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_IDEMPOTENCY_KEY"));
        mvc.perform(post(ENDPOINT).principal(principal("alice")).contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", KEY, KEY).content(BODY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_IDEMPOTENCY_KEY"));
        assertThat(port.rows()).isEmpty();
    }

    @Test
    void longestAllowedKeyIsAccepted() throws Exception {
        create("alice", "k".repeat(128), BODY).andExpect(status().isCreated());
        create("alice", "k".repeat(129), BODY).andExpect(status().isBadRequest());
    }

    @Test
    void nonJsonOrCompressedBodyIs415() throws Exception {
        mvc.perform(post(ENDPOINT).principal(principal("alice")).header("Idempotency-Key", KEY)
                        .contentType(MediaType.TEXT_PLAIN).content(BODY))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.errorCode").value("UNSUPPORTED_INSPECTION_CASE_MEDIA_TYPE"));
        mvc.perform(withKey(post(ENDPOINT), "alice", KEY).contentType(MediaType.APPLICATION_JSON)
                        .header("Content-Encoding", "gzip").content(BODY))
                .andExpect(status().isUnsupportedMediaType());
    }

    @Test
    void clientSuppliedCaseIdOrUnknownFieldIs400() throws Exception {
        create("alice", KEY, "{\"equipmentId\":\"CNC\",\"caseId\":\"" + UUID.randomUUID() + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_INSPECTION_CASE_REQUEST"));
        assertThat(port.rows()).isEmpty();
    }

    @Test
    void getReturnsStoredValuesForOwnerAnd404ForOthersOrUnknown() throws Exception {
        String created = create("alice", KEY, BODY).andReturn().getResponse().getContentAsString();
        String caseId = JsonPath.read(created, "$.caseId");

        String read = mvc.perform(get(ENDPOINT + "/" + caseId).principal(principal("alice")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(read).isEqualTo(created);

        mvc.perform(get(ENDPOINT + "/" + caseId).principal(principal("bob")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("INSPECTION_CASE_NOT_FOUND"));
        mvc.perform(get(ENDPOINT + "/" + UUID.randomUUID()).principal(principal("alice")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("INSPECTION_CASE_NOT_FOUND"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"not-a-uuid", "0B7C1F0E-5D1A-4C1E-9F6A-2B3C4D5E6F70", "0b7c1f0e5d1a4c1e9f6a2b3c4d5e6f70"})
    void malformedCaseIdIs400NotNotFound(String caseId) throws Exception {
        mvc.perform(get(ENDPOINT + "/" + caseId).principal(principal("alice")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_CASE_ID"));
    }

    @Test
    void persistenceFailureIs500WithoutInternalDetails() throws Exception {
        port.failAll();

        String body = create("alice", KEY, BODY)
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode").value("INSPECTION_CASE_PERSISTENCE_ERROR"))
                .andExpect(jsonPath("$.correlationId").value("corr-1"))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("jdbc", "mariadb", "password", "hunter2", "secret-host", "Exception", "simulated");
    }

    @Test
    void disabledPersistenceIs503AfterRequestValidation() throws Exception {
        MockMvc disabled = mvc(null);

        disabled.perform(withKey(post(ENDPOINT), "alice", KEY).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.errorCode").value("INSPECTION_CASE_UNAVAILABLE"));
        disabled.perform(get(ENDPOINT + "/" + UUID.randomUUID()).principal(principal("alice")))
                .andExpect(status().isServiceUnavailable());
        disabled.perform(withKey(post(ENDPOINT), "alice", "bad").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isBadRequest());
    }

    private ResultActions create(String principal, String key, String body) throws Exception {
        return mvc.perform(withKey(post(ENDPOINT), principal, key).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static MockHttpServletRequestBuilder withKey(MockHttpServletRequestBuilder builder, String principal, String key) {
        return builder.principal(principal(principal)).header("Idempotency-Key", key);
    }

    private static Principal principal(String name) {
        return () -> name;
    }

    private static MockMvc mvc(InspectionCasePersistencePort port) {
        var beans = new StaticListableBeanFactory(port == null ? Map.of() : Map.of("port", port));
        var service = new InspectionCaseService(beans.getBeanProvider(InspectionCasePersistencePort.class));
        return MockMvcBuilders.standaloneSetup(new InspectionCaseController(service))
                .setControllerAdvice(new InspectionCaseExceptionHandler())
                .build();
    }
}

package com.hanium.smartglass.api.integration;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;
import java.util.stream.Stream;

import com.hanium.smartglass.application.integration.PreparedPlacementService;
import com.hanium.smartglass.application.integration.PreparedPlacementException;
import com.hanium.smartglass.application.simulation.model.PlacementValidationResult;
import com.hanium.smartglass.application.simulation.model.SimulationRequest;
import com.hanium.smartglass.application.simulation.port.out.PlacementValidationPort;
import com.hanium.smartglass.application.simulation.port.out.SimulationPortException;
import com.hanium.smartglass.application.simulation.port.out.SimulationPortFailure;
import com.hanium.smartglass.config.integration.IntegrationPlacementProperties;
import com.hanium.smartglass.config.integration.IntegrationPlacementProperties.ExecutionEvidence;
import com.hanium.smartglass.integration.simulation.dto.PlacementValidationResponseDto;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class PreparedPlacementControllerTest {
    private static final String ENDPOINT = "/api/v1/integration/placement-validations";
    private PlacementValidationPort port;
    private MockMvc mvc;
    private PreparedPlacementController actualController;

    @BeforeEach
    void setUp() {
        port = mock(PlacementValidationPort.class);
        when(port.validate(any())).thenAnswer(invocation -> resultFor(invocation.getArgument(0), "matched_nominal"));
        mvc = controller(true, ExecutionEvidence.SYNTHETIC_CONTRACT_TEST_ONLY);
    }

    @ParameterizedTest
    @ValueSource(strings = {"matched_nominal", "nominal_approved"})
    void keepsTypedMatchedOrMismatchFactsAndAddsOnlyPreparedEvidenceEnvelope(String fixture) throws Exception {
        doAnswer(invocation -> resultFor(invocation.getArgument(0), fixture)).when(port).validate(any());
        mvc.perform(post(ENDPOINT).contentType(MediaType.APPLICATION_JSON).content(PreparedPlacementRequestTest.VALID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$.inputSource").value("PREPARED"))
                .andExpect(jsonPath("$.executionEvidence").value("SYNTHETIC_CONTRACT_TEST_ONLY"))
                .andExpect(jsonPath("$.result.resultSchemaVersion").value("2.0"))
                .andExpect(jsonPath("$.result.resultKind").value("PLACEMENT_STATE_VALIDATION"))
                .andExpect(jsonPath("$.result.length()").value(17))
                .andExpect(jsonPath("$.result.sceneIdentity.assetClosureSha256").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.result.validationOutcome").value(fixture.equals("matched_nominal") ? "MATCHED" : "MISMATCH"))
                .andExpect(jsonPath("$.result.checks.sceneLoaded").value("PERFORMED_OK"))
                .andExpect(jsonPath("$.result.checks.reset").value("PERFORMED_OK"))
                .andExpect(jsonPath("$.result.checks.semanticReadBack").value("PERFORMED_OK"))
                .andExpect(jsonPath("$.result.checks.collision").value("NOT_PERFORMED"))
                .andExpect(jsonPath("$.result.checks.reachability").value("NOT_PERFORMED"))
                .andExpect(jsonPath("$.result.checks.planning").value("NOT_PERFORMED"))
                .andExpect(jsonPath("$.result.checks.trajectoryExecution").value("NOT_PERFORMED"))
                .andExpect(jsonPath("$.result.runtimeProvenance.runtimeType").value("ISAAC"))
                .andExpect(jsonPath("$.result.evidenceRef").value("synthetic-evidence-only"))
                .andExpect(jsonPath("$.result.initialStateCollisionFree").doesNotExist())
                .andExpect(jsonPath("$.result.planningSucceeded").doesNotExist());
        var sent = ArgumentCaptor.forClass(SimulationRequest.class);
        verify(port).validate(sent.capture());
        verifyNoMoreInteractions(port);
        assertThat(sent.getValue().simulationRunId()).isNotNull();
        assertThat(sent.getValue().simulationRunId().version()).isEqualTo(4);
        assertThat(UUID.fromString(sent.getValue().simulationRunId().toString())).isEqualTo(sent.getValue().simulationRunId());
        assertThat(sent.getValue().correlationId()).isEqualTo("prepared-correlation");
        assertThat(sent.getValue().equipmentId()).isEqualTo("CNC-MILL-01");
        assertThat(sent.getValue().scenarioType().name()).isEqualTo("CNC_SPINDLE_INSPECTION");
        assertThat(sent.getValue().sceneVersion().name()).isEqualTo("CNC_CELL_V1");
        assertThat(sent.getValue().robotType().name()).isEqualTo("UR10E");
    }

    @Test
    void eachExplicitRequestGetsANewServerRunIdWithoutInventingAnotherCorrelation() throws Exception {
        String first = mvc.perform(post(ENDPOINT).contentType(MediaType.APPLICATION_JSON)
                        .content(PreparedPlacementRequestTest.VALID))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String second = mvc.perform(post(ENDPOINT).contentType(MediaType.APPLICATION_JSON)
                        .content(PreparedPlacementRequestTest.VALID))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String firstId = JsonPath.read(first, "$.result.simulationRunId");
        String secondId = JsonPath.read(second, "$.result.simulationRunId");
        assertThat(firstId).isNotEqualTo(secondId);
        assertThat((String) JsonPath.read(second, "$.result.correlationId")).isEqualTo("prepared-correlation");
        verify(port, times(2)).validate(any());
        verifyNoMoreInteractions(port);
    }

    @Test
    void isaacSchemaValueCannotPromoteDefaultEvidenceClassification() throws Exception {
        mvc = controller(true, ExecutionEvidence.UNADJUDICATED);
        mvc.perform(post(ENDPOINT).contentType(MediaType.APPLICATION_JSON).content(PreparedPlacementRequestTest.VALID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.executionEvidence").value("UNADJUDICATED"))
                .andExpect(jsonPath("$.result.runtimeProvenance.runtimeType").value("ISAAC"));
    }

    @Test
    void disabledCapabilityDoesNotInvokeEvenAnAvailablePort() throws Exception {
        mvc = controller(false, ExecutionEvidence.UNADJUDICATED);
        mvc.perform(post(ENDPOINT).contentType(MediaType.APPLICATION_JSON).content(PreparedPlacementRequestTest.VALID))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode").value("PLACEMENT_UNAVAILABLE"))
                .andExpect(jsonPath("$.correlationId").value("prepared-correlation"));
        verifyNoInteractions(port);
    }

    @ParameterizedTest
    @MethodSource("failures")
    void peerFailuresAreSafeTerminalAndNotRetried(SimulationPortFailure failure, Integer peerStatus,
            int expectedStatus, String code) throws Exception {
        doThrow(new SimulationPortException(failure, peerStatus,
                new RuntimeException("sensitive-peer-body credential=must-not-appear"))).when(port).validate(any());
        String body = mvc.perform(post(ENDPOINT).contentType(MediaType.APPLICATION_JSON).content(PreparedPlacementRequestTest.VALID))
                .andExpect(status().is(expectedStatus))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode").value(code))
                .andExpect(jsonPath("$.correlationId").value("prepared-correlation"))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("sensitive-peer-body", "credential=", "RuntimeException");
        if (peerStatus != null) {
            assertThat((Integer) JsonPath.read(body, "$.upstreamStatus")).isEqualTo(peerStatus);
        }
        verify(port).validate(any());
        verifyNoMoreInteractions(port);
    }

    static Stream<Arguments> failures() {
        return Stream.of(
                Arguments.of(SimulationPortFailure.UNAVAILABLE, 503, 503, "PLACEMENT_UNAVAILABLE"),
                Arguments.of(SimulationPortFailure.UNAVAILABLE, null, 503, "PLACEMENT_UNAVAILABLE"),
                Arguments.of(SimulationPortFailure.TIMEOUT, 504, 504, "PLACEMENT_TIMEOUT"),
                Arguments.of(SimulationPortFailure.TIMEOUT, null, 504, "PLACEMENT_TIMEOUT"),
                Arguments.of(SimulationPortFailure.UPSTREAM_ERROR, 401, 502, "PLACEMENT_UPSTREAM_ERROR"),
                Arguments.of(SimulationPortFailure.UPSTREAM_ERROR, 500, 502, "PLACEMENT_UPSTREAM_ERROR"),
                Arguments.of(SimulationPortFailure.INVALID_RESPONSE, null, 502, "PLACEMENT_INVALID_RESPONSE"));
    }

    @Test
    void unexpectedLocalFailureHasNoExceptionOrPathDetails() throws Exception {
        doThrow(new IllegalStateException("C:\\private\\file credential=must-not-appear")).when(port).validate(any());
        String body = mvc.perform(post(ENDPOINT).contentType(MediaType.APPLICATION_JSON).content(PreparedPlacementRequestTest.VALID))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.errorCode").value("PLACEMENT_PROCESSING_ERROR"))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("private", "credential=", "IllegalStateException");
    }

    @ParameterizedTest
    @MethodSource("com.hanium.smartglass.api.integration.PreparedPlacementRequestTest#invalidBodies")
    void rejectsInvalidRequestBeforeCallingThePort(String body) throws Exception {
        mvc.perform(post(ENDPOINT).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode").value("INVALID_PLACEMENT_REQUEST"));
        verifyNoInteractions(port);
    }

    @Test
    void rejectsAnOversizedBodyAndNonUtf8BeforeCallingThePort() throws Exception {
        mvc.perform(post(ENDPOINT).contentType(MediaType.APPLICATION_JSON).content(" ".repeat(4097)))
                .andExpect(status().isBadRequest());
        mvc.perform(post(ENDPOINT).contentType(MediaType.APPLICATION_JSON).content(new byte[] {(byte) 0xc3, 0x28}))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(port);
    }

    @Test
    void absentDeclaredLengthCannotBypassTheStreamingBodyBound() {
        var request = new MockHttpServletRequest() {
            @Override public long getContentLengthLong() { return -1; }
            @Override public int getContentLength() { return -1; }
        };
        request.setContentType(MediaType.APPLICATION_JSON_VALUE);
        request.setContent(" ".repeat(4097).getBytes(UTF_8));
        assertThatThrownBy(() -> actualController.validate(request))
                .isInstanceOf(PreparedPlacementException.class);
        verifyNoInteractions(port);
    }

    @ParameterizedTest
    @ValueSource(strings = {"text/plain", "application/json;charset=ISO-8859-1"})
    void rejectsUnsupportedContentType(String contentType) throws Exception {
        mvc.perform(post(ENDPOINT).contentType(contentType).content(PreparedPlacementRequestTest.VALID))
                .andExpect(status().isUnsupportedMediaType());
        verifyNoInteractions(port);
    }

    @Test
    void rejectsCompressedInput() throws Exception {
        mvc.perform(post(ENDPOINT).contentType(MediaType.APPLICATION_JSON).header("Content-Encoding", "gzip")
                        .content(PreparedPlacementRequestTest.VALID))
                .andExpect(status().isUnsupportedMediaType());
        verifyNoInteractions(port);
    }

    @Test
    void validControlCharactersInIdsAndPrincipalAreEscapedInAuditLogs() throws Exception {
        var logger = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(PreparedPlacementService.class);
        var events = new ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent>();
        events.start();
        logger.addAppender(events);
        try {
            String body = PreparedPlacementRequestTest.VALID.replace("prepared-correlation", "prepared\\r\\nFORGED\\u0085FORGED\\u007f")
                    .replace("CNC-MILL-01", "CNC\\u2028FORGED");
            mvc.perform(post(ENDPOINT).contentType(MediaType.APPLICATION_JSON).content(body)
                            .principal(() -> "synthetic-user\nFORGED\u009b"))
                    .andExpect(status().isOk());
            assertThat(events.list).hasSize(1);
            assertThat(events.list.getFirst().getFormattedMessage())
                    .doesNotContain("\r", "\n", "\u0085", "\u007f", "\u009b", "\u2028", "\u2029")
                    .contains("\\r\\n", "\\nFORGED", "\\u0085", "\\u007f", "\\u009b", "\\u2028",
                            "timestamp", "simulationRunId", "principal");
        } finally {
            logger.detachAppender(events);
            events.stop();
        }
    }

    private MockMvc controller(boolean enabled, ExecutionEvidence evidence) {
        var factory = new StaticListableBeanFactory();
        factory.addBean("placementPort", port);
        var properties = new IntegrationPlacementProperties(enabled, URI.create("http://127.0.0.1:8900"),
                "synthetic-test-only", Duration.ofSeconds(5), Duration.ofSeconds(35), evidence);
        var service = new PreparedPlacementService(factory.getBeanProvider(PlacementValidationPort.class), properties);
        actualController = new PreparedPlacementController(service, properties);
        return MockMvcBuilders.standaloneSetup(actualController)
                .setControllerAdvice(new PreparedPlacementExceptionHandler()).build();
    }

    private static PlacementValidationResult resultFor(SimulationRequest request, String fixture) throws Exception {
        String raw = Files.readString(Path.of("..", "contracts", "placement-v2", "cases", fixture + ".json"), UTF_8);
        var mapper = tools.jackson.databind.json.JsonMapper.builder().build();
        var node = (tools.jackson.databind.node.ObjectNode) mapper.readTree(raw);
        node.put("simulationRunId", request.simulationRunId().toString());
        node.put("correlationId", request.correlationId());
        return PlacementValidationResponseDto.decode(mapper.writeValueAsBytes(node)).result();
    }
}

package com.hanium.smartglass.integration.simulation.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.net.ConnectException;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.stream.Stream;

import com.hanium.smartglass.application.simulation.model.InspectionTarget;
import com.hanium.smartglass.application.simulation.model.SceneCondition;
import com.hanium.smartglass.application.simulation.model.SimulationExecutionStatus;
import com.hanium.smartglass.application.simulation.model.SimulationFailureCode;
import com.hanium.smartglass.application.simulation.model.SimulationRequest;
import com.hanium.smartglass.application.simulation.model.SimulationResult;
import com.hanium.smartglass.application.simulation.model.SimulationResultStatus;
import com.hanium.smartglass.application.simulation.model.SimulationRobotType;
import com.hanium.smartglass.application.simulation.model.SimulationScenarioType;
import com.hanium.smartglass.application.simulation.model.SimulationSceneVersion;
import com.hanium.smartglass.application.simulation.port.out.SimulationPort;
import com.hanium.smartglass.application.simulation.port.out.SimulationPortException;
import com.hanium.smartglass.application.simulation.port.out.SimulationPortFailure;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

class SimulationRestClientTest {

    private static final String BASE_URL = "http://simulation.test";
    private static final String SIMULATION_RUNS_URL = BASE_URL + "/internal/v1/simulation-runs";
    private static final String TEST_TOKEN = "slice-2a-test-token";
    private static final UUID SIMULATION_RUN_ID = UUID.fromString("5c7839cb-95f2-40eb-a8b1-c1c124229d86");
    private static final String CORRELATION_ID = "correlation-42";
    private static final String EQUIPMENT_ID = "CNC-MILL-01";

    private MockRestServiceServer server;
    private SimulationRestClient restClient;
    private SimulationPort port;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE_URL);
        server = MockRestServiceServer.bindTo(builder).build();
        restClient = new SimulationRestClient(builder.build(), TEST_TOKEN);
        port = restClient;
    }

    @Test
    void simulatePostsExactJsonContractOnceWithBearerTokenAndMapsSuccessfulResponse() {
        server.expect(once(), requestTo(SIMULATION_RUNS_URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(header("Authorization", "Bearer " + TEST_TOKEN))
                .andExpect(content().json(expectedRequestJson(), JsonCompareMode.STRICT))
                .andExpect(request -> {
                    String body = ((MockClientHttpRequest) request)
                            .getBodyAsString(StandardCharsets.UTF_8);
                    assertThat(body).doesNotContain(
                            "\"sourceInferenceId\"",
                            "\"workerQuestion\"",
                            "\"capturedAt\"",
                            "\"pose\"",
                            "\"x\"",
                            "\"y\"",
                            "\"z\"",
                            "\"quaternion\"",
                            "\"script\"",
                            "\"python\"",
                            "\"Python\"",
                            "\"rawCommand\"");
                })
                .andRespond(withSuccess(completedResponse(), MediaType.APPLICATION_JSON));

        SimulationResult result = port.simulate(request());

        assertThat(result.simulationRunId()).isEqualTo(SIMULATION_RUN_ID);
        assertThat(result.correlationId()).isEqualTo(CORRELATION_ID);
        assertThat(result.scenarioType()).isEqualTo(SimulationScenarioType.CNC_SPINDLE_INSPECTION);
        assertThat(result.sceneVersion()).isEqualTo(SimulationSceneVersion.CNC_CELL_V1);
        assertThat(result.robotType()).isEqualTo(SimulationRobotType.UR10E);
        assertThat(result.inspectionTarget()).isEqualTo(InspectionTarget.SPINDLE_AREA);
        assertThat(result.status()).isEqualTo(SimulationResultStatus.COMPLETED);
        assertThat(result.initialStateCollisionFree()).isTrue();
        assertThat(result.targetStateCollisionFree()).isTrue();
        assertThat(result.planningSucceeded()).isTrue();
        assertThat(result.executionStatus()).isEqualTo(SimulationExecutionStatus.COMPLETED);
        assertThat(result.targetReached()).isTrue();
        assertThat(result.trajectoryDurationSeconds()).isEqualTo(12.5);
        assertThat(result.failureCode()).isNull();
        server.verify();
    }

    @Test
    void simulateReturnsPlanningFailedAsBusinessNegativeResult() {
        expectJsonResponse(planningFailedResponse());

        SimulationResult result = port.simulate(request());

        assertThat(result.status()).isEqualTo(SimulationResultStatus.COMPLETED);
        assertThat(result.initialStateCollisionFree()).isTrue();
        assertThat(result.targetStateCollisionFree()).isTrue();
        assertThat(result.planningSucceeded()).isFalse();
        assertThat(result.executionStatus()).isEqualTo(SimulationExecutionStatus.NOT_ATTEMPTED);
        assertThat(result.targetReached()).isFalse();
        assertThat(result.trajectoryDurationSeconds()).isNull();
        assertThat(result.failureCode()).isEqualTo(SimulationFailureCode.PLANNING_FAILED);
        server.verify();
    }

    @ParameterizedTest(name = "rejects mismatched {0}")
    @MethodSource("identityMismatchResponses")
    void simulateRejectsEachIdentityMismatch(String fieldName, String responseBody) {
        expectJsonResponse(responseBody);

        assertThatThrownBy(() -> port.simulate(request()))
                .isExactlyInstanceOf(SimulationPortException.class)
                .isInstanceOfSatisfying(SimulationPortException.class, exception -> {
                    assertThat(exception.failure())
                            .isEqualTo(SimulationPortFailure.INVALID_RESPONSE);
                    assertThat(exception.getCause())
                            .hasMessageContaining(fieldName)
                            .hasMessageContaining("identity does not match request");
                });
        server.verify();
    }

    @ParameterizedTest(name = "rejects malformed HTTP 200: {0}")
    @MethodSource("invalidSuccessfulResponses")
    void simulateMapsEveryMalformedHttp200ToInvalidResponse(String caseName, String responseBody) {
        expectJsonResponse(responseBody);

        assertThatThrownBy(() -> port.simulate(request()))
                .as(caseName)
                .isExactlyInstanceOf(SimulationPortException.class)
                .isInstanceOfSatisfying(SimulationPortException.class, exception ->
                        assertThat(exception.failure())
                                .isEqualTo(SimulationPortFailure.INVALID_RESPONSE))
                .isNotInstanceOf(IllegalArgumentException.class);
        server.verify();
    }

    @ParameterizedTest(name = "preserves upstream HTTP {0}")
    @ValueSource(ints = {302, 503, 504, 429, 500})
    void simulatePreservesEveryNon2xxStatusWithoutRetryOrRawBody(int upstreamStatus) {
        String rawUpstreamBody = "raw-adapter-traceback-must-not-leak";
        server.expect(once(), requestTo(SIMULATION_RUNS_URL))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withStatus(HttpStatusCode.valueOf(upstreamStatus))
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(rawUpstreamBody));

        assertThatThrownBy(() -> port.simulate(request()))
                .isExactlyInstanceOf(SimulationPortException.class)
                .isInstanceOfSatisfying(SimulationPortException.class, exception -> {
                    SimulationPortFailure expectedFailure = switch (upstreamStatus) {
                        case 503 -> SimulationPortFailure.UNAVAILABLE;
                        case 504 -> SimulationPortFailure.TIMEOUT;
                        default -> SimulationPortFailure.UPSTREAM_ERROR;
                    };
                    assertThat(exception.failure()).isEqualTo(expectedFailure);
                    assertThat(exception.upstreamStatus()).isEqualTo(upstreamStatus);
                    assertThat(exception.getMessage())
                            .doesNotContain(rawUpstreamBody)
                            .doesNotContain(TEST_TOKEN);
                    assertThat(exception.getCause()).isNull();
                });
        server.verify();
    }

    @Test
    void simulateClassifiesHttpConnectTimeoutAsConnectivityBeforeGeneralTimeout() {
        expectTransportFailure(new HttpConnectTimeoutException("synthetic connect timeout"));

        assertThatThrownBy(() -> port.simulate(request()))
                .isExactlyInstanceOf(SimulationPortException.class)
                .isInstanceOfSatisfying(SimulationPortException.class, exception ->
                        assertThat(exception.failure())
                                .isEqualTo(SimulationPortFailure.UNAVAILABLE))
                .hasMessageNotContaining(TEST_TOKEN);
        server.verify();
    }

    @Test
    void simulateClassifiesHttpTimeoutAsResponseTimeout() {
        expectTransportFailure(new HttpTimeoutException("synthetic response timeout"));

        assertThatThrownBy(() -> port.simulate(request()))
                .isExactlyInstanceOf(SimulationPortException.class)
                .isInstanceOfSatisfying(SimulationPortException.class, exception ->
                        assertThat(exception.failure())
                                .isEqualTo(SimulationPortFailure.TIMEOUT))
                .hasMessageNotContaining(TEST_TOKEN);
        server.verify();
    }

    @Test
    void simulateClassifiesConnectionRefusedAsConnectivity() {
        expectTransportFailure(new ConnectException("synthetic connection refused"));

        assertThatThrownBy(() -> port.simulate(request()))
                .isExactlyInstanceOf(SimulationPortException.class)
                .isInstanceOfSatisfying(SimulationPortException.class, exception ->
                        assertThat(exception.failure())
                                .isEqualTo(SimulationPortFailure.UNAVAILABLE))
                .hasMessageNotContaining(TEST_TOKEN);
        server.verify();
    }

    @Test
    void classifierFindsNestedConnectTimeoutBeforeNestedGeneralTimeout() {
        IOException nested = new IOException(
                "outer transport wrapper",
                new HttpConnectTimeoutException("nested connect timeout"));
        ResourceAccessException resourceAccessException =
                new ResourceAccessException("request failed", nested);

        SimulationPortException classified =
                SimulationRestClient.classifyTransportException(resourceAccessException);

        assertThat(classified.failure()).isEqualTo(SimulationPortFailure.UNAVAILABLE);
    }

    @Test
    void classifierFindsNestedResponseTimeout() {
        IOException nested = new IOException(
                "outer transport wrapper",
                new HttpTimeoutException("nested response timeout"));
        ResourceAccessException resourceAccessException =
                new ResourceAccessException("request failed", nested);

        SimulationPortException classified =
                SimulationRestClient.classifyTransportException(resourceAccessException);

        assertThat(classified.failure()).isEqualTo(SimulationPortFailure.TIMEOUT);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\t"})
    void constructorRejectsMissingOrBlankServiceToken(String token) {
        RestClient client = RestClient.builder().baseUrl(BASE_URL).build();

        assertThatThrownBy(() -> new SimulationRestClient(client, token))
                .isExactlyInstanceOf(IllegalArgumentException.class)
                .hasMessage("serviceToken must not be blank");
    }

    private void expectJsonResponse(String responseBody) {
        server.expect(once(), requestTo(SIMULATION_RUNS_URL))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess(responseBody, MediaType.APPLICATION_JSON));
    }

    private void expectTransportFailure(IOException exception) {
        server.expect(once(), requestTo(SIMULATION_RUNS_URL))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withException(exception));
    }

    private static SimulationRequest request() {
        return new SimulationRequest(
                SIMULATION_RUN_ID,
                CORRELATION_ID,
                EQUIPMENT_ID,
                SimulationScenarioType.CNC_SPINDLE_INSPECTION,
                SimulationSceneVersion.CNC_CELL_V1,
                SimulationRobotType.UR10E,
                InspectionTarget.SPINDLE_AREA,
                SceneCondition.NOMINAL);
    }

    private static String expectedRequestJson() {
        return """
                {
                  "simulationRunId": "5c7839cb-95f2-40eb-a8b1-c1c124229d86",
                  "correlationId": "correlation-42",
                  "equipmentId": "CNC-MILL-01",
                  "scenarioType": "CNC_SPINDLE_INSPECTION",
                  "sceneVersion": "CNC_CELL_V1",
                  "robotType": "UR10E",
                  "inspectionTarget": "SPINDLE_AREA",
                  "sceneCondition": "NOMINAL"
                }
                """;
    }

    private static String completedResponse() {
        return """
                {
                  "simulationRunId": "5c7839cb-95f2-40eb-a8b1-c1c124229d86",
                  "correlationId": "correlation-42",
                  "scenarioType": "CNC_SPINDLE_INSPECTION",
                  "sceneVersion": "CNC_CELL_V1",
                  "robotType": "UR10E",
                  "inspectionTarget": "SPINDLE_AREA",
                  "status": "COMPLETED",
                  "initialStateCollisionFree": true,
                  "targetStateCollisionFree": true,
                  "planningSucceeded": true,
                  "executionStatus": "COMPLETED",
                  "targetReached": true,
                  "trajectoryDurationSeconds": 12.5,
                  "failureCode": null
                }
                """;
    }

    private static String planningFailedResponse() {
        return completedResponse()
                .replace("\"planningSucceeded\": true", "\"planningSucceeded\": false")
                .replace("\"executionStatus\": \"COMPLETED\"", "\"executionStatus\": \"NOT_ATTEMPTED\"")
                .replace("\"targetReached\": true", "\"targetReached\": false")
                .replace("\"trajectoryDurationSeconds\": 12.5", "\"trajectoryDurationSeconds\": null")
                .replace("\"failureCode\": null", "\"failureCode\": \"PLANNING_FAILED\"");
    }

    private static Stream<Arguments> identityMismatchResponses() {
        return Stream.of(
                Arguments.of("simulationRunId", completedResponse().replace(
                        SIMULATION_RUN_ID.toString(), "8861a7fb-d50c-4c19-b6e7-086e67c91925")),
                Arguments.of("correlationId", completedResponse().replace(
                        CORRELATION_ID, "different-correlation")),
                Arguments.of("scenarioType", completedResponse().replace(
                        "CNC_SPINDLE_INSPECTION", "CNC_SPINDLE_INSPECTION_V2")),
                Arguments.of("sceneVersion", completedResponse().replace(
                        "CNC_CELL_V1", "CNC_CELL_V2")),
                Arguments.of("robotType", completedResponse().replace(
                        "UR10E", "UR5")),
                Arguments.of("inspectionTarget", completedResponse().replace(
                        "SPINDLE_AREA", "TOOL_AREA")));
    }

    private static Stream<Arguments> invalidSuccessfulResponses() {
        return Stream.of(
                Arguments.of("empty body", ""),
                Arguments.of("malformed JSON", "{"),
                Arguments.of("unknown enum", completedResponse().replace(
                        "\"executionStatus\": \"COMPLETED\"", "\"executionStatus\": \"RUNNING\"")),
                Arguments.of("invalid UUID", completedResponse().replace(
                        SIMULATION_RUN_ID.toString(), "not-a-uuid")),
                Arguments.of("missing required field", completedResponse().replace(
                        "  \"planningSucceeded\": true,\n", "")),
                Arguments.of("truth-table violation", completedResponse().replace(
                        "\"targetReached\": true", "\"targetReached\": false")),
                Arguments.of("invalid duration", completedResponse().replace(
                        "\"trajectoryDurationSeconds\": 12.5", "\"trajectoryDurationSeconds\": -1.0")));
    }
}

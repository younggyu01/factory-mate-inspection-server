package com.hanium.smartglass.api.simulation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;
import java.util.stream.Stream;

import com.hanium.smartglass.application.simulation.SimulationApplicationException;
import com.hanium.smartglass.application.simulation.SimulationErrorCode;
import com.hanium.smartglass.application.simulation.model.InspectionIntent;
import com.hanium.smartglass.application.simulation.model.InspectionTarget;
import com.hanium.smartglass.application.simulation.model.PhysicalObservation;
import com.hanium.smartglass.application.simulation.model.PhysicalObservationSourceType;
import com.hanium.smartglass.application.simulation.model.RunSpindleInspectionSimulationCommand;
import com.hanium.smartglass.application.simulation.model.SceneCondition;
import com.hanium.smartglass.application.simulation.model.SimulationExecutionStatus;
import com.hanium.smartglass.application.simulation.model.SimulationFailureCode;
import com.hanium.smartglass.application.simulation.model.SimulationResult;
import com.hanium.smartglass.application.simulation.model.SimulationResultStatus;
import com.hanium.smartglass.application.simulation.model.SimulationRobotType;
import com.hanium.smartglass.application.simulation.model.SimulationScenarioType;
import com.hanium.smartglass.application.simulation.model.SimulationSceneVersion;
import com.hanium.smartglass.application.simulation.port.in.RunSpindleInspectionSimulationUseCase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class SmartGlassSpindleInspectionSimulationControllerTest {

    private static final String ENDPOINT =
            "/api/v1/smart-glass/spindle-inspection-simulations";
    private static final String CORRELATION_ID = "rv101-correlation-42";
    private static final UUID SIMULATION_RUN_ID =
            UUID.fromString("807c5b65-4653-43c0-8c57-85bb15cec64c");
    private static final String VALID_REQUEST = """
            {
              "correlationId": "rv101-correlation-42",
              "equipmentId": "CNC-MILL-01",
              "intent": "INSPECT",
              "inspectionTarget": "SPINDLE_AREA",
              "sceneCondition": "NOMINAL",
              "workerQuestion": "Inspect the spindle area",
              "capturedAt": "2026-09-05T08:30:00Z"
            }
            """;

    private RunSpindleInspectionSimulationUseCase simulationUseCase;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        simulationUseCase = mock(RunSpindleInspectionSimulationUseCase.class);
        when(simulationUseCase.run(any(RunSpindleInspectionSimulationCommand.class)))
                .thenReturn(successfulResult());
        mockMvc = MockMvcBuilders
                .standaloneSetup(new SmartGlassSpindleInspectionSimulationController(
                        simulationUseCase))
                .setControllerAdvice(new SimulationExceptionHandler())
                .build();
    }

    @Test
    void validRv101RequestMapsExactCommandAndReturnsExactPublicResponse() throws Exception {
        mockMvc.perform(post(ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_REQUEST))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(content().json("""
                        {
                          "simulationRunId": "807c5b65-4653-43c0-8c57-85bb15cec64c",
                          "correlationId": "rv101-correlation-42",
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
                          "trajectoryDurationSeconds": 1.25,
                          "failureCode": null
                        }
                        """, JsonCompareMode.STRICT));

        ArgumentCaptor<RunSpindleInspectionSimulationCommand> commandCaptor =
                ArgumentCaptor.forClass(RunSpindleInspectionSimulationCommand.class);
        verify(simulationUseCase).run(commandCaptor.capture());

        RunSpindleInspectionSimulationCommand command = commandCaptor.getValue();
        PhysicalObservation observation = command.observation();
        assertThat(command.sourceInferenceId()).isNull();
        assertThat(observation.correlationId()).isEqualTo(CORRELATION_ID);
        assertThat(observation.equipmentId()).isEqualTo("CNC-MILL-01");
        assertThat(observation.sourceType()).isEqualTo(PhysicalObservationSourceType.ROKID_RV101);
        assertThat(observation.intent()).isEqualTo(InspectionIntent.INSPECT);
        assertThat(observation.inspectionTarget()).isEqualTo(InspectionTarget.SPINDLE_AREA);
        assertThat(observation.sceneCondition()).isEqualTo(SceneCondition.NOMINAL);
        assertThat(observation.workerQuestion()).isEqualTo("Inspect the spindle area");
        assertThat(observation.capturedAt())
                .isEqualTo(Instant.parse("2026-09-05T08:30:00Z"));
    }

    @ParameterizedTest(name = "public v1 allows sceneCondition {0}")
    @ValueSource(strings = {"NOMINAL", "KNOWN_OBSTACLE_PRESENT"})
    void publicV1SceneConditionAllowlistAcceptsBothFrozenValues(String sceneCondition)
            throws Exception {
        mockMvc.perform(post(ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_REQUEST.replace("NOMINAL", sceneCondition)))
                .andExpect(status().isOk());

        verify(simulationUseCase).run(any(RunSpindleInspectionSimulationCommand.class));
    }

    @Test
    void preservesBoundedTextWithoutTrimmingOrNormalization() throws Exception {
        String requestBody = VALID_REQUEST
                .replace("rv101-correlation-42", "  rv101-correlation-42  ")
                .replace("CNC-MILL-01", "  CNC-MILL-01  ")
                .replace("Inspect the spindle area", "  Inspect the spindle area  ");

        mockMvc.perform(post(ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody))
                .andExpect(status().isOk());

        ArgumentCaptor<RunSpindleInspectionSimulationCommand> commandCaptor =
                ArgumentCaptor.forClass(RunSpindleInspectionSimulationCommand.class);
        verify(simulationUseCase).run(commandCaptor.capture());
        PhysicalObservation observation = commandCaptor.getValue().observation();
        assertThat(observation.correlationId()).isEqualTo("  rv101-correlation-42  ");
        assertThat(observation.equipmentId()).isEqualTo("  CNC-MILL-01  ");
        assertThat(observation.workerQuestion())
                .isEqualTo("  Inspect the spindle area  ");
    }

    @Test
    void mapsInitialStateCollisionBusinessNegativeResultWithoutInventingTargetState()
            throws Exception {
        when(simulationUseCase.run(any(RunSpindleInspectionSimulationCommand.class)))
                .thenReturn(initialStateCollisionResult());

        mockMvc.perform(post(ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_REQUEST))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(content().json("""
                        {
                          "simulationRunId": "807c5b65-4653-43c0-8c57-85bb15cec64c",
                          "correlationId": "rv101-correlation-42",
                          "scenarioType": "CNC_SPINDLE_INSPECTION",
                          "sceneVersion": "CNC_CELL_V1",
                          "robotType": "UR10E",
                          "inspectionTarget": "SPINDLE_AREA",
                          "status": "COMPLETED",
                          "initialStateCollisionFree": false,
                          "targetStateCollisionFree": null,
                          "planningSucceeded": false,
                          "executionStatus": "NOT_ATTEMPTED",
                          "targetReached": false,
                          "trajectoryDurationSeconds": null,
                          "failureCode": "INITIAL_STATE_COLLISION"
                        }
                        """, JsonCompareMode.STRICT));
    }

    @ParameterizedTest(name = "client cannot supply control field {0}")
    @MethodSource("forbiddenControlFields")
    void rejectsClientSuppliedControlFields(String fieldName, String jsonValue) throws Exception {
        mockMvc.perform(post(ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(withExtraField(fieldName, jsonValue)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode").value("INVALID_SIMULATION_REQUEST"))
                .andExpect(jsonPath("$.correlationId").doesNotExist());

        verifyNoInteractions(simulationUseCase);
    }

    @Test
    void rejectsUnknownFieldLocally() throws Exception {
        mockMvc.perform(post(ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(withExtraField("unexpectedField", "\"unexpected\"")))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode").value("INVALID_SIMULATION_REQUEST"));

        verifyNoInteractions(simulationUseCase);
    }

    @ParameterizedTest(name = "invalid required request: {0}")
    @MethodSource("invalidRequiredRequests")
    void rejectsMissingOrBlankRequiredValues(String caseName, String requestBody) throws Exception {
        mockMvc.perform(post(ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode").value("INVALID_SIMULATION_REQUEST"));

        verifyNoInteractions(simulationUseCase);
    }

    @ParameterizedTest(name = "outside public v1 enum allowlist: {0}")
    @MethodSource("valuesOutsidePublicV1EnumAllowlist")
    void publicV1EnumAllowlistRejectsEveryValueOutsideFrozenContract(
            String caseName,
            String requestBody
    ) throws Exception {
        mockMvc.perform(post(ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode").value("INVALID_SIMULATION_REQUEST"));

        verifyNoInteractions(simulationUseCase);
    }

    @ParameterizedTest(name = "oversized public text field: {0}")
    @MethodSource("oversizedTextRequests")
    void rejectsTextFieldsAbovePublicBounds(String caseName, String requestBody)
            throws Exception {
        mockMvc.perform(post(ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode").value("INVALID_SIMULATION_REQUEST"));

        verifyNoInteractions(simulationUseCase);
    }

    @Test
    void rejectsInvalidCapturedAt() throws Exception {
        mockMvc.perform(post(ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_REQUEST.replace(
                                "2026-09-05T08:30:00Z",
                                "not-an-instant")))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode").value("INVALID_SIMULATION_REQUEST"));

        verifyNoInteractions(simulationUseCase);
    }

    @ParameterizedTest(name = "invalid scalar type: {0}")
    @MethodSource("invalidScalarTypeRequests")
    void rejectsNonContractScalarTypes(String caseName, String requestBody) throws Exception {
        mockMvc.perform(post(ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode").value("INVALID_SIMULATION_REQUEST"));

        verifyNoInteractions(simulationUseCase);
    }

    @Test
    void rejectsMalformedJsonWithSanitizedProblemDetail() throws Exception {
        mockMvc.perform(post(ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"correlationId\":\"raw-secret\""))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode").value("INVALID_SIMULATION_REQUEST"))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("raw-secret"))));

        verifyNoInteractions(simulationUseCase);
    }

    @ParameterizedTest(name = "public application error {0} maps to HTTP {1}")
    @MethodSource("publicApplicationErrors")
    void mapsApplicationErrorsToSanitizedProblemDetails(
            SimulationErrorCode errorCode,
            int expectedStatus,
            Integer upstreamStatus
    ) throws Exception {
        when(simulationUseCase.run(any(RunSpindleInspectionSimulationCommand.class)))
                .thenThrow(new SimulationApplicationException(
                        errorCode,
                        CORRELATION_ID,
                        upstreamStatus,
                        new IllegalStateException("internal-url service-token stack-trace")));

        var result = mockMvc.perform(post(ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_REQUEST))
                .andExpect(status().is(expectedStatus))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode").value(errorCode.name()))
                .andExpect(jsonPath("$.correlationId").value(CORRELATION_ID))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("service-token"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("stack-trace"))));

        if (upstreamStatus == null) {
            result.andExpect(jsonPath("$.upstreamStatus").doesNotExist());
        } else {
            result.andExpect(jsonPath("$.upstreamStatus").value(upstreamStatus));
        }
    }

    @Test
    void unexpectedRuntimeFailureReturnsSanitizedProcessingError() throws Exception {
        when(simulationUseCase.run(any(RunSpindleInspectionSimulationCommand.class)))
                .thenThrow(new IllegalStateException(
                        "C:\\private\\scene.usd internal-url secret JavaClassName"));

        mockMvc.perform(post(ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_REQUEST))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode").value("SIMULATION_PROCESSING_ERROR"))
                .andExpect(jsonPath("$.correlationId").value(CORRELATION_ID))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("scene.usd"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("JavaClassName"))));
    }

    private static Stream<Arguments> forbiddenControlFields() {
        return Stream.of(
                Arguments.of("sourceType", "\"ROKID_RV101\""),
                Arguments.of("sourceInferenceId", "\"ed8da280-80e7-46ee-8292-3b84486995fc\""),
                Arguments.of("simulationRunId", "\"807c5b65-4653-43c0-8c57-85bb15cec64c\""),
                Arguments.of("scenarioType", "\"CNC_SPINDLE_INSPECTION\""),
                Arguments.of("sceneVersion", "\"CNC_CELL_V1\""),
                Arguments.of("robotType", "\"UR10E\""),
                Arguments.of("pose", "{\"x\":1,\"y\":2,\"z\":3}"));
    }

    private static Stream<Arguments> invalidRequiredRequests() {
        return Stream.of(
                Arguments.of("missing correlationId", VALID_REQUEST.replace(
                        "  \"correlationId\": \"rv101-correlation-42\",\n", "")),
                Arguments.of("blank correlationId", VALID_REQUEST.replace(
                        "\"rv101-correlation-42\"", "\"   \"")),
                Arguments.of("missing equipmentId", VALID_REQUEST.replace(
                        "  \"equipmentId\": \"CNC-MILL-01\",\n", "")),
                Arguments.of("blank equipmentId", VALID_REQUEST.replace(
                        "\"CNC-MILL-01\"", "\"\t\"")),
                Arguments.of("missing intent", VALID_REQUEST.replace(
                        "  \"intent\": \"INSPECT\",\n", "")),
                Arguments.of("missing inspectionTarget", VALID_REQUEST.replace(
                        "  \"inspectionTarget\": \"SPINDLE_AREA\",\n", "")),
                Arguments.of("missing sceneCondition", VALID_REQUEST.replace(
                        "  \"sceneCondition\": \"NOMINAL\",\n", "")));
    }

    private static Stream<Arguments> valuesOutsidePublicV1EnumAllowlist() {
        return Stream.of(
                Arguments.of("intent", VALID_REQUEST.replace("\"INSPECT\"", "\"OBSERVE\"")),
                Arguments.of("case-sensitive intent", VALID_REQUEST.replace(
                        "\"INSPECT\"", "\"inspect\"")),
                Arguments.of("inspectionTarget", VALID_REQUEST.replace(
                        "\"SPINDLE_AREA\"", "\"TOOL_AREA\"")),
                Arguments.of("case-sensitive inspectionTarget", VALID_REQUEST.replace(
                        "\"SPINDLE_AREA\"", "\"spindle_area\"")),
                Arguments.of("sceneCondition", VALID_REQUEST.replace(
                        "\"NOMINAL\"", "\"COLLISION_FREE\"")),
                Arguments.of("case-sensitive sceneCondition", VALID_REQUEST.replace(
                        "\"NOMINAL\"", "\"nominal\"")));
    }

    private static Stream<Arguments> oversizedTextRequests() {
        return Stream.of(
                Arguments.of("correlationId > 128", VALID_REQUEST.replace(
                        "rv101-correlation-42", "c".repeat(129))),
                Arguments.of("equipmentId > 128", VALID_REQUEST.replace(
                        "CNC-MILL-01", "e".repeat(129))),
                Arguments.of("workerQuestion > 1000", VALID_REQUEST.replace(
                        "Inspect the spindle area", "q".repeat(1001))));
    }

    private static Stream<Arguments> publicApplicationErrors() {
        return Stream.of(
                Arguments.of(SimulationErrorCode.SIMULATION_UPSTREAM_ERROR, 502, 429),
                Arguments.of(SimulationErrorCode.SIMULATION_INVALID_RESPONSE, 502, null),
                Arguments.of(SimulationErrorCode.SIMULATION_UNAVAILABLE, 503, null),
                Arguments.of(SimulationErrorCode.SIMULATION_TIMEOUT, 504, null),
                Arguments.of(SimulationErrorCode.SIMULATION_PROCESSING_ERROR, 500, null));
    }

    private static Stream<Arguments> invalidScalarTypeRequests() {
        return Stream.of(
                Arguments.of("numeric correlationId", VALID_REQUEST.replace(
                        "\"rv101-correlation-42\"", "42")),
                Arguments.of("numeric workerQuestion", VALID_REQUEST.replace(
                        "\"Inspect the spindle area\"", "42")),
                Arguments.of("numeric capturedAt", VALID_REQUEST.replace(
                        "\"2026-09-05T08:30:00Z\"", "1788597000")),
                Arguments.of("numeric intent", VALID_REQUEST.replace(
                        "\"INSPECT\"", "0")),
                Arguments.of("numeric inspectionTarget", VALID_REQUEST.replace(
                        "\"SPINDLE_AREA\"", "0")),
                Arguments.of("numeric sceneCondition", VALID_REQUEST.replace(
                        "\"NOMINAL\"", "0")));
    }

    private static String withExtraField(String fieldName, String jsonValue) {
        int closingBrace = VALID_REQUEST.lastIndexOf('}');
        return VALID_REQUEST.substring(0, closingBrace)
                + ",\n  \"" + fieldName + "\": " + jsonValue + "\n} ";
    }

    private static SimulationResult successfulResult() {
        return new SimulationResult(
                SIMULATION_RUN_ID,
                CORRELATION_ID,
                SimulationScenarioType.CNC_SPINDLE_INSPECTION,
                SimulationSceneVersion.CNC_CELL_V1,
                SimulationRobotType.UR10E,
                InspectionTarget.SPINDLE_AREA,
                SimulationResultStatus.COMPLETED,
                true,
                true,
                true,
                SimulationExecutionStatus.COMPLETED,
                true,
                1.25,
                null);
    }

    private static SimulationResult initialStateCollisionResult() {
        return new SimulationResult(
                SIMULATION_RUN_ID,
                CORRELATION_ID,
                SimulationScenarioType.CNC_SPINDLE_INSPECTION,
                SimulationSceneVersion.CNC_CELL_V1,
                SimulationRobotType.UR10E,
                InspectionTarget.SPINDLE_AREA,
                SimulationResultStatus.COMPLETED,
                false,
                null,
                false,
                SimulationExecutionStatus.NOT_ATTEMPTED,
                false,
                null,
                SimulationFailureCode.INITIAL_STATE_COLLISION);
    }
}

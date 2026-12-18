package com.hanium.smartglass.integration.simulation.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.util.UUID;

import com.hanium.smartglass.BackendV2Application;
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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@EnabledIfEnvironmentVariable(
        named = "RUN_SIMULATION_ADAPTER_LIVE_TESTS",
        matches = "(?i)true")
@SpringBootTest(
        classes = BackendV2Application.class,
        webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@Timeout(10)
class SimulationRestClientLiveTest {

    @Autowired
    private SimulationPort simulationPort;

    @Test
    void caseASuccessPreservesFrozenContract() {
        SimulationRequest request = request(
                "3c000000-0000-4000-8000-00000000000a",
                "slice-3c-correlation-a",
                SceneCondition.NOMINAL);

        SimulationResult result = simulationPort.simulate(request);

        assertIdentity(result, request);
        assertThat(result.status()).isEqualTo(SimulationResultStatus.COMPLETED);
        assertThat(result.initialStateCollisionFree()).isTrue();
        assertThat(result.targetStateCollisionFree()).isTrue();
        assertThat(result.planningSucceeded()).isTrue();
        assertThat(result.executionStatus()).isEqualTo(SimulationExecutionStatus.COMPLETED);
        assertThat(result.targetReached()).isTrue();
        assertThat(result.trajectoryDurationSeconds()).isEqualTo(1.25);
        assertThat(result.failureCode()).isNull();
    }

    @Test
    void caseBInitialCollisionPreservesNullableBoolean() {
        SimulationRequest request = request(
                "3c000000-0000-4000-8000-00000000000b",
                "slice-3c-correlation-b",
                SceneCondition.KNOWN_OBSTACLE_PRESENT);

        SimulationResult result = simulationPort.simulate(request);

        assertIdentity(result, request);
        assertThat(result.status()).isEqualTo(SimulationResultStatus.COMPLETED);
        assertThat(result.initialStateCollisionFree()).isFalse();
        assertThat(result.targetStateCollisionFree()).isNull();
        assertThat(result.planningSucceeded()).isFalse();
        assertThat(result.executionStatus()).isEqualTo(SimulationExecutionStatus.NOT_ATTEMPTED);
        assertThat(result.targetReached()).isFalse();
        assertThat(result.trajectoryDurationSeconds()).isNull();
        assertThat(result.failureCode()).isEqualTo(SimulationFailureCode.INITIAL_STATE_COLLISION);
    }

    @Test
    void caseCWrongServiceTokenReturnsSanitized401() {
        assertHttpFailure(
                request(
                        "3c000000-0000-4000-8000-00000000000c",
                        "slice-3c-correlation-c",
                        SceneCondition.NOMINAL),
                401,
                "UNAUTHORIZED");
    }

    @Test
    void caseDWorkerUnavailableReturnsSanitized503() {
        assertHttpFailure(
                request(
                        "3c000000-0000-4000-8000-00000000000d",
                        "slice-3c-correlation-d",
                        SceneCondition.NOMINAL),
                503,
                "ISAAC_WORKER_UNAVAILABLE");
    }

    @Test
    void caseEWorkerTimeoutReturnsSanitized504() {
        assertHttpFailure(
                request(
                        "3c000000-0000-4000-8000-00000000000e",
                        "slice-3c-correlation-e",
                        SceneCondition.NOMINAL),
                504,
                "SIMULATION_TIMEOUT");
    }

    private void assertHttpFailure(
            SimulationRequest request,
            int expectedStatus,
            String rawAdapterErrorCode
    ) {
        SimulationPortException exception = catchThrowableOfType(
                SimulationPortException.class,
                () -> simulationPort.simulate(request));

        assertThat(exception).isNotNull();
        SimulationPortFailure expectedFailure = switch (expectedStatus) {
            case 503 -> SimulationPortFailure.UNAVAILABLE;
            case 504 -> SimulationPortFailure.TIMEOUT;
            default -> SimulationPortFailure.UPSTREAM_ERROR;
        };
        assertThat(exception.failure()).isEqualTo(expectedFailure);
        assertThat(exception.upstreamStatus()).isEqualTo(expectedStatus);
        assertThat(exception)
                .hasMessage("Simulation port failure: " + expectedFailure.name()
                        + " (HTTP " + expectedStatus + ")")
                .hasNoCause();

        String configuredToken = System.getenv("SIMULATION_SERVICE_TOKEN");
        assertThat(configuredToken).isNotBlank();
        assertThat(exception.toString())
                .doesNotContain(configuredToken)
                .doesNotContain("Authorization")
                .doesNotContain(rawAdapterErrorCode)
                .doesNotContain("127.0.0.1");
    }

    private static void assertIdentity(SimulationResult result, SimulationRequest request) {
        assertThat(result.simulationRunId()).isEqualTo(request.simulationRunId());
        assertThat(result.correlationId()).isEqualTo(request.correlationId());
        assertThat(result.scenarioType()).isEqualTo(request.scenarioType());
        assertThat(result.sceneVersion()).isEqualTo(request.sceneVersion());
        assertThat(result.robotType()).isEqualTo(request.robotType());
        assertThat(result.inspectionTarget()).isEqualTo(request.inspectionTarget());
    }

    private static SimulationRequest request(
            String simulationRunId,
            String correlationId,
            SceneCondition sceneCondition
    ) {
        return new SimulationRequest(
                UUID.fromString(simulationRunId),
                correlationId,
                "CNC-MILL-SLICE-3C",
                SimulationScenarioType.CNC_SPINDLE_INSPECTION,
                SimulationSceneVersion.CNC_CELL_V1,
                SimulationRobotType.UR10E,
                InspectionTarget.SPINDLE_AREA,
                sceneCondition);
    }
}

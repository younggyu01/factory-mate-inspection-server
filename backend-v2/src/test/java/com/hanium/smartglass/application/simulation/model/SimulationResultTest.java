package com.hanium.smartglass.application.simulation.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class SimulationResultTest {

    private static final UUID SIMULATION_RUN_ID =
            UUID.fromString("b9585469-f906-48b8-91ca-268d356e5bf5");

    @Test
    void acceptsSuccessfulExecution() {
        SimulationResult result = result(
                true, true, true, SimulationExecutionStatus.COMPLETED,
                true, 4.25, null);

        assertThat(result.failureCode()).isNull();
        assertThat(result.trajectoryDurationSeconds()).isEqualTo(4.25);
    }

    @Test
    void acceptsInitialStateCollision() {
        SimulationResult result = result(
                false, null, false, SimulationExecutionStatus.NOT_ATTEMPTED,
                false, null, SimulationFailureCode.INITIAL_STATE_COLLISION);

        assertThat(result.targetStateCollisionFree()).isNull();
        assertThat(result.failureCode())
                .isEqualTo(SimulationFailureCode.INITIAL_STATE_COLLISION);
    }

    @Test
    void acceptsTargetUnreachable() {
        SimulationResult result = result(
                true, null, false, SimulationExecutionStatus.NOT_ATTEMPTED,
                false, null, SimulationFailureCode.TARGET_UNREACHABLE);

        assertThat(result.failureCode()).isEqualTo(SimulationFailureCode.TARGET_UNREACHABLE);
    }

    @Test
    void acceptsTargetStateCollision() {
        SimulationResult result = result(
                true, false, false, SimulationExecutionStatus.NOT_ATTEMPTED,
                false, null, SimulationFailureCode.TARGET_STATE_COLLISION);

        assertThat(result.failureCode())
                .isEqualTo(SimulationFailureCode.TARGET_STATE_COLLISION);
    }

    @Test
    void acceptsPlanningFailed() {
        SimulationResult result = result(
                true, true, false, SimulationExecutionStatus.NOT_ATTEMPTED,
                false, null, SimulationFailureCode.PLANNING_FAILED);

        assertThat(result.failureCode()).isEqualTo(SimulationFailureCode.PLANNING_FAILED);
    }

    @Test
    void acceptsExecutionFailed() {
        SimulationResult result = result(
                true, true, true, SimulationExecutionStatus.FAILED,
                false, 2.5, SimulationFailureCode.EXECUTION_FAILED);

        assertThat(result.failureCode()).isEqualTo(SimulationFailureCode.EXECUTION_FAILED);
        assertThat(result.trajectoryDurationSeconds()).isEqualTo(2.5);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidTerminalStates")
    void rejectsInvalidTruthTableCombination(String description, ResultState state) {
        assertThatThrownBy(state::create)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("SimulationResult must match one frozen terminal outcome");
    }

    @Test
    void exposesOnlyFrozenBusinessFailureCodes() {
        assertThat(Arrays.stream(SimulationFailureCode.values()).map(Enum::name).toList())
                .containsExactly(
                        "INITIAL_STATE_COLLISION",
                        "TARGET_STATE_COLLISION",
                        "TARGET_UNREACHABLE",
                        "PLANNING_FAILED",
                        "EXECUTION_FAILED")
                .doesNotContain("SIMULATION_TIMEOUT", "SIMULATION_INTERNAL_ERROR");
    }

    @Test
    void rejectsMissingResultIdentityAndRequiredEnums() {
        assertThatThrownBy(() -> new SimulationResult(
                null,
                "correlation",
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
                1.0,
                null))
                .isInstanceOf(NullPointerException.class);

        assertThatThrownBy(() -> resultWithCorrelation(" "))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> new SimulationResult(
                SIMULATION_RUN_ID,
                "correlation",
                null,
                SimulationSceneVersion.CNC_CELL_V1,
                SimulationRobotType.UR10E,
                InspectionTarget.SPINDLE_AREA,
                SimulationResultStatus.COMPLETED,
                true,
                true,
                true,
                SimulationExecutionStatus.COMPLETED,
                true,
                1.0,
                null))
                .isInstanceOf(NullPointerException.class);
    }

    private static Stream<Arguments> invalidTerminalStates() {
        return Stream.of(
                invalid("planning failed but target reached",
                        true, true, false, SimulationExecutionStatus.NOT_ATTEMPTED,
                        true, null, SimulationFailureCode.PLANNING_FAILED),
                invalid("execution not attempted but target reached",
                        true, true, true, SimulationExecutionStatus.NOT_ATTEMPTED,
                        true, 1.0, null),
                invalid("unsuccessful result without failure code",
                        false, null, false, SimulationExecutionStatus.NOT_ATTEMPTED,
                        false, null, null),
                invalid("planning succeeded without evaluated target state",
                        true, null, true, SimulationExecutionStatus.FAILED,
                        false, 1.0, SimulationFailureCode.EXECUTION_FAILED),
                invalid("planning succeeded with colliding target state",
                        true, false, true, SimulationExecutionStatus.FAILED,
                        false, 1.0, SimulationFailureCode.EXECUTION_FAILED),
                invalid("execution completed without successful planning",
                        true, true, false, SimulationExecutionStatus.COMPLETED,
                        true, null, SimulationFailureCode.PLANNING_FAILED),
                invalid("execution completed without reaching target",
                        true, true, true, SimulationExecutionStatus.COMPLETED,
                        false, 1.0, SimulationFailureCode.EXECUTION_FAILED),
                invalid("duration exists without generated trajectory",
                        true, true, false, SimulationExecutionStatus.NOT_ATTEMPTED,
                        false, 1.0, SimulationFailureCode.PLANNING_FAILED),
                invalid("generated trajectory has null duration",
                        true, true, true, SimulationExecutionStatus.COMPLETED,
                        true, null, null),
                invalid("generated trajectory has zero duration",
                        true, true, true, SimulationExecutionStatus.FAILED,
                        false, 0.0, SimulationFailureCode.EXECUTION_FAILED),
                invalid("generated trajectory has negative duration",
                        true, true, true, SimulationExecutionStatus.FAILED,
                        false, -1.0, SimulationFailureCode.EXECUTION_FAILED),
                invalid("generated trajectory has non-finite duration",
                        true, true, true, SimulationExecutionStatus.FAILED,
                        false, Double.POSITIVE_INFINITY,
                        SimulationFailureCode.EXECUTION_FAILED),
                invalid("success contains failure code",
                        true, true, true, SimulationExecutionStatus.COMPLETED,
                        true, 1.0, SimulationFailureCode.EXECUTION_FAILED),
                invalid("initial collision uses wrong failure code",
                        false, null, false, SimulationExecutionStatus.NOT_ATTEMPTED,
                        false, null, SimulationFailureCode.PLANNING_FAILED),
                invalid("unreachable target uses wrong failure code",
                        true, null, false, SimulationExecutionStatus.NOT_ATTEMPTED,
                        false, null, SimulationFailureCode.INITIAL_STATE_COLLISION),
                invalid("target collision uses wrong failure code",
                        true, false, false, SimulationExecutionStatus.NOT_ATTEMPTED,
                        false, null, SimulationFailureCode.TARGET_UNREACHABLE),
                invalid("planning failure uses wrong failure code",
                        true, true, false, SimulationExecutionStatus.NOT_ATTEMPTED,
                        false, null, SimulationFailureCode.TARGET_STATE_COLLISION),
                invalid("execution failure uses wrong failure code",
                        true, true, true, SimulationExecutionStatus.FAILED,
                        false, 1.0, SimulationFailureCode.PLANNING_FAILED));
    }

    private static Arguments invalid(
            String description,
            boolean initialStateCollisionFree,
            Boolean targetStateCollisionFree,
            boolean planningSucceeded,
            SimulationExecutionStatus executionStatus,
            boolean targetReached,
            Double trajectoryDurationSeconds,
            SimulationFailureCode failureCode
    ) {
        return Arguments.of(description, new ResultState(
                initialStateCollisionFree,
                targetStateCollisionFree,
                planningSucceeded,
                executionStatus,
                targetReached,
                trajectoryDurationSeconds,
                failureCode));
    }

    private static SimulationResult result(
            boolean initialStateCollisionFree,
            Boolean targetStateCollisionFree,
            boolean planningSucceeded,
            SimulationExecutionStatus executionStatus,
            boolean targetReached,
            Double trajectoryDurationSeconds,
            SimulationFailureCode failureCode
    ) {
        return new SimulationResult(
                SIMULATION_RUN_ID,
                "correlation",
                SimulationScenarioType.CNC_SPINDLE_INSPECTION,
                SimulationSceneVersion.CNC_CELL_V1,
                SimulationRobotType.UR10E,
                InspectionTarget.SPINDLE_AREA,
                SimulationResultStatus.COMPLETED,
                initialStateCollisionFree,
                targetStateCollisionFree,
                planningSucceeded,
                executionStatus,
                targetReached,
                trajectoryDurationSeconds,
                failureCode);
    }

    private static SimulationResult resultWithCorrelation(String correlationId) {
        return new SimulationResult(
                SIMULATION_RUN_ID,
                correlationId,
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
                1.0,
                null);
    }

    private record ResultState(
            boolean initialStateCollisionFree,
            Boolean targetStateCollisionFree,
            boolean planningSucceeded,
            SimulationExecutionStatus executionStatus,
            boolean targetReached,
            Double trajectoryDurationSeconds,
            SimulationFailureCode failureCode
    ) {

        private SimulationResult create() {
            return result(
                    initialStateCollisionFree,
                    targetStateCollisionFree,
                    planningSucceeded,
                    executionStatus,
                    targetReached,
                    trajectoryDurationSeconds,
                    failureCode);
        }
    }
}

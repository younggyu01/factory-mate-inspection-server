package com.hanium.smartglass.application.simulation.model;

import java.util.Objects;
import java.util.UUID;

public record SimulationResult(
        UUID simulationRunId,
        String correlationId,
        SimulationScenarioType scenarioType,
        SimulationSceneVersion sceneVersion,
        SimulationRobotType robotType,
        InspectionTarget inspectionTarget,
        SimulationResultStatus status,
        boolean initialStateCollisionFree,
        Boolean targetStateCollisionFree,
        boolean planningSucceeded,
        SimulationExecutionStatus executionStatus,
        boolean targetReached,
        Double trajectoryDurationSeconds,
        SimulationFailureCode failureCode
) {

    public SimulationResult {
        Objects.requireNonNull(simulationRunId, "simulationRunId must not be null");
        requireNonblank(correlationId, "correlationId");
        Objects.requireNonNull(scenarioType, "scenarioType must not be null");
        Objects.requireNonNull(sceneVersion, "sceneVersion must not be null");
        Objects.requireNonNull(robotType, "robotType must not be null");
        Objects.requireNonNull(inspectionTarget, "inspectionTarget must not be null");
        Objects.requireNonNull(status, "status must not be null");
        Objects.requireNonNull(executionStatus, "executionStatus must not be null");

        if (!matchesFrozenTruthTable(
                status,
                initialStateCollisionFree,
                targetStateCollisionFree,
                planningSucceeded,
                executionStatus,
                targetReached,
                trajectoryDurationSeconds,
                failureCode)) {
            throw new IllegalArgumentException(
                    "SimulationResult must match one frozen terminal outcome");
        }
    }

    private static boolean matchesFrozenTruthTable(
            SimulationResultStatus status,
            boolean initialStateCollisionFree,
            Boolean targetStateCollisionFree,
            boolean planningSucceeded,
            SimulationExecutionStatus executionStatus,
            boolean targetReached,
            Double trajectoryDurationSeconds,
            SimulationFailureCode failureCode
    ) {
        if (status != SimulationResultStatus.COMPLETED) {
            return false;
        }

        if (failureCode == null) {
            return initialStateCollisionFree
                    && Boolean.TRUE.equals(targetStateCollisionFree)
                    && planningSucceeded
                    && executionStatus == SimulationExecutionStatus.COMPLETED
                    && targetReached
                    && isPositiveFinite(trajectoryDurationSeconds);
        }

        return switch (failureCode) {
            case INITIAL_STATE_COLLISION -> !initialStateCollisionFree
                    && targetStateCollisionFree == null
                    && !planningSucceeded
                    && executionStatus == SimulationExecutionStatus.NOT_ATTEMPTED
                    && !targetReached
                    && trajectoryDurationSeconds == null;
            case TARGET_UNREACHABLE -> initialStateCollisionFree
                    && targetStateCollisionFree == null
                    && !planningSucceeded
                    && executionStatus == SimulationExecutionStatus.NOT_ATTEMPTED
                    && !targetReached
                    && trajectoryDurationSeconds == null;
            case TARGET_STATE_COLLISION -> initialStateCollisionFree
                    && Boolean.FALSE.equals(targetStateCollisionFree)
                    && !planningSucceeded
                    && executionStatus == SimulationExecutionStatus.NOT_ATTEMPTED
                    && !targetReached
                    && trajectoryDurationSeconds == null;
            case PLANNING_FAILED -> initialStateCollisionFree
                    && Boolean.TRUE.equals(targetStateCollisionFree)
                    && !planningSucceeded
                    && executionStatus == SimulationExecutionStatus.NOT_ATTEMPTED
                    && !targetReached
                    && trajectoryDurationSeconds == null;
            case EXECUTION_FAILED -> initialStateCollisionFree
                    && Boolean.TRUE.equals(targetStateCollisionFree)
                    && planningSucceeded
                    && executionStatus == SimulationExecutionStatus.FAILED
                    && !targetReached
                    && isPositiveFinite(trajectoryDurationSeconds);
        };
    }

    private static boolean isPositiveFinite(Double value) {
        return value != null && Double.isFinite(value) && value > 0.0;
    }

    private static void requireNonblank(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
    }
}

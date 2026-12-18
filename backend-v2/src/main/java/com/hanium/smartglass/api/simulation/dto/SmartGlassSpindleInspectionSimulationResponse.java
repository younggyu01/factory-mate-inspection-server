package com.hanium.smartglass.api.simulation.dto;

import java.util.Objects;

import com.hanium.smartglass.application.simulation.model.SimulationResult;

public record SmartGlassSpindleInspectionSimulationResponse(
        String simulationRunId,
        String correlationId,
        String scenarioType,
        String sceneVersion,
        String robotType,
        String inspectionTarget,
        String status,
        boolean initialStateCollisionFree,
        Boolean targetStateCollisionFree,
        boolean planningSucceeded,
        String executionStatus,
        boolean targetReached,
        Double trajectoryDurationSeconds,
        String failureCode
) {

    public static SmartGlassSpindleInspectionSimulationResponse from(SimulationResult result) {
        Objects.requireNonNull(result, "result must not be null");
        return new SmartGlassSpindleInspectionSimulationResponse(
                result.simulationRunId().toString(),
                result.correlationId(),
                result.scenarioType().name(),
                result.sceneVersion().name(),
                result.robotType().name(),
                result.inspectionTarget().name(),
                result.status().name(),
                result.initialStateCollisionFree(),
                result.targetStateCollisionFree(),
                result.planningSucceeded(),
                result.executionStatus().name(),
                result.targetReached(),
                result.trajectoryDurationSeconds(),
                result.failureCode() == null ? null : result.failureCode().name());
    }
}

package com.hanium.smartglass.application.simulation.model;

import java.util.Objects;
import java.util.UUID;

public record SimulationRequest(
        UUID simulationRunId,
        String correlationId,
        String equipmentId,
        SimulationScenarioType scenarioType,
        SimulationSceneVersion sceneVersion,
        SimulationRobotType robotType,
        InspectionTarget inspectionTarget,
        SceneCondition sceneCondition
) {

    public SimulationRequest {
        Objects.requireNonNull(simulationRunId, "simulationRunId must not be null");
        requireNonblank(correlationId, "correlationId");
        requireNonblank(equipmentId, "equipmentId");
        Objects.requireNonNull(scenarioType, "scenarioType must not be null");
        Objects.requireNonNull(sceneVersion, "sceneVersion must not be null");
        Objects.requireNonNull(robotType, "robotType must not be null");
        Objects.requireNonNull(inspectionTarget, "inspectionTarget must not be null");
        Objects.requireNonNull(sceneCondition, "sceneCondition must not be null");
    }

    private static void requireNonblank(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
    }
}

package com.hanium.smartglass.application.simulation.model;

import java.time.Instant;
import java.util.Objects;

public record PhysicalObservation(
        String correlationId,
        String equipmentId,
        PhysicalObservationSourceType sourceType,
        InspectionIntent intent,
        InspectionTarget inspectionTarget,
        SceneCondition sceneCondition,
        String workerQuestion,
        Instant capturedAt
) {

    public PhysicalObservation {
        requireNonblank(correlationId, "correlationId");
        requireNonblank(equipmentId, "equipmentId");
        Objects.requireNonNull(sourceType, "sourceType must not be null");
        Objects.requireNonNull(intent, "intent must not be null");
        Objects.requireNonNull(inspectionTarget, "inspectionTarget must not be null");
        Objects.requireNonNull(sceneCondition, "sceneCondition must not be null");
    }

    private static void requireNonblank(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
    }
}

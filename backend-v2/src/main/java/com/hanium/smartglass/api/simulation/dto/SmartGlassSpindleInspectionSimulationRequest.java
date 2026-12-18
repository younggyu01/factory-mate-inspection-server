package com.hanium.smartglass.api.simulation.dto;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.hanium.smartglass.application.simulation.model.InspectionIntent;
import com.hanium.smartglass.application.simulation.model.InspectionTarget;
import com.hanium.smartglass.application.simulation.model.PhysicalObservation;
import com.hanium.smartglass.application.simulation.model.PhysicalObservationSourceType;
import com.hanium.smartglass.application.simulation.model.SceneCondition;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.annotation.JsonDeserialize;

public record SmartGlassSpindleInspectionSimulationRequest(
        @JsonDeserialize(using = StrictStringDeserializer.class)
        @NotBlank @Size(max = 128) String correlationId,
        @JsonDeserialize(using = StrictStringDeserializer.class)
        @NotBlank @Size(max = 128) String equipmentId,
        @JsonDeserialize(
                using = StrictEnumDeserializers.InspectionIntentDeserializer.class)
        @NotNull InspectionIntent intent,
        @JsonDeserialize(
                using = StrictEnumDeserializers.InspectionTargetDeserializer.class)
        @NotNull InspectionTarget inspectionTarget,
        @JsonDeserialize(
                using = StrictEnumDeserializers.SceneConditionDeserializer.class)
        @NotNull SceneCondition sceneCondition,
        @JsonDeserialize(using = StrictStringDeserializer.class)
        @Size(max = 1000) String workerQuestion,
        @JsonDeserialize(using = StrictInstantDeserializer.class)
        Instant capturedAt
) {

    @JsonAnySetter
    public void rejectUnknownField(String fieldName, Object ignoredValue) {
        throw new IllegalArgumentException("Unknown smart-glass simulation request field");
    }

    public PhysicalObservation toPhysicalObservation() {
        return new PhysicalObservation(
                correlationId,
                equipmentId,
                PhysicalObservationSourceType.ROKID_RV101,
                intent,
                inspectionTarget,
                sceneCondition,
                workerQuestion,
                capturedAt);
    }
}

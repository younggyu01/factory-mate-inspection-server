package com.hanium.smartglass.integration.simulation.dto;

import java.util.Objects;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.hanium.smartglass.application.simulation.model.SimulationRequest;

public record SimulationRequestDto(
        @JsonProperty("simulationRunId") String simulationRunId,
        @JsonProperty("correlationId") String correlationId,
        @JsonProperty("equipmentId") String equipmentId,
        @JsonProperty("scenarioType") String scenarioType,
        @JsonProperty("sceneVersion") String sceneVersion,
        @JsonProperty("robotType") String robotType,
        @JsonProperty("inspectionTarget") String inspectionTarget,
        @JsonProperty("sceneCondition") String sceneCondition
) {

    public static SimulationRequestDto from(SimulationRequest request) {
        Objects.requireNonNull(request, "request must not be null");

        return new SimulationRequestDto(
                request.simulationRunId().toString(),
                request.correlationId(),
                request.equipmentId(),
                request.scenarioType().name(),
                request.sceneVersion().name(),
                request.robotType().name(),
                request.inspectionTarget().name(),
                request.sceneCondition().name());
    }
}

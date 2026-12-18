package com.hanium.smartglass.integration.simulation.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record SimulationResponseDto(
        @JsonProperty("simulationRunId") String simulationRunId,
        @JsonProperty("correlationId") String correlationId,
        @JsonProperty("scenarioType") String scenarioType,
        @JsonProperty("sceneVersion") String sceneVersion,
        @JsonProperty("robotType") String robotType,
        @JsonProperty("inspectionTarget") String inspectionTarget,
        @JsonProperty("status") String status,
        @JsonProperty("initialStateCollisionFree") Boolean initialStateCollisionFree,
        @JsonProperty("targetStateCollisionFree") Boolean targetStateCollisionFree,
        @JsonProperty("planningSucceeded") Boolean planningSucceeded,
        @JsonProperty("executionStatus") String executionStatus,
        @JsonProperty("targetReached") Boolean targetReached,
        @JsonProperty("trajectoryDurationSeconds") Double trajectoryDurationSeconds,
        @JsonProperty("failureCode") String failureCode
) {
}

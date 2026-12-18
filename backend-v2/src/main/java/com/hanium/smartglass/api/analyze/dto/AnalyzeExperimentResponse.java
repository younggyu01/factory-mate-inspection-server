package com.hanium.smartglass.api.analyze.dto;

public record AnalyzeExperimentResponse(
        String correlationId,
        String inferenceId,
        String equipmentId,
        AnalyzeSourceResponse source,
        AnalyzeResultResponse analysis
) {
}

package com.hanium.smartglass.api.analyze.dto;

import java.util.List;

public record AnalyzeResultResponse(
        Integer predictedLabel,
        String predictedLabelText,
        Double score,
        Double threshold,
        String method,
        List<AnalyzeFeatureContributionResponse> featureContributions,
        String modelVersion,
        String mlflowRunId
) {
}

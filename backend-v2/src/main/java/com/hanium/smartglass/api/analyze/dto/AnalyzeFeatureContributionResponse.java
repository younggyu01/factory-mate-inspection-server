package com.hanium.smartglass.api.analyze.dto;

public record AnalyzeFeatureContributionResponse(
        String feature,
        Double error,
        Double zScore
) {
}

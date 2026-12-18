package com.hanium.smartglass.api.analyze.dto;

public record AnalyzeSourceResponse(
        String originalFilename,
        String sha256,
        long bytes
) {
}

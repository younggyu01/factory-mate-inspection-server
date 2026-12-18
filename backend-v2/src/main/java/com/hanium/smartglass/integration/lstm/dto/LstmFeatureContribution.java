package com.hanium.smartglass.integration.lstm.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record LstmFeatureContribution(
        @JsonProperty("feature") String feature,
        @JsonProperty("error") Double error,
        @JsonProperty("z_score") Double zScore
) {
}

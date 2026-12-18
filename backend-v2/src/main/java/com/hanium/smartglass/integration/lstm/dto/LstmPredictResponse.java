package com.hanium.smartglass.integration.lstm.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record LstmPredictResponse(
        @JsonProperty("predicted_label") Integer predictedLabel,
        @JsonProperty("predicted_label_text") String predictedLabelText,
        @JsonProperty("score") Double score,
        @JsonProperty("threshold") Double threshold,
        @JsonProperty("method") String method,
        @JsonProperty("feature_contributions") List<LstmFeatureContribution> featureContributions,
        @JsonProperty("model_version") String modelVersion,
        @JsonProperty("mlflow_run_id") String mlflowRunId
) {
}

package com.hanium.smartglass.integration.lstm.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record LstmHealthResponse(
        @JsonProperty("status") String status,
        @JsonProperty("model_version") String modelVersion,
        @JsonProperty("mlflow_run_id") String mlflowRunId
) {
}

package com.hanium.smartglass.integration.lstm.client;

import com.hanium.smartglass.integration.lstm.dto.LstmFeatureContribution;
import com.hanium.smartglass.integration.lstm.dto.LstmHealthResponse;
import com.hanium.smartglass.integration.lstm.dto.LstmPredictResponse;
import com.hanium.smartglass.integration.lstm.exception.LstmConnectivityException;
import com.hanium.smartglass.integration.lstm.exception.LstmHttpException;
import com.hanium.smartglass.integration.lstm.exception.LstmInvalidResponseException;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConversionException;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.util.StringUtils;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

public final class LstmRestClient implements LstmClient {

    private static final String PREDICTION_METHOD = "mean";
    private static final int MAX_FEATURE_CONTRIBUTIONS = 40;
    private static final String EXCLUDED_CONTRIBUTION_FEATURE = "S_SystemInertia";

    private final RestClient restClient;

    public LstmRestClient(RestClient restClient) {
        this.restClient = restClient;
    }

    @Override
    public LstmHealthResponse health() {
        LstmHealthResponse response;
        try {
            response = restClient.get()
                    .uri("/health")
                    .retrieve()
                    .body(LstmHealthResponse.class);
        } catch (RestClientResponseException exception) {
            throw new LstmHttpException(exception.getStatusCode().value(), exception);
        } catch (ResourceAccessException exception) {
            throw new LstmConnectivityException(exception);
        } catch (RestClientException | HttpMessageConversionException exception) {
            throw new LstmInvalidResponseException("LSTM health response body could not be read", exception);
        }

        if (response == null
                || !StringUtils.hasText(response.status())
                || !StringUtils.hasText(response.modelVersion())
                || !StringUtils.hasText(response.mlflowRunId())) {
            throw new LstmInvalidResponseException("LSTM health response is missing required fields");
        }

        return response;
    }

    @Override
    public LstmPredictResponse predict(Resource experimentCsv) {
        validateExperimentResource(experimentCsv);

        MultiValueMap<String, Object> parts = new LinkedMultiValueMap<>();
        parts.add("file", experimentCsv);

        LstmPredictResponse response;
        try {
            response = restClient.post()
                    .uri(uriBuilder -> uriBuilder
                            .path("/predict")
                            .queryParam("method", PREDICTION_METHOD)
                            .build())
                    .contentType(MediaType.MULTIPART_FORM_DATA)
                    .body(parts)
                    .retrieve()
                    .body(LstmPredictResponse.class);
        } catch (RestClientResponseException exception) {
            throw new LstmHttpException(exception.getStatusCode().value(), exception);
        } catch (ResourceAccessException exception) {
            throw new LstmConnectivityException(exception);
        } catch (RestClientException | HttpMessageConversionException exception) {
            throw new LstmInvalidResponseException("LSTM predict response body could not be read", exception);
        }

        validatePredictResponse(response);
        return response;
    }

    private static void validateExperimentResource(Resource experimentCsv) {
        if (experimentCsv == null) {
            throw new IllegalArgumentException("experimentCsv must not be null");
        }
        if (!StringUtils.hasText(experimentCsv.getFilename())) {
            throw new IllegalArgumentException("experimentCsv must have a filename");
        }
    }

    private static void validatePredictResponse(LstmPredictResponse response) {
        if (response == null) {
            throw new LstmInvalidResponseException("LSTM predict response is empty");
        }

        Integer predictedLabel = response.predictedLabel();
        if (predictedLabel == null || (predictedLabel != 0 && predictedLabel != 1)) {
            throw invalidPredictResponse("predicted_label must be 0 or 1");
        }

        String predictedLabelText = response.predictedLabelText();
        if (!"good".equals(predictedLabelText) && !"bad".equals(predictedLabelText)) {
            throw invalidPredictResponse("predicted_label_text must be good or bad");
        }

        String expectedLabelText = predictedLabel == 0 ? "good" : "bad";
        if (!expectedLabelText.equals(predictedLabelText)) {
            throw invalidPredictResponse("predicted_label and predicted_label_text do not match");
        }

        if (!isFinite(response.score())) {
            throw invalidPredictResponse("score must be finite");
        }
        if (!isFinite(response.threshold())) {
            throw invalidPredictResponse("threshold must be finite");
        }
        if (!PREDICTION_METHOD.equals(response.method())) {
            throw invalidPredictResponse("method must be mean");
        }

        if (response.featureContributions() == null) {
            throw invalidPredictResponse("feature_contributions must not be null");
        }
        if (response.featureContributions().size() > MAX_FEATURE_CONTRIBUTIONS) {
            throw invalidPredictResponse("feature_contributions must contain at most 40 items");
        }

        for (LstmFeatureContribution contribution : response.featureContributions()) {
            validateFeatureContribution(contribution);
        }

        if (!StringUtils.hasText(response.modelVersion())) {
            throw invalidPredictResponse("model_version must not be blank");
        }
        if (!StringUtils.hasText(response.mlflowRunId())) {
            throw invalidPredictResponse("mlflow_run_id must not be blank");
        }
    }

    private static void validateFeatureContribution(LstmFeatureContribution contribution) {
        if (contribution == null) {
            throw invalidPredictResponse("feature_contributions must not contain null items");
        }
        if (!StringUtils.hasText(contribution.feature())) {
            throw invalidPredictResponse("feature contribution feature must not be blank");
        }
        if (EXCLUDED_CONTRIBUTION_FEATURE.equals(contribution.feature())) {
            throw invalidPredictResponse("S_SystemInertia must not be included in feature_contributions");
        }
        if (!isFinite(contribution.error())) {
            throw invalidPredictResponse("feature contribution error must be finite");
        }
        if (!isFinite(contribution.zScore())) {
            throw invalidPredictResponse("feature contribution z_score must be finite");
        }
    }

    private static boolean isFinite(Double value) {
        return value != null && Double.isFinite(value);
    }

    private static LstmInvalidResponseException invalidPredictResponse(String detail) {
        return new LstmInvalidResponseException("Invalid LSTM predict response: " + detail);
    }
}

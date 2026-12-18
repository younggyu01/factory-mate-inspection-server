package com.hanium.smartglass.api.analyze;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.util.List;
import java.util.stream.IntStream;

import com.hanium.smartglass.application.analyze.AnalyzeErrorCode;
import com.hanium.smartglass.application.analyze.AnalyzeException;
import com.hanium.smartglass.application.analyze.AnalyzeExperimentService;
import com.hanium.smartglass.integration.lstm.client.LstmClient;
import com.hanium.smartglass.integration.lstm.dto.LstmFeatureContribution;
import com.hanium.smartglass.integration.lstm.dto.LstmPredictResponse;
import com.hanium.smartglass.integration.lstm.exception.LstmConnectivityException;
import com.hanium.smartglass.integration.lstm.exception.LstmHttpException;
import com.hanium.smartglass.integration.lstm.exception.LstmInvalidResponseException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class AnalyzeExperimentControllerTest {

    private static final String ENDPOINT = "/api/v1/demo/experiments/analyze";
    private static final String UUID_PATTERN =
            "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";
    private static final String SHA256 =
            "2CF24DBA5FB0A30E26E83B2AC5B9E29E1B161E5C1FA7425E73043362938B9824";

    private LstmClient lstmClient;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        lstmClient = mock(LstmClient.class);
        AnalyzeExperimentService service = new AnalyzeExperimentService(lstmClient);
        mockMvc = mockMvcFor(service);
    }

    @Test
    void multipartGoodSuccessUsesFrozenJsonShape() throws Exception {
        when(lstmClient.predict(any(Resource.class))).thenReturn(goodPrediction());

        mockMvc.perform(validRequest("correlation-good", "experiment_12.csv"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.correlationId").value("correlation-good"))
                .andExpect(jsonPath("$.inferenceId").value(matchesPattern(UUID_PATTERN)))
                .andExpect(jsonPath("$.equipmentId").value("CNC-MILL-01"))
                .andExpect(jsonPath("$.source.originalFilename").value("experiment_12.csv"))
                .andExpect(jsonPath("$.source.sha256").value(SHA256))
                .andExpect(jsonPath("$.source.bytes").value(5))
                .andExpect(jsonPath("$.analysis.predictedLabel").value(0))
                .andExpect(jsonPath("$.analysis.predictedLabelText").value("good"))
                .andExpect(jsonPath("$.analysis.score").value(0.42013630270957947))
                .andExpect(jsonPath("$.analysis.threshold").value(0.8566220998764038))
                .andExpect(jsonPath("$.analysis.method").value("mean"))
                .andExpect(jsonPath("$.analysis.featureContributions[0].feature")
                        .value("X_CurrentFeedback"))
                .andExpect(jsonPath("$.analysis.featureContributions[0].error").value(0.25))
                .andExpect(jsonPath("$.analysis.featureContributions[0].zScore").value(1.5))
                .andExpect(jsonPath("$.analysis.modelVersion").value("1"))
                .andExpect(jsonPath("$.analysis.mlflowRunId")
                        .value("56635df9337b486999f5ce135e1da466"))
                .andExpect(jsonPath("$.status").doesNotExist())
                .andExpect(jsonPath("$.guide").doesNotExist())
                .andExpect(jsonPath("$.analysis.guide").doesNotExist())
                .andExpect(jsonPath("$.anomalyEventId").doesNotExist());
    }

    @Test
    void badPredictionIsAlsoHttp200Success() throws Exception {
        when(lstmClient.predict(any(Resource.class))).thenReturn(badPrediction());

        mockMvc.perform(validRequest("correlation-bad", "experiment_07.csv"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.analysis.predictedLabel").value(1))
                .andExpect(jsonPath("$.analysis.predictedLabelText").value("bad"));
    }

    @Test
    void missingEquipmentIdReachesServiceControlledProblemDetail() throws Exception {
        mockMvc.perform(multipart(ENDPOINT).file(validFile("experiment.csv")))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("about:blank"))
                .andExpect(jsonPath("$.title").value("Invalid analyze request"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("The analyze request is invalid."))
                .andExpect(jsonPath("$.instance").value(ENDPOINT))
                .andExpect(jsonPath("$.errorCode").value("INVALID_ANALYZE_REQUEST"))
                .andExpect(jsonPath("$.correlationId").value(matchesPattern(UUID_PATTERN)))
                .andExpect(jsonPath("$.upstreamStatus").doesNotExist());
    }

    @Test
    void missingFileReachesServiceControlledProblemDetail() throws Exception {
        mockMvc.perform(multipart(ENDPOINT).param("equipmentId", "CNC-MILL-01"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode").value("INVALID_ANALYZE_REQUEST"))
                .andExpect(jsonPath("$.correlationId").value(matchesPattern(UUID_PATTERN)));
    }

    @Test
    void lstmInputRejectionMapsTo422WithUpstream400() throws Exception {
        when(lstmClient.predict(any(Resource.class)))
                .thenThrow(new LstmHttpException(400, new RuntimeException("raw fastapi detail")));

        mockMvc.perform(validRequest("correlation-422", "invalid.csv"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode").value("LSTM_INPUT_REJECTED"))
                .andExpect(jsonPath("$.correlationId").value("correlation-422"))
                .andExpect(jsonPath("$.upstreamStatus").value(400))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("raw fastapi detail"))));
    }

    @Test
    void connectivityFailureMapsTo503WithoutUpstreamStatus() throws Exception {
        when(lstmClient.predict(any(Resource.class)))
                .thenThrow(new LstmConnectivityException(new IOException("connection refused")));

        mockMvc.perform(validRequest("correlation-connectivity", "experiment.csv"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.errorCode").value("LSTM_UNAVAILABLE"))
                .andExpect(jsonPath("$.upstreamStatus").doesNotExist());
    }

    @Test
    void upstream503MapsTo503WithUpstreamStatus() throws Exception {
        when(lstmClient.predict(any(Resource.class)))
                .thenThrow(new LstmHttpException(503, new RuntimeException("model path secret")));

        mockMvc.perform(validRequest("correlation-503", "experiment.csv"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.errorCode").value("LSTM_UNAVAILABLE"))
                .andExpect(jsonPath("$.upstreamStatus").value(503));
    }

    @Test
    void unexpectedUpstreamStatusMapsTo502WithActualStatus() throws Exception {
        when(lstmClient.predict(any(Resource.class)))
                .thenThrow(new LstmHttpException(429, new RuntimeException("rate detail")));

        mockMvc.perform(validRequest("correlation-upstream", "experiment.csv"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.errorCode").value("LSTM_UPSTREAM_ERROR"))
                .andExpect(jsonPath("$.upstreamStatus").value(429));
    }

    @Test
    void invalidLstmResponseMapsTo502WithoutUpstreamStatus() throws Exception {
        when(lstmClient.predict(any(Resource.class)))
                .thenThrow(new LstmInvalidResponseException("malformed JSON internal detail"));

        mockMvc.perform(validRequest("correlation-invalid", "experiment.csv"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.errorCode").value("LSTM_INVALID_RESPONSE"))
                .andExpect(jsonPath("$.upstreamStatus").doesNotExist())
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("malformed JSON internal detail"))));
    }

    @Test
    void localProcessingErrorMapsToSafe500ProblemDetail() throws Exception {
        AnalyzeExperimentService failingService = mock(AnalyzeExperimentService.class);
        when(failingService.analyze(any(), any(), any())).thenThrow(new AnalyzeException(
                AnalyzeErrorCode.ANALYZE_PROCESSING_ERROR,
                "correlation-local",
                new IOException("C:\\private\\secret.csv stack trace detail")));
        MockMvc failingMockMvc = mockMvcFor(failingService);

        failingMockMvc.perform(validRequest("correlation-local", "experiment.csv"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Analyze processing error"))
                .andExpect(jsonPath("$.detail")
                        .value("The analyze request could not be processed."))
                .andExpect(jsonPath("$.errorCode").value("ANALYZE_PROCESSING_ERROR"))
                .andExpect(jsonPath("$.correlationId").value("correlation-local"))
                .andExpect(jsonPath("$.upstreamStatus").doesNotExist())
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("secret.csv"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("stack trace"))));
    }

    @Test
    void serializesAllFortyContributionsWithoutTopNCutoff() throws Exception {
        List<LstmFeatureContribution> contributions = IntStream.rangeClosed(1, 40)
                .mapToObj(index -> new LstmFeatureContribution(
                        "Feature" + index,
                        (double) index,
                        index + 0.5))
                .toList();
        when(lstmClient.predict(any(Resource.class)))
                .thenReturn(prediction(1, "bad", 3.0, contributions));

        mockMvc.perform(validRequest("correlation-contributions", "experiment.csv"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.analysis.featureContributions", hasSize(40)))
                .andExpect(jsonPath("$.analysis.featureContributions[39].feature")
                        .value("Feature40"));
    }

    private static MockMvc mockMvcFor(AnalyzeExperimentService service) {
        return MockMvcBuilders
                .standaloneSetup(new AnalyzeExperimentController(service))
                .setControllerAdvice(new AnalyzeExceptionHandler())
                .build();
    }

    private static MockMultipartHttpServletRequestBuilder validRequest(
            String correlationId,
            String filename
    ) {
        return multipart(ENDPOINT)
                .file(validFile(filename))
                .param("equipmentId", "CNC-MILL-01")
                .param("correlationId", correlationId);
    }

    private static MockMultipartFile validFile(String filename) {
        return new MockMultipartFile("file", filename, "text/csv", "hello".getBytes(UTF_8));
    }

    private static LstmPredictResponse goodPrediction() {
        return prediction(
                0,
                "good",
                0.42013630270957947,
                List.of(new LstmFeatureContribution("X_CurrentFeedback", 0.25, 1.5)));
    }

    private static LstmPredictResponse badPrediction() {
        return prediction(
                1,
                "bad",
                3.24640226364136,
                List.of(new LstmFeatureContribution("Y_CurrentFeedback", 1.5, 4.0)));
    }

    private static LstmPredictResponse prediction(
            int label,
            String labelText,
            double score,
            List<LstmFeatureContribution> contributions
    ) {
        return new LstmPredictResponse(
                label,
                labelText,
                score,
                0.8566220998764038,
                "mean",
                contributions,
                "1",
                "56635df9337b486999f5ce135e1da466");
    }
}

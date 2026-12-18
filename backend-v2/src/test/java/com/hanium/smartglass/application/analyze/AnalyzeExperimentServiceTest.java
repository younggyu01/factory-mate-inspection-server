package com.hanium.smartglass.application.analyze;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import com.hanium.smartglass.api.analyze.dto.AnalyzeExperimentResponse;
import com.hanium.smartglass.integration.lstm.client.LstmClient;
import com.hanium.smartglass.integration.lstm.dto.LstmFeatureContribution;
import com.hanium.smartglass.integration.lstm.dto.LstmPredictResponse;
import com.hanium.smartglass.integration.lstm.exception.LstmConnectivityException;
import com.hanium.smartglass.integration.lstm.exception.LstmHttpException;
import com.hanium.smartglass.integration.lstm.exception.LstmInvalidResponseException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.Resource;
import org.springframework.mock.web.MockMultipartFile;

class AnalyzeExperimentServiceTest {

    private static final byte[] PAYLOAD = "hello".getBytes(UTF_8);
    private static final String PAYLOAD_SHA256 =
            "2CF24DBA5FB0A30E26E83B2AC5B9E29E1B161E5C1FA7425E73043362938B9824";
    private static final String MODEL_VERSION = "1";
    private static final String MLFLOW_RUN_ID = "56635df9337b486999f5ce135e1da466";

    private LstmClient lstmClient;
    private AnalyzeExperimentService service;

    @BeforeEach
    void setUp() {
        lstmClient = mock(LstmClient.class);
        service = new AnalyzeExperimentService(lstmClient);
    }

    @Test
    void mapsGoodPredictionToPublicSuccessResponse() {
        when(lstmClient.predict(any(Resource.class))).thenReturn(goodPrediction());

        AnalyzeExperimentResponse response = service.analyze(
                "CNC-MILL-01",
                validFile("experiment_12.csv"),
                "correlation-good");

        assertThat(response.correlationId()).isEqualTo("correlation-good");
        assertThat(response.equipmentId()).isEqualTo("CNC-MILL-01");
        assertThat(response.source().originalFilename()).isEqualTo("experiment_12.csv");
        assertThat(response.analysis().predictedLabel()).isZero();
        assertThat(response.analysis().predictedLabelText()).isEqualTo("good");
        assertThat(response.analysis().score()).isEqualTo(0.42013630270957947);
        assertThat(response.analysis().threshold()).isEqualTo(0.8566220998764038);
        assertThat(response.analysis().method()).isEqualTo("mean");
        assertThat(response.analysis().modelVersion()).isEqualTo(MODEL_VERSION);
        assertThat(response.analysis().mlflowRunId()).isEqualTo(MLFLOW_RUN_ID);
    }

    @Test
    void mapsBadPredictionToPublicSuccessResponse() {
        when(lstmClient.predict(any(Resource.class))).thenReturn(badPrediction());

        AnalyzeExperimentResponse response = service.analyze(
                "CNC-MILL-01",
                validFile("experiment_07.csv"),
                "correlation-bad");

        assertThat(response.analysis().predictedLabel()).isOne();
        assertThat(response.analysis().predictedLabelText()).isEqualTo("bad");
        assertThat(response.analysis().score()).isEqualTo(3.24640226364136);
    }

    @Test
    void preservesProvidedNonblankCorrelationId() {
        when(lstmClient.predict(any(Resource.class))).thenReturn(goodPrediction());

        AnalyzeExperimentResponse response = service.analyze(
                "CNC-MILL-01",
                validFile("experiment.csv"),
                "caller-correlation-not-required-to-be-uuid");

        assertThat(response.correlationId())
                .isEqualTo("caller-correlation-not-required-to-be-uuid");
    }

    @Test
    void generatesUuidWhenCorrelationIdIsNull() {
        when(lstmClient.predict(any(Resource.class))).thenReturn(goodPrediction());

        AnalyzeExperimentResponse response = service.analyze(
                "CNC-MILL-01",
                validFile("experiment.csv"),
                null);

        assertThat(UUID.fromString(response.correlationId()).toString())
                .isEqualTo(response.correlationId());
    }

    @Test
    void generatesUuidWhenCorrelationIdIsBlank() {
        when(lstmClient.predict(any(Resource.class))).thenReturn(goodPrediction());

        AnalyzeExperimentResponse response = service.analyze(
                "CNC-MILL-01",
                validFile("experiment.csv"),
                "   ");

        assertThat(UUID.fromString(response.correlationId()).toString())
                .isEqualTo(response.correlationId());
    }

    @Test
    void rejectsMissingEquipmentIdAfterGeneratingCorrelationId() {
        assertInvalidRequestHasGeneratedCorrelationId(() -> service.analyze(
                null,
                validFile("experiment.csv"),
                null));
        verifyNoInteractions(lstmClient);
    }

    @Test
    void rejectsBlankEquipmentIdAfterGeneratingCorrelationId() {
        assertInvalidRequestHasGeneratedCorrelationId(() -> service.analyze(
                "  ",
                validFile("experiment.csv"),
                null));
        verifyNoInteractions(lstmClient);
    }

    @Test
    void rejectsMissingFileAfterGeneratingCorrelationId() {
        assertInvalidRequestHasGeneratedCorrelationId(() -> service.analyze(
                "CNC-MILL-01",
                null,
                null));
        verifyNoInteractions(lstmClient);
    }

    @Test
    void rejectsEmptyFileAfterGeneratingCorrelationId() {
        MockMultipartFile emptyFile = new MockMultipartFile(
                "file",
                "experiment.csv",
                "text/csv",
                new byte[0]);

        assertInvalidRequestHasGeneratedCorrelationId(() -> service.analyze(
                "CNC-MILL-01",
                emptyFile,
                null));
        verifyNoInteractions(lstmClient);
    }

    @Test
    void rejectsFileWithNullOriginalFilename() {
        MockMultipartFile file = new MockMultipartFile("file", null, "text/csv", PAYLOAD);

        assertThatThrownBy(() -> service.analyze("CNC-MILL-01", file, "correlation"))
                .isInstanceOfSatisfying(AnalyzeException.class, exception -> {
                    assertThat(exception.errorCode())
                            .isEqualTo(AnalyzeErrorCode.INVALID_ANALYZE_REQUEST);
                    assertThat(exception.correlationId()).isEqualTo("correlation");
                });
        verifyNoInteractions(lstmClient);
    }

    @Test
    void rejectsFileWithBlankOriginalFilename() {
        MockMultipartFile file = validFile("  ");

        assertThatThrownBy(() -> service.analyze("CNC-MILL-01", file, "correlation"))
                .isInstanceOfSatisfying(AnalyzeException.class, exception ->
                        assertThat(exception.errorCode())
                                .isEqualTo(AnalyzeErrorCode.INVALID_ANALYZE_REQUEST));
        verifyNoInteractions(lstmClient);
    }

    @Test
    void stripsWindowsFakePathFromFilename() {
        when(lstmClient.predict(any(Resource.class))).thenReturn(goodPrediction());

        AnalyzeExperimentResponse response = service.analyze(
                "CNC-MILL-01",
                validFile("C:\\fakepath\\experiment_12.csv"),
                "correlation");

        assertThat(response.source().originalFilename()).isEqualTo("experiment_12.csv");
    }

    @Test
    void stripsUnixTraversalLikePathFromFilename() {
        when(lstmClient.predict(any(Resource.class))).thenReturn(goodPrediction());

        AnalyzeExperimentResponse response = service.analyze(
                "CNC-MILL-01",
                validFile("../../experiment_12.csv"),
                "correlation");

        assertThat(response.source().originalFilename()).isEqualTo("experiment_12.csv");
    }

    @Test
    void calculatesExactUppercaseSha256ForReceivedBytes() {
        when(lstmClient.predict(any(Resource.class))).thenReturn(goodPrediction());

        AnalyzeExperimentResponse response = service.analyze(
                "CNC-MILL-01",
                validFile("experiment.csv"),
                "correlation");

        assertThat(response.source().sha256())
                .isEqualTo(PAYLOAD_SHA256)
                .hasSize(64)
                .matches("[0-9A-F]{64}");
    }

    @Test
    void reportsExactReceivedByteSize() {
        when(lstmClient.predict(any(Resource.class))).thenReturn(goodPrediction());

        AnalyzeExperimentResponse response = service.analyze(
                "CNC-MILL-01",
                validFile("experiment.csv"),
                "correlation");

        assertThat(response.source().bytes()).isEqualTo(PAYLOAD.length);
    }

    @Test
    void sendsSafeFilenameOriginalContentAndSizeThroughResource() throws IOException {
        when(lstmClient.predict(any(Resource.class))).thenReturn(goodPrediction());

        service.analyze(
                "CNC-MILL-01",
                validFile("C:\\fakepath\\experiment_12.csv"),
                "correlation");

        ArgumentCaptor<Resource> resourceCaptor = ArgumentCaptor.forClass(Resource.class);
        org.mockito.Mockito.verify(lstmClient).predict(resourceCaptor.capture());
        Resource resource = resourceCaptor.getValue();
        assertThat(resource.getFilename()).isEqualTo("experiment_12.csv");
        assertThat(resource.contentLength()).isEqualTo(PAYLOAD.length);
        try (InputStream inputStream = resource.getInputStream()) {
            assertThat(inputStream.readAllBytes()).isEqualTo(PAYLOAD);
        }
    }

    @Test
    void mapsEveryContributionWithoutTopNCutoffOrLoss() {
        List<LstmFeatureContribution> contributions = IntStream.rangeClosed(1, 40)
                .mapToObj(index -> new LstmFeatureContribution(
                        "Feature" + index,
                        (double) index,
                        index + 0.5))
                .toList();
        when(lstmClient.predict(any(Resource.class)))
                .thenReturn(prediction(1, "bad", 3.0, contributions));

        AnalyzeExperimentResponse response = service.analyze(
                "CNC-MILL-01",
                validFile("experiment.csv"),
                "correlation");

        assertThat(response.analysis().featureContributions()).hasSize(40);
        assertThat(response.analysis().featureContributions().getFirst())
                .extracting("feature", "error", "zScore")
                .containsExactly("Feature1", 1.0, 1.5);
        assertThat(response.analysis().featureContributions().getLast())
                .extracting("feature", "error", "zScore")
                .containsExactly("Feature40", 40.0, 40.5);
    }

    @Test
    void mapsLstmHttp400ToInputRejectedWithUpstreamStatus() {
        when(lstmClient.predict(any(Resource.class)))
                .thenThrow(new LstmHttpException(400, new RuntimeException("raw upstream")));

        assertLstmFailure(
                AnalyzeErrorCode.LSTM_INPUT_REJECTED,
                400,
                () -> service.analyze(
                        "CNC-MILL-01",
                        validFile("experiment.csv"),
                        "correlation"));
    }

    @Test
    void mapsLstmHttp503ToUnavailableWithUpstreamStatus() {
        when(lstmClient.predict(any(Resource.class)))
                .thenThrow(new LstmHttpException(503, new RuntimeException("raw upstream")));

        assertLstmFailure(
                AnalyzeErrorCode.LSTM_UNAVAILABLE,
                503,
                () -> service.analyze(
                        "CNC-MILL-01",
                        validFile("experiment.csv"),
                        "correlation"));
    }

    @Test
    void mapsUnexpectedLstmHttpStatusToUpstreamErrorWithActualStatus() {
        when(lstmClient.predict(any(Resource.class)))
                .thenThrow(new LstmHttpException(429, new RuntimeException("raw upstream")));

        assertLstmFailure(
                AnalyzeErrorCode.LSTM_UPSTREAM_ERROR,
                429,
                () -> service.analyze(
                        "CNC-MILL-01",
                        validFile("experiment.csv"),
                        "correlation"));
    }

    @Test
    void mapsConnectivityFailureToUnavailableWithoutUpstreamStatus() {
        when(lstmClient.predict(any(Resource.class)))
                .thenThrow(new LstmConnectivityException(new IOException("connection refused")));

        assertLstmFailure(
                AnalyzeErrorCode.LSTM_UNAVAILABLE,
                null,
                () -> service.analyze(
                        "CNC-MILL-01",
                        validFile("experiment.csv"),
                        "correlation"));
    }

    @Test
    void mapsInvalidLstmResponseWithoutUpstreamStatus() {
        when(lstmClient.predict(any(Resource.class)))
                .thenThrow(new LstmInvalidResponseException("malformed response"));

        assertLstmFailure(
                AnalyzeErrorCode.LSTM_INVALID_RESPONSE,
                null,
                () -> service.analyze(
                        "CNC-MILL-01",
                        validFile("experiment.csv"),
                        "correlation"));
    }

    @Test
    void mapsFileReadFailureToLocalProcessingError() {
        MockMultipartFile unreadableFile = new MockMultipartFile(
                "file",
                "C:\\private\\experiment.csv",
                "text/csv",
                PAYLOAD) {
            @Override
            public InputStream getInputStream() throws IOException {
                throw new IOException("C:\\private\\secret.csv cannot be read");
            }
        };

        assertThatThrownBy(() -> service.analyze(
                "CNC-MILL-01",
                unreadableFile,
                "correlation"))
                .isInstanceOfSatisfying(AnalyzeException.class, exception -> {
                    assertThat(exception.errorCode())
                            .isEqualTo(AnalyzeErrorCode.ANALYZE_PROCESSING_ERROR);
                    assertThat(exception.correlationId()).isEqualTo("correlation");
                    assertThat(exception.upstreamStatus()).isNull();
                    assertThat(exception.getCause()).isInstanceOf(IOException.class);
                });
        verifyNoInteractions(lstmClient);
    }

    @Test
    void generatesValidInferenceUuidOnlyForSuccessfulPrediction() {
        when(lstmClient.predict(any(Resource.class)))
                .thenReturn(goodPrediction())
                .thenThrow(new LstmConnectivityException(new IOException("connection refused")));

        AnalyzeExperimentResponse success = service.analyze(
                "CNC-MILL-01",
                validFile("experiment.csv"),
                "success-correlation");

        assertThat(UUID.fromString(success.inferenceId()).toString())
                .isEqualTo(success.inferenceId());
        assertThatThrownBy(() -> service.analyze(
                "CNC-MILL-01",
                validFile("experiment.csv"),
                "failure-correlation"))
                .isInstanceOf(AnalyzeException.class);
    }

    private static MockMultipartFile validFile(String originalFilename) {
        return new MockMultipartFile("file", originalFilename, "text/csv", PAYLOAD);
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
                MODEL_VERSION,
                MLFLOW_RUN_ID);
    }

    private static void assertInvalidRequestHasGeneratedCorrelationId(ThrowingAction action) {
        assertThatThrownBy(action::run)
                .isInstanceOfSatisfying(AnalyzeException.class, exception -> {
                    assertThat(exception.errorCode())
                            .isEqualTo(AnalyzeErrorCode.INVALID_ANALYZE_REQUEST);
                    assertThat(UUID.fromString(exception.correlationId()).toString())
                            .isEqualTo(exception.correlationId());
                    assertThat(exception.upstreamStatus()).isNull();
                });
    }

    private static void assertLstmFailure(
            AnalyzeErrorCode expectedCode,
            Integer expectedUpstreamStatus,
            ThrowingAction action
    ) {
        assertThatThrownBy(action::run)
                .isInstanceOfSatisfying(AnalyzeException.class, exception -> {
                    assertThat(exception.errorCode()).isEqualTo(expectedCode);
                    assertThat(exception.correlationId()).isEqualTo("correlation");
                    assertThat(exception.upstreamStatus()).isEqualTo(expectedUpstreamStatus);
                    assertThat(exception.getCause()).isNotNull();
                });
    }

    @FunctionalInterface
    private interface ThrowingAction {
        void run() throws Exception;
    }
}

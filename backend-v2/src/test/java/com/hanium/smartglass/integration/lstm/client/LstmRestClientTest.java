package com.hanium.smartglass.integration.lstm.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import com.hanium.smartglass.integration.lstm.dto.LstmHealthResponse;
import com.hanium.smartglass.integration.lstm.dto.LstmPredictResponse;
import com.hanium.smartglass.integration.lstm.exception.LstmConnectivityException;
import com.hanium.smartglass.integration.lstm.exception.LstmHttpException;
import com.hanium.smartglass.integration.lstm.exception.LstmIntegrationException;
import com.hanium.smartglass.integration.lstm.exception.LstmInvalidResponseException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

class LstmRestClientTest {

    private static final String PREDICT_URL = "http://lstm.test/predict?method=mean";
    private static final String EXPERIMENT_CONTENT = "X_ActualPosition,Y_ActualPosition\n1.0,2.0\n";

    private MockRestServiceServer server;
    private LstmClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://lstm.test");
        server = MockRestServiceServer.bindTo(builder).build();
        client = new LstmRestClient(builder.build());
    }

    @Test
    void healthMapsSuccessfulResponse() {
        server.expect(once(), requestTo("http://lstm.test/health"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("""
                        {
                          "status": "ok",
                          "model_version": "1",
                          "mlflow_run_id": "56635df9337b486999f5ce135e1da466",
                          "future_field": "ignored"
                        }
                        """, MediaType.APPLICATION_JSON));

        LstmHealthResponse response = client.health();

        assertThat(response.status()).isEqualTo("ok");
        assertThat(response.modelVersion()).isEqualTo("1");
        assertThat(response.mlflowRunId()).isEqualTo("56635df9337b486999f5ce135e1da466");
        server.verify();
    }

    @Test
    void healthMapsNon2xxResponseToIntegrationException() {
        server.expect(once(), requestTo("http://lstm.test/health"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        assertThatThrownBy(client::health)
                .isInstanceOf(LstmIntegrationException.class)
                .isInstanceOfSatisfying(LstmHttpException.class,
                        exception -> assertThat(exception.statusCode()).isEqualTo(503));
        server.verify();
    }

    @Test
    void healthRejectsBodyMissingRequiredFields() {
        server.expect(once(), requestTo("http://lstm.test/health"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("""
                        {
                          "status": "ok"
                        }
                        """, MediaType.APPLICATION_JSON));

        assertThatThrownBy(client::health)
                .isInstanceOf(LstmInvalidResponseException.class);
        server.verify();
    }

    @Test
    void healthRejectsMalformedJsonBody() {
        server.expect(once(), requestTo("http://lstm.test/health"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("{", MediaType.APPLICATION_JSON));

        assertThatThrownBy(client::health)
                .isInstanceOf(LstmInvalidResponseException.class);
        server.verify();
    }

    @Test
    void healthRejectsEmptyBody() {
        server.expect(once(), requestTo("http://lstm.test/health"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("", MediaType.APPLICATION_JSON));

        assertThatThrownBy(client::health)
                .isInstanceOf(LstmInvalidResponseException.class);
        server.verify();
    }

    @Test
    void healthMapsNetworkFailureToConnectivityException() {
        server.expect(once(), requestTo("http://lstm.test/health"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withException(new IOException("simulated connection failure")));

        assertThatThrownBy(client::health)
                .isInstanceOf(LstmConnectivityException.class);
        server.verify();
    }

    @Test
    void predictPostsExperimentCsvAndMapsBadResponse() {
        Resource experimentCsv = experimentResource("experiment_06.csv");
        MultiValueMap<String, Object> expectedParts = new LinkedMultiValueMap<>();
        expectedParts.add("file", experimentCsv);

        server.expect(once(), requestTo(PREDICT_URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().contentTypeCompatibleWith(MediaType.MULTIPART_FORM_DATA))
                .andExpect(content().multipartData(expectedParts))
                .andExpect(request -> {
                    String body = ((MockClientHttpRequest) request)
                            .getBodyAsString(StandardCharsets.UTF_8);
                    assertThat(body).contains("name=\"file\"");
                    assertThat(body).contains("filename=\"experiment_06.csv\"");
                })
                .andRespond(withSuccess("""
                        {
                          "predicted_label": 1,
                          "predicted_label_text": "bad",
                          "score": 0.8583743572235107,
                          "threshold": 0.8566220998764038,
                          "method": "mean",
                          "feature_contributions": [
                            {
                              "feature": "X_CurrentFeedback",
                              "error": 1.0790601968765259,
                              "z_score": 4.183729648590088
                            },
                            {
                              "feature": "S_CurrentFeedback",
                              "error": 0.43243861198425293,
                              "z_score": 3.4530935287475586
                            },
                            {
                              "feature": "Y_CurrentFeedback",
                              "error": 1.0770478248596191,
                              "z_score": 3.091453790664673
                            }
                          ],
                          "guide": null,
                          "model_version": "1",
                          "mlflow_run_id": "56635df9337b486999f5ce135e1da466"
                        }
                        """, MediaType.APPLICATION_JSON));

        LstmPredictResponse response = client.predict(experimentCsv);

        assertThat(response.predictedLabel()).isEqualTo(1);
        assertThat(response.predictedLabelText()).isEqualTo("bad");
        assertThat(response.score()).isEqualTo(0.8583743572235107);
        assertThat(response.threshold()).isEqualTo(0.8566220998764038);
        assertThat(response.method()).isEqualTo("mean");
        assertThat(response.featureContributions()).hasSize(3);
        assertThat(response.featureContributions().getFirst().feature()).isEqualTo("X_CurrentFeedback");
        assertThat(response.featureContributions().getFirst().error()).isEqualTo(1.0790601968765259);
        assertThat(response.featureContributions().getFirst().zScore()).isEqualTo(4.183729648590088);
        assertThat(response.modelVersion()).isEqualTo("1");
        assertThat(response.mlflowRunId()).isEqualTo("56635df9337b486999f5ce135e1da466");
        server.verify();
    }

    @Test
    void predictMapsGoodResponseAndIgnoresGuideAndFutureFields() {
        expectSuccessfulPredict("""
                {
                  "predicted_label": 0,
                  "predicted_label_text": "good",
                  "score": 0.42013630270957947,
                  "threshold": 0.8566220998764038,
                  "method": "mean",
                  "feature_contributions": [],
                  "guide": {
                    "cause_estimate": "deprecated",
                    "recommended_actions": ["ignored"]
                  },
                  "model_version": "1",
                  "mlflow_run_id": "56635df9337b486999f5ce135e1da466",
                  "future_field": {
                    "nested": true
                  }
                }
                """);

        LstmPredictResponse response = client.predict(experimentResource("experiment_12.csv"));

        assertThat(response.predictedLabel()).isZero();
        assertThat(response.predictedLabelText()).isEqualTo("good");
        assertThat(response.score()).isEqualTo(0.42013630270957947);
        assertThat(response.method()).isEqualTo("mean");
        assertThat(response.featureContributions()).isEmpty();
        assertThat(response.modelVersion()).isEqualTo("1");
        assertThat(response.mlflowRunId()).isEqualTo("56635df9337b486999f5ce135e1da466");
        server.verify();
    }

    @Test
    void predictMapsHttp400AndPreservesStatusCode() {
        expectPredictStatus(HttpStatus.BAD_REQUEST);

        assertThatThrownBy(() -> client.predict(experimentResource("invalid.csv")))
                .isInstanceOf(LstmHttpException.class)
                .isInstanceOfSatisfying(LstmHttpException.class,
                        exception -> assertThat(exception.statusCode()).isEqualTo(400));
        server.verify();
    }

    @Test
    void predictMapsHttp503AndPreservesStatusCode() {
        expectPredictStatus(HttpStatus.SERVICE_UNAVAILABLE);

        assertThatThrownBy(() -> client.predict(experimentResource("experiment_06.csv")))
                .isInstanceOf(LstmHttpException.class)
                .isInstanceOfSatisfying(LstmHttpException.class,
                        exception -> assertThat(exception.statusCode()).isEqualTo(503));
        server.verify();
    }

    @Test
    void predictMapsNetworkFailureToConnectivityException() {
        server.expect(once(), requestTo(PREDICT_URL))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withException(new IOException("simulated connection failure")));

        assertThatThrownBy(() -> client.predict(experimentResource("experiment_06.csv")))
                .isInstanceOf(LstmConnectivityException.class);
        server.verify();
    }

    @Test
    void predictRejectsMalformedJsonBody() {
        expectSuccessfulPredict("{");

        assertThatThrownBy(() -> client.predict(experimentResource("experiment_06.csv")))
                .isInstanceOf(LstmInvalidResponseException.class);
        server.verify();
    }

    @Test
    void predictRejectsEmptyBody() {
        expectSuccessfulPredict("");

        assertThatThrownBy(() -> client.predict(experimentResource("experiment_06.csv")))
                .isInstanceOf(LstmInvalidResponseException.class);
        server.verify();
    }

    @Test
    void predictRejectsResponseMissingRequiredCoreField() {
        expectSuccessfulPredict("""
                {
                  "predicted_label_text": "bad",
                  "score": 0.8583743572235107,
                  "threshold": 0.8566220998764038,
                  "method": "mean",
                  "feature_contributions": [],
                  "model_version": "1",
                  "mlflow_run_id": "56635df9337b486999f5ce135e1da466"
                }
                """);

        assertThatThrownBy(() -> client.predict(experimentResource("experiment_06.csv")))
                .isInstanceOf(LstmInvalidResponseException.class);
        server.verify();
    }

    @Test
    void predictRejectsMismatchedNumericAndTextLabels() {
        expectSuccessfulPredict(validPredictResponse(0, "bad", "mean", "[]"));

        assertThatThrownBy(() -> client.predict(experimentResource("experiment_06.csv")))
                .isInstanceOf(LstmInvalidResponseException.class);
        server.verify();
    }

    @Test
    void predictRejectsNumericLabelOutsideBinaryContract() {
        expectSuccessfulPredict(validPredictResponse(2, "bad", "mean", "[]"));

        assertThatThrownBy(() -> client.predict(experimentResource("experiment_06.csv")))
                .isInstanceOf(LstmInvalidResponseException.class)
                .hasMessageContaining("predicted_label must be 0 or 1");
        server.verify();
    }

    @Test
    void predictRejectsBlankTextLabel() {
        expectSuccessfulPredict(validPredictResponse(1, " ", "mean", "[]"));

        assertThatThrownBy(() -> client.predict(experimentResource("experiment_06.csv")))
                .isInstanceOf(LstmInvalidResponseException.class)
                .hasMessageContaining("predicted_label_text must be good or bad");
        server.verify();
    }

    @Test
    void predictRejectsNonFiniteScore() {
        String responseBody = validPredictResponse(1, "bad", "mean", "[]")
                .replace("\"score\": 0.8583743572235107", "\"score\": 1e400");
        expectSuccessfulPredict(responseBody);

        assertThatThrownBy(() -> client.predict(experimentResource("experiment_06.csv")))
                .isInstanceOf(LstmInvalidResponseException.class)
                .hasMessageContaining("score must be finite");
        server.verify();
    }

    @Test
    void predictRejectsNonFiniteThreshold() {
        String responseBody = validPredictResponse(1, "bad", "mean", "[]")
                .replace("\"threshold\": 0.8566220998764038", "\"threshold\": 1e400");
        expectSuccessfulPredict(responseBody);

        assertThatThrownBy(() -> client.predict(experimentResource("experiment_06.csv")))
                .isInstanceOf(LstmInvalidResponseException.class)
                .hasMessageContaining("threshold must be finite");
        server.verify();
    }

    @Test
    void predictRejectsUnsupportedResponseMethod() {
        expectSuccessfulPredict(validPredictResponse(1, "bad", "max", "[]"));

        assertThatThrownBy(() -> client.predict(experimentResource("experiment_06.csv")))
                .isInstanceOf(LstmInvalidResponseException.class);
        server.verify();
    }

    @Test
    void predictRejectsMoreThanFortyContributions() {
        String contributions = IntStream.rangeClosed(1, 41)
                .mapToObj(index -> """
                        {"feature":"Feature%s","error":1.0,"z_score":2.0}
                        """.formatted(index).strip())
                .collect(Collectors.joining(","));
        expectSuccessfulPredict(validPredictResponse(1, "bad", "mean", "[" + contributions + "]"));

        assertThatThrownBy(() -> client.predict(experimentResource("experiment_06.csv")))
                .isInstanceOf(LstmInvalidResponseException.class);
        server.verify();
    }

    @Test
    void predictRejectsSystemInertiaContribution() {
        expectSuccessfulPredict(validPredictResponse(1, "bad", "mean", """
                [
                  {"feature":"S_SystemInertia","error":1.0,"z_score":2.0}
                ]
                """));

        assertThatThrownBy(() -> client.predict(experimentResource("experiment_06.csv")))
                .isInstanceOf(LstmInvalidResponseException.class);
        server.verify();
    }

    @Test
    void predictRejectsNullContributions() {
        expectSuccessfulPredict(validPredictResponse(1, "bad", "mean", "null"));

        assertThatThrownBy(() -> client.predict(experimentResource("experiment_06.csv")))
                .isInstanceOf(LstmInvalidResponseException.class)
                .hasMessageContaining("feature_contributions must not be null");
        server.verify();
    }

    @Test
    void predictRejectsContributionMissingFeature() {
        expectSuccessfulPredict(validPredictResponse(1, "bad", "mean", """
                [{"error":1.0,"z_score":2.0}]
                """));

        assertThatThrownBy(() -> client.predict(experimentResource("experiment_06.csv")))
                .isInstanceOf(LstmInvalidResponseException.class);
        server.verify();
    }

    @Test
    void predictRejectsContributionMissingError() {
        expectSuccessfulPredict(validPredictResponse(1, "bad", "mean", """
                [{"feature":"X_CurrentFeedback","z_score":2.0}]
                """));

        assertThatThrownBy(() -> client.predict(experimentResource("experiment_06.csv")))
                .isInstanceOf(LstmInvalidResponseException.class);
        server.verify();
    }

    @Test
    void predictRejectsContributionMissingZScore() {
        expectSuccessfulPredict(validPredictResponse(1, "bad", "mean", """
                [{"feature":"X_CurrentFeedback","error":1.0}]
                """));

        assertThatThrownBy(() -> client.predict(experimentResource("experiment_06.csv")))
                .isInstanceOf(LstmInvalidResponseException.class);
        server.verify();
    }

    @Test
    void predictRejectsNullContributionItem() {
        expectSuccessfulPredict(validPredictResponse(1, "bad", "mean", "[null]"));

        assertThatThrownBy(() -> client.predict(experimentResource("experiment_06.csv")))
                .isInstanceOf(LstmInvalidResponseException.class);
        server.verify();
    }

    @Test
    void predictRejectsBlankModelVersion() {
        String responseBody = validPredictResponse(1, "bad", "mean", "[]")
                .replace("\"model_version\": \"1\"", "\"model_version\": \" \"");
        expectSuccessfulPredict(responseBody);

        assertThatThrownBy(() -> client.predict(experimentResource("experiment_06.csv")))
                .isInstanceOf(LstmInvalidResponseException.class)
                .hasMessageContaining("model_version must not be blank");
        server.verify();
    }

    @Test
    void predictRejectsBlankMlflowRunId() {
        String responseBody = validPredictResponse(1, "bad", "mean", "[]")
                .replace(
                        "\"mlflow_run_id\": \"56635df9337b486999f5ce135e1da466\"",
                        "\"mlflow_run_id\": \" \"");
        expectSuccessfulPredict(responseBody);

        assertThatThrownBy(() -> client.predict(experimentResource("experiment_06.csv")))
                .isInstanceOf(LstmInvalidResponseException.class)
                .hasMessageContaining("mlflow_run_id must not be blank");
        server.verify();
    }

    @Test
    void predictRejectsNullResourceBeforeSendingRequest() {
        assertThatThrownBy(() -> client.predict(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must not be null");
        server.verify();
    }

    @Test
    void predictRejectsResourceWithoutFilenameBeforeSendingRequest() {
        Resource resourceWithoutFilename = new ByteArrayResource(EXPERIMENT_CONTENT.getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> client.predict(resourceWithoutFilename))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must have a filename");
        server.verify();
    }

    private void expectSuccessfulPredict(String responseBody) {
        server.expect(once(), requestTo(PREDICT_URL))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess(responseBody, MediaType.APPLICATION_JSON));
    }

    private void expectPredictStatus(HttpStatus status) {
        server.expect(once(), requestTo(PREDICT_URL))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withStatus(status));
    }

    private static Resource experimentResource(String filename) {
        return new ByteArrayResource(EXPERIMENT_CONTENT.getBytes(StandardCharsets.UTF_8)) {
            @Override
            public String getFilename() {
                return filename;
            }
        };
    }

    private static String validPredictResponse(
            int predictedLabel,
            String predictedLabelText,
            String method,
            String contributions
    ) {
        return """
                {
                  "predicted_label": %s,
                  "predicted_label_text": "%s",
                  "score": 0.8583743572235107,
                  "threshold": 0.8566220998764038,
                  "method": "%s",
                  "feature_contributions": %s,
                  "model_version": "1",
                  "mlflow_run_id": "56635df9337b486999f5ce135e1da466"
                }
                """.formatted(predictedLabel, predictedLabelText, method, contributions);
    }
}

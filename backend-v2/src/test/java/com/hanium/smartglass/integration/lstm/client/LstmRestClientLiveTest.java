package com.hanium.smartglass.integration.lstm.client;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;

import com.hanium.smartglass.integration.lstm.dto.LstmPredictResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.web.client.RestClient;

@EnabledIfEnvironmentVariable(named = "LSTM_LIVE_TEST", matches = "(?i)true")
class LstmRestClientLiveTest {

    @Test
    void normalFixtureReturnsGoodWithModelTrace() {
        LstmPredictResponse response = liveClient().predict(fixture("LSTM_NORMAL_FIXTURE"));

        assertLiveContract(response, 0, "good");
    }

    @Test
    void anomalyFixtureReturnsBadWithModelTrace() {
        LstmPredictResponse response = liveClient().predict(fixture("LSTM_ANOMALY_FIXTURE"));

        assertLiveContract(response, 1, "bad");
    }

    private static LstmClient liveClient() {
        String baseUrl = requiredEnvironmentVariable("LSTM_LIVE_BASE_URL");
        return new LstmRestClient(RestClient.builder().baseUrl(baseUrl).build());
    }

    private static Resource fixture(String environmentVariable) {
        Path path = Path.of(requiredEnvironmentVariable(environmentVariable));
        assertThat(path)
                .as("%s must point to a readable external CSV fixture", environmentVariable)
                .isRegularFile()
                .isReadable();
        return new FileSystemResource(path);
    }

    private static String requiredEnvironmentVariable(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(name + " must be set when LSTM_LIVE_TEST=true");
        }
        return value;
    }

    private static void assertLiveContract(
            LstmPredictResponse response,
            int expectedLabel,
            String expectedLabelText
    ) {
        assertThat(response.predictedLabel()).isEqualTo(expectedLabel);
        assertThat(response.predictedLabelText()).isEqualTo(expectedLabelText);
        assertThat(response.method()).isEqualTo("mean");
        assertThat(response.modelVersion()).isNotBlank();
        assertThat(response.mlflowRunId()).isNotBlank();
        assertThat(response.featureContributions()).hasSizeLessThanOrEqualTo(40);
        assertThat(response.featureContributions())
                .noneMatch(contribution -> "S_SystemInertia".equals(contribution.feature()));
    }
}

package com.hanium.smartglass.integration.simulation.config;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.URI;
import java.time.Duration;
import java.util.Arrays;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.io.ClassPathResource;

class SimulationPropertiesTest {

    private static final String TEST_TOKEN = "slice-2b-properties-test-token";

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(SimulationClientConfig.class);

    @Test
    void bindsFrozenDefaultsWhenEnabled() {
        enabledContext().run(context -> {
            assertThat(context).hasNotFailed();

            SimulationProperties properties = context.getBean(SimulationProperties.class);
            assertThat(properties.enabled()).isTrue();
            assertThat(properties.baseUrl()).isEqualTo(URI.create("http://127.0.0.1:8900"));
            assertThat(properties.serviceToken()).isEqualTo(TEST_TOKEN);
            assertThat(properties.connectTimeout()).isEqualTo(Duration.ofSeconds(5));
            assertThat(properties.readTimeout()).isEqualTo(Duration.ofSeconds(35));
        });
    }

    @Test
    void approvedEnvironmentAliasesOverrideDefaults() {
        enabledContext()
                .withPropertyValues(
                        "SIMULATION_BASE_URL=http://127.0.0.1:18900",
                        "SIMULATION_CONNECT_TIMEOUT=250ms",
                        "SIMULATION_READ_TIMEOUT=750ms")
                .run(context -> {
                    assertThat(context).hasNotFailed();

                    SimulationProperties properties = context.getBean(SimulationProperties.class);
                    assertThat(properties.baseUrl()).isEqualTo(URI.create("http://127.0.0.1:18900"));
                    assertThat(properties.connectTimeout()).isEqualTo(Duration.ofMillis(250));
                    assertThat(properties.readTimeout()).isEqualTo(Duration.ofMillis(750));
                });
    }

    @Test
    void enabledWithoutServiceTokenFailsStartup() {
        contextRunner
                .withPropertyValues("SIMULATION_ENABLED=true")
                .run(context -> assertInvalidConfiguration(
                        context,
                        "service-token must be configured when simulation is enabled"));
    }

    @Test
    void enabledWithEmptyServiceTokenFailsStartup() {
        contextRunner
                .withPropertyValues(
                        "SIMULATION_ENABLED=true",
                        "SIMULATION_SERVICE_TOKEN=")
                .run(context -> assertInvalidConfiguration(
                        context,
                        "service-token must be configured when simulation is enabled"));
    }

    @Test
    void enabledWithWhitespaceOnlyServiceTokenFailsStartup() {
        contextRunner
                .withPropertyValues(
                        "SIMULATION_ENABLED=true",
                        "SIMULATION_SERVICE_TOKEN=   ")
                .run(context -> assertInvalidConfiguration(
                        context,
                        "service-token must be configured when simulation is enabled"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "relative/path", "http:///missing-host", "ftp://simulation.test"})
    void rejectsInvalidBaseUrl(String baseUrl) {
        enabledContext()
                .withPropertyValues("SIMULATION_BASE_URL=" + baseUrl)
                .run(context -> assertInvalidConfiguration(
                        context,
                        "base-url must be an absolute HTTP(S) URL with a host"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0s", "-1s", "500us"})
    void rejectsInvalidConnectTimeout(String connectTimeout) {
        enabledContext()
                .withPropertyValues("SIMULATION_CONNECT_TIMEOUT=" + connectTimeout)
                .run(context -> assertInvalidConfiguration(context, "connect-timeout"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0s", "-1s", "500us"})
    void rejectsInvalidReadTimeout(String readTimeout) {
        enabledContext()
                .withPropertyValues("SIMULATION_READ_TIMEOUT=" + readTimeout)
                .run(context -> assertInvalidConfiguration(context, "read-timeout"));
    }

    @ParameterizedTest
    @MethodSource("invalidTimeoutRelations")
    void rejectsInvalidTimeoutRelation(String connectTimeout, String readTimeout) {
        enabledContext()
                .withPropertyValues(
                        "SIMULATION_CONNECT_TIMEOUT=" + connectTimeout,
                        "SIMULATION_READ_TIMEOUT=" + readTimeout)
                .run(context -> assertInvalidConfiguration(
                        context,
                        "connect-timeout must be less than read-timeout"));
    }

    @Test
    void validationFailureDoesNotEchoConfiguredServiceToken() {
        enabledContext()
                .withPropertyValues("SIMULATION_READ_TIMEOUT=0s")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(stackTrace(context.getStartupFailure())).doesNotContain(TEST_TOKEN);
                });
    }

    @Test
    void propertiesClassDoesNotDeclareToString() {
        assertThat(Arrays.stream(SimulationProperties.class.getDeclaredMethods())
                .map(method -> method.getName()))
                .doesNotContain("toString");
    }

    @Test
    void committedPropertiesContainsOnlyEmptyServiceTokenFallback() throws IOException {
        ClassPathResource resource = new ClassPathResource("application.properties");
        String applicationProperties;
        try (var input = resource.getInputStream()) {
            applicationProperties = new String(input.readAllBytes(), UTF_8);
        }

        assertThat(applicationProperties)
                .contains("app.integrations.simulation.service-token=${SIMULATION_SERVICE_TOKEN:}")
                .doesNotContain(TEST_TOKEN);
    }

    private ApplicationContextRunner enabledContext() {
        return contextRunner.withPropertyValues(
                "SIMULATION_ENABLED=true",
                "SIMULATION_SERVICE_TOKEN=" + TEST_TOKEN);
    }

    private static void assertInvalidConfiguration(
            org.springframework.boot.test.context.assertj.AssertableApplicationContext context,
            String expectedMessage
    ) {
        assertThat(context).hasFailed();
        assertThat(context.getStartupFailure()).hasStackTraceContaining(expectedMessage);
    }

    private static String stackTrace(Throwable throwable) {
        StringWriter output = new StringWriter();
        throwable.printStackTrace(new PrintWriter(output));
        return output.toString();
    }

    private static Stream<Arguments> invalidTimeoutRelations() {
        return Stream.of(
                Arguments.of("5s", "5s"),
                Arguments.of("6s", "5s"));
    }
}

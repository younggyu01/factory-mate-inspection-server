package com.hanium.smartglass.integration.simulation.config;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;

import com.hanium.smartglass.application.simulation.model.InspectionTarget;
import com.hanium.smartglass.application.simulation.model.SceneCondition;
import com.hanium.smartglass.application.simulation.model.SimulationRequest;
import com.hanium.smartglass.application.simulation.model.SimulationResult;
import com.hanium.smartglass.application.simulation.model.SimulationRobotType;
import com.hanium.smartglass.application.simulation.model.SimulationScenarioType;
import com.hanium.smartglass.application.simulation.model.SimulationSceneVersion;
import com.hanium.smartglass.application.simulation.port.out.SimulationPort;
import com.hanium.smartglass.application.simulation.port.out.SimulationPortException;
import com.hanium.smartglass.application.simulation.port.out.SimulationPortFailure;
import com.hanium.smartglass.integration.lstm.config.LstmClientConfig;
import com.hanium.smartglass.integration.simulation.client.SimulationRestClient;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

class SimulationClientConfigTest {

    private static final String TEST_TOKEN = "slice-2b-runtime-test-token";
    private static final UUID SIMULATION_RUN_ID = UUID.fromString("5c7839cb-95f2-40eb-a8b1-c1c124229d86");
    private static final String SIMULATION_PATH = "/internal/v1/simulation-runs";

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(SimulationClientConfig.class);

    @Test
    void defaultDisabledPreservesContextWithoutSimulationBeans() {
        contextRunner.run(context -> {
            assertThat(context).hasNotFailed();
            assertSimulationBeansAbsent(context);
        });
    }

    @Test
    void explicitDisabledPreservesContextWithoutSimulationBeans() {
        contextRunner
                .withPropertyValues("SIMULATION_ENABLED=false")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertSimulationBeansAbsent(context);
                });
    }

    @Test
    void enabledWithValidConfigurationCreatesExactBeanGraphWithoutAdapterCall() {
        enabledContext().run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(SimulationProperties.class);
            assertThat(context).hasBean("simulationHttpClient");
            assertThat(context).hasBean("simulationClientHttpRequestFactory");
            assertThat(context).hasBean("simulationApiRestClient");
            assertThat(context).hasBean("simulationRestClient");
            assertThat(context).hasSingleBean(SimulationPort.class);

            SimulationRestClient restClient = context.getBean(SimulationRestClient.class);
            assertThat(context.getBeansOfType(SimulationPort.class))
                    .containsOnlyKeys("simulationRestClient")
                    .containsValue(restClient);
            assertThat(context.getBean(SimulationPort.class)).isSameAs(restClient);
        });
    }

    @Test
    void lstmAndSimulationRestClientsCoexistWithExplicitNames() {
        enabledContext()
                .withUserConfiguration(LstmClientConfig.class)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBeansOfType(RestClient.class))
                            .containsOnlyKeys("lstmApiRestClient", "simulationApiRestClient");
                    assertThat(context).hasSingleBean(SimulationPort.class);
                });
    }

    @Test
    void configuredConnectTimeoutIsAppliedToJdkHttpClient() {
        enabledContext()
                .withPropertyValues(
                        "SIMULATION_CONNECT_TIMEOUT=321ms",
                        "SIMULATION_READ_TIMEOUT=1s")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    HttpClient httpClient = context.getBean("simulationHttpClient", HttpClient.class);
                    assertThat(httpClient.connectTimeout()).contains(Duration.ofMillis(321));
                });
    }

    @Test
    @Timeout(value = 5, unit = SECONDS)
    void beanWiredClientUsesConfiguredBaseUrlRelativePathAndBearerToken() throws IOException {
        AtomicReference<String> requestPath = new AtomicReference<>();
        AtomicReference<String> authorization = new AtomicReference<>();
        CountDownLatch requestReceived = new CountDownLatch(1);
        HttpServer server = loopbackServer(exchange -> {
            requestPath.set(exchange.getRequestURI().getPath());
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            exchange.getRequestBody().readAllBytes();
            byte[] response = completedResponse().getBytes(UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
            requestReceived.countDown();
        });

        try {
            enabledContext()
                    .withPropertyValues("SIMULATION_BASE_URL=" + baseUrl(server))
                    .run(context -> {
                        assertThat(context).hasNotFailed();
                        SimulationResult result = context.getBean(SimulationPort.class).simulate(request());

                        assertThat(result.simulationRunId()).isEqualTo(SIMULATION_RUN_ID);
                        assertThat(requestReceived.await(1, SECONDS)).isTrue();
                        assertThat(requestPath).hasValue(SIMULATION_PATH);
                        assertThat(authorization).hasValue("Bearer " + TEST_TOKEN);
                    });
        } finally {
            server.stop(0);
        }
    }

    @Test
    @Timeout(value = 5, unit = SECONDS)
    void configuredShortReadTimeoutIsAppliedBehaviorally() throws IOException {
        CountDownLatch requestReceived = new CountDownLatch(1);
        CountDownLatch releaseResponse = new CountDownLatch(1);
        HttpServer server = loopbackServer(exchange -> {
            requestReceived.countDown();
            try {
                releaseResponse.await(2, SECONDS);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            } finally {
                exchange.close();
            }
        });

        try {
            enabledContext()
                    .withPropertyValues(
                            "SIMULATION_BASE_URL=" + baseUrl(server),
                            "SIMULATION_CONNECT_TIMEOUT=100ms",
                            "SIMULATION_READ_TIMEOUT=250ms")
                    .run(context -> {
                        assertThat(context).hasNotFailed();

                        assertThatThrownBy(() -> context.getBean(SimulationPort.class).simulate(request()))
                                .isExactlyInstanceOf(SimulationPortException.class)
                                .isInstanceOfSatisfying(
                                        SimulationPortException.class,
                                        exception -> assertThat(exception.failure())
                                                .isEqualTo(SimulationPortFailure.TIMEOUT));
                        assertThat(requestReceived.await(1, SECONDS)).isTrue();
                    });
        } finally {
            releaseResponse.countDown();
            server.stop(0);
        }
    }

    private ApplicationContextRunner enabledContext() {
        return contextRunner.withPropertyValues(
                "SIMULATION_ENABLED=true",
                "SIMULATION_SERVICE_TOKEN=" + TEST_TOKEN);
    }

    private static void assertSimulationBeansAbsent(AssertableApplicationContext context) {
        assertThat(context).doesNotHaveBean(SimulationProperties.class);
        assertThat(context).doesNotHaveBean("simulationHttpClient");
        assertThat(context).doesNotHaveBean("simulationClientHttpRequestFactory");
        assertThat(context).doesNotHaveBean("simulationApiRestClient");
        assertThat(context).doesNotHaveBean(SimulationRestClient.class);
        assertThat(context).doesNotHaveBean(SimulationPort.class);
    }

    private static HttpServer loopbackServer(com.sun.net.httpserver.HttpHandler handler) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(SIMULATION_PATH, handler);
        server.start();
        return server;
    }

    private static String baseUrl(HttpServer server) {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private static SimulationRequest request() {
        return new SimulationRequest(
                SIMULATION_RUN_ID,
                "correlation-42",
                "CNC-MILL-01",
                SimulationScenarioType.CNC_SPINDLE_INSPECTION,
                SimulationSceneVersion.CNC_CELL_V1,
                SimulationRobotType.UR10E,
                InspectionTarget.SPINDLE_AREA,
                SceneCondition.NOMINAL);
    }

    private static String completedResponse() {
        return """
                {
                  "simulationRunId": "5c7839cb-95f2-40eb-a8b1-c1c124229d86",
                  "correlationId": "correlation-42",
                  "scenarioType": "CNC_SPINDLE_INSPECTION",
                  "sceneVersion": "CNC_CELL_V1",
                  "robotType": "UR10E",
                  "inspectionTarget": "SPINDLE_AREA",
                  "status": "COMPLETED",
                  "initialStateCollisionFree": true,
                  "targetStateCollisionFree": true,
                  "planningSucceeded": true,
                  "executionStatus": "COMPLETED",
                  "targetReached": true,
                  "trajectoryDurationSeconds": 12.5,
                  "failureCode": null
                }
                """;
    }
}

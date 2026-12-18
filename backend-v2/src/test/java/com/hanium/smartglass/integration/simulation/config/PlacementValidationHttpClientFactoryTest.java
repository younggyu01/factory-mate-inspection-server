package com.hanium.smartglass.integration.simulation.config;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.GZIPOutputStream;

import com.hanium.smartglass.BackendV2Application;
import com.hanium.smartglass.application.simulation.model.*;
import com.hanium.smartglass.application.simulation.port.out.*;
import com.hanium.smartglass.integration.simulation.client.PlacementValidationRestClient;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.json.JsonMapper;

/** Loopback only. Every response is SYNTHETIC_CONTRACT_TEST_ONLY, never Worker evidence. */
@Timeout(15)
class PlacementValidationHttpClientFactoryTest {
    private static final String TOKEN = "SYNTHETIC_SERVICE_SENTINEL";
    private static final String SECRET_BODY = "SYNTHETIC_ERROR_BODY_SENTINEL";
    private static final String ENDPOINT = "/internal/v2/state-validations";

    @ParameterizedTest
    @ValueSource(strings = {"relative", "ftp://example.test", "http:/missing", "http://user:pass@example.test",
            "http://example.test?x=1", "http://example.test#fragment", "http://example.test/other",
            "http://example.test/%2f", "http://example.test:8226", "http://example.test:0", "http://example.test:65536"})
    void rejectsUnsafeServerOwnedBaseUri(String uri) {
        var failure = assertThrows(IllegalArgumentException.class,
                () -> PlacementValidationHttpClientFactory.create(URI.create(uri), TOKEN));
        assertFalse(failure.toString().contains(uri));
        assertNull(failure.getCause());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "synthetic\rvalue", "synthetic\nvalue"})
    void rejectsUnsafeTokenWithoutEcho(String token) {
        var failure = assertThrows(IllegalArgumentException.class,
                () -> PlacementValidationHttpClientFactory.create(URI.create("http://127.0.0.1"), token));
        assertEquals("Invalid placement service token configuration", failure.getMessage());
        assertNull(failure.getCause());
    }

    @Test
    void rejectsNullUriAndInvalidTimeoutsBeforeAllocatingTransport() {
        assertThrows(IllegalArgumentException.class, () -> PlacementValidationHttpClientFactory.create(null, TOKEN));
        for (Duration invalid : new Duration[] {null, Duration.ZERO, Duration.ofNanos(1), Duration.ofMillis(-1),
                Duration.ofSeconds(Long.MAX_VALUE)}) {
            assertThrows(IllegalArgumentException.class, () -> PlacementValidationHttpClientFactory.create(
                    URI.create("http://127.0.0.1"), TOKEN, invalid, Duration.ofSeconds(2)));
            assertThrows(IllegalArgumentException.class, () -> PlacementValidationHttpClientFactory.create(
                    URI.create("http://127.0.0.1"), TOKEN, Duration.ofMillis(1), invalid));
        }
        assertThrows(IllegalArgumentException.class, () -> PlacementValidationHttpClientFactory.create(
                URI.create("http://127.0.0.1"), TOKEN, Duration.ofSeconds(2), Duration.ofSeconds(2)));
    }

    @Test
    void defaultTopologyAndHttpOwnershipAreExplicit() throws Exception {
        HttpClient http;
        ExecutorService executor;
        try (var client = PlacementValidationHttpClientFactory.create(URI.create("https://example.test/"), TOKEN)) {
            Object rest = ReflectionTestUtils.getField(client, "restClient");
            var factory = (JdkClientHttpRequestFactory) ReflectionTestUtils.getField(rest, "clientRequestFactory");
            assertNotNull(factory);
            assertEquals(false, ReflectionTestUtils.getField(factory, "compression"));
            assertEquals(Duration.ofSeconds(35), ReflectionTestUtils.getField(factory, "readTimeout"));
            http = (HttpClient) ReflectionTestUtils.getField(factory, "httpClient");
            assertNotNull(http);
            assertEquals(Duration.ofSeconds(5), http.connectTimeout().orElseThrow());
            assertEquals(HttpClient.Redirect.NEVER, http.followRedirects());
            assertTrue(http.authenticator().isEmpty());
            assertTrue(http.cookieHandler().isEmpty());
            assertEquals(java.net.Proxy.NO_PROXY, http.proxy().orElseThrow().select(URI.create("http://example.test")).getFirst());
            executor = (ExecutorService) http.executor().orElseThrow();
        }
        assertTrue(http.isTerminated());
        assertTrue(executor.isTerminated());
    }

    @ParameterizedTest
    @ValueSource(strings = {"matched_nominal", "nominal_approved"})
    void realJdkPostPreservesExactEightHeadersAndMatchedOrMismatch(String fixture) throws Exception {
        byte[] body = raw(fixture);
        var recorded = new AtomicReference<RequestRecord>();
        try (var server = new LocalServer(exchange -> {
            recorded.set(new RequestRecord(exchange.getRequestMethod(), exchange.getRequestURI().toString(),
                    exchange.getRequestHeaders(), exchange.getRequestBody().readAllBytes()));
            send(exchange, 200, body, body.length);
        }); var client = PlacementValidationHttpClientFactory.create(server.uri(), TOKEN)) {
            var result = client.validate(request());
            assertEquals(fixture.equals("matched_nominal") ? "MATCHED" : "MISMATCH", result.validationOutcome());
            assertEquals("synthetic-evidence-only", result.evidenceRef());
            assertEquals(1, server.count.get());
            var sent = recorded.get();
            assertEquals("POST", sent.method());
            assertEquals(ENDPOINT, sent.path());
            assertEquals("Bearer " + TOKEN, sent.headers().getFirst("Authorization"));
            assertEquals("application/json", sent.headers().getFirst("Content-Type"));
            assertEquals("application/json", sent.headers().getFirst("Accept"));
            assertEquals("identity", sent.headers().getFirst("Accept-Encoding"));
            assertNull(sent.headers().getFirst("Cookie"));
            assertNull(sent.headers().getFirst("X-CSRF-TOKEN"));
            var n = JsonMapper.builder().build().readTree(sent.body());
            assertEquals(Set.of("simulationRunId", "correlationId", "equipmentId", "scenarioType", "sceneVersion",
                    "robotType", "inspectionTarget", "sceneCondition"), new HashSet<>(n.propertyNames()));
            assertEquals(request().simulationRunId().toString(), n.get("simulationRunId").stringValue());
            assertEquals(request().correlationId(), n.get("correlationId").stringValue());
            assertEquals(request().equipmentId(), n.get("equipmentId").stringValue());
            assertEquals("NOMINAL", n.get("sceneCondition").stringValue());
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {201, 202, 204, 302, 307, 308, 401, 403, 404, 415, 422, 429, 500, 503, 504})
    void statusIsTerminalOneRequestAndRedirectNeverReachesOtherOrigin(int status) throws Exception {
        try (var target = new LocalServer(exchange -> send(exchange, 200, raw("matched_nominal"), 0));
                var origin = new LocalServer(exchange -> {
                    exchange.getResponseHeaders().set("Location", target.uri().resolve(ENDPOINT).toString());
                    send(exchange, status, SECRET_BODY.getBytes(UTF_8), status == 204 ? -1 : 0);
                }); var client = PlacementValidationHttpClientFactory.create(origin.uri(), TOKEN)) {
            var failure = failure(client, status == 503 ? SimulationPortFailure.UNAVAILABLE
                    : status == 504 ? SimulationPortFailure.TIMEOUT
                    : status < 300 ? SimulationPortFailure.INVALID_RESPONSE : SimulationPortFailure.UPSTREAM_ERROR);
            assertEquals(status, failure.upstreamStatus());
            assertEquals(1, origin.count.get());
            assertEquals(0, target.count.get()); // No service bearer can be sent to this origin.
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {65536, 65537})
    void actualChunkedBodyIsBounded(int size) throws Exception {
        byte[] body = raw(size == 65536 ? "size_exact_limit" : "size_over_limit");
        assertEquals(size, body.length);
        try (var server = new LocalServer(exchange -> send(exchange, 200, body, 0));
                var client = PlacementValidationHttpClientFactory.create(server.uri(), TOKEN)) {
            if (size == 65536) {
                assertEquals("MATCHED", client.validate(request()).validationOutcome());
            } else {
                failure(client, SimulationPortFailure.INVALID_RESPONSE);
            }
            assertEquals(1, server.count.get());
        }
    }

    @Test
    void automaticGzipDecompressionIsDisabledOnActualFactory() throws Exception {
        var bytes = new ByteArrayOutputStream();
        try (var gzip = new GZIPOutputStream(bytes)) { gzip.write(raw("matched_nominal")); }
        try (var server = new LocalServer(exchange -> {
            exchange.getResponseHeaders().set("Content-Encoding", "gzip");
            send(exchange, 200, bytes.toByteArray(), bytes.size());
        }); var client = PlacementValidationHttpClientFactory.create(server.uri(), TOKEN)) {
            failure(client, SimulationPortFailure.INVALID_RESPONSE);
            assertEquals(1, server.count.get());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void headerAndBodyTimeoutsAreTerminalAndLateResponseCannotBecomeSuccess(boolean sendHeaders) throws Exception {
        var arrived = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var finished = new CountDownLatch(1);
        byte[] body = raw("matched_nominal");
        ExecutorService caller = Executors.newSingleThreadExecutor();
        try (var server = new LocalServer(exchange -> {
            try {
                if (sendHeaders) {
                    exchange.getResponseHeaders().set("Content-Type", "application/json");
                    exchange.sendResponseHeaders(200, body.length);
                    exchange.getResponseBody().write(body, 0, 1);
                    exchange.getResponseBody().flush();
                }
                arrived.countDown();
                if (!release.await(5, SECONDS)) { throw new AssertionError("Test release deadline exceeded"); }
                if (sendHeaders) {
                    exchange.getResponseBody().write(body, 1, body.length - 1);
                } else {
                    send(exchange, 200, body, body.length);
                }
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            } catch (IOException expectedAfterCancellation) {
                // The client has already closed; a late server write is not a result.
            } finally {
                finished.countDown();
            }
        }); var client = PlacementValidationHttpClientFactory.create(server.uri(), TOKEN,
                Duration.ofMillis(200), Duration.ofMillis(1500))) {
            try {
                var call = caller.submit(() -> failure(client, SimulationPortFailure.TIMEOUT));
                assertTrue(arrived.await(3, SECONDS));
                var terminal = call.get(4, SECONDS);
                release.countDown();
                assertTrue(finished.await(2, SECONDS));
                assertSame(terminal, call.get(1, SECONDS));
                assertEquals(1, server.count.get());
            } finally {
                release.countDown();
            }
        } finally {
            release.countDown();
            caller.shutdownNow();
            assertTrue(caller.awaitTermination(3, SECONDS));
        }
    }

    @Test
    void realConnectionRefusalIsUnavailableWithoutRawCause() throws Exception {
        URI unused;
        try (var server = new LocalServer(exchange -> {})) { unused = server.uri(); }
        try (var client = PlacementValidationHttpClientFactory.create(unused, TOKEN,
                Duration.ofMillis(200), Duration.ofSeconds(2))) {
            failure(client, SimulationPortFailure.UNAVAILABLE);
        }
    }

    @Test
    void actualInterruptionIsPreservedAndOwnedResourcesTerminate() throws Exception {
        var arrived = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var outcome = new AtomicReference<Throwable>();
        var interrupted = new AtomicReference<Boolean>();
        try (var server = new LocalServer(exchange -> {
            arrived.countDown();
            try { assertTrue(release.await(5, SECONDS)); }
            catch (InterruptedException exception) { Thread.currentThread().interrupt(); }
        }); var client = PlacementValidationHttpClientFactory.create(server.uri(), TOKEN)) {
            Thread thread = new Thread(() -> {
                try { failure(client, SimulationPortFailure.UNAVAILABLE); }
                catch (Throwable exception) { outcome.set(exception); }
                finally { interrupted.set(Thread.currentThread().isInterrupted()); }
            });
            try {
                thread.start();
                assertTrue(arrived.await(3, SECONDS));
                thread.interrupt();
                thread.join(3000);
                assertFalse(thread.isAlive());
                assertNull(outcome.get());
                assertEquals(Boolean.TRUE, interrupted.get());
            } finally {
                release.countDown();
                thread.interrupt();
                thread.join(3000);
            }
        }
    }

    @Test
    void existingApplicationDoesNotAutoRegisterPlacementBeansOrRoute() {
        new WebApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withUserConfiguration(BackendV2Application.class)
                .run(context -> {
                    assertNull(context.getStartupFailure());
                    assertTrue(context.getBeansOfType(PlacementValidationPort.class).isEmpty());
                    assertTrue(context.getBeansOfType(PlacementValidationRestClient.class).isEmpty());
                    assertTrue(context.getBeansOfType(PlacementValidationHttpClientFactory.class).isEmpty());
                    assertEquals("false", context.getEnvironment().getProperty("app.integrations.simulation.enabled"));
                    var mapping = context.getBean("requestMappingHandlerMapping", RequestMappingHandlerMapping.class);
                    assertTrue(mapping.getHandlerMethods().keySet().stream()
                            .flatMap(info -> info.getPatternValues().stream()).noneMatch(p -> p.contains("/internal/v2")));
                });
    }

    private static SimulationPortException failure(PlacementValidationRestClient client, SimulationPortFailure expected) {
        var failure = assertThrows(SimulationPortException.class, () -> client.validate(request()));
        assertEquals(expected, failure.failure());
        assertNull(failure.getCause());
        assertEquals(0, failure.getSuppressed().length);
        assertFalse(failure.toString().contains(TOKEN));
        assertFalse(failure.toString().contains(SECRET_BODY));
        return failure;
    }

    private static byte[] raw(String name) throws IOException {
        return Files.readAllBytes(Path.of("..", "contracts", "placement-v2", "cases", name + ".json"));
    }

    private static SimulationRequest request() {
        return new SimulationRequest(UUID.fromString("8e2c1a40-5b3d-4f11-9a7e-6c0d2b8f4e39"),
                "synthetic-corr-001", "synthetic-equipment", SimulationScenarioType.CNC_SPINDLE_INSPECTION,
                SimulationSceneVersion.CNC_CELL_V1, SimulationRobotType.UR10E, InspectionTarget.SPINDLE_AREA, SceneCondition.NOMINAL);
    }

    private static void send(HttpExchange exchange, int status, byte[] body, long length) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, length);
        if (length != -1) { exchange.getResponseBody().write(body); }
    }

    private record RequestRecord(String method, String path, com.sun.net.httpserver.Headers headers, byte[] body) {}

    private static final class LocalServer implements AutoCloseable {
        private final HttpServer server;
        private final ExecutorService executor = Executors.newFixedThreadPool(2);
        private final AtomicInteger count = new AtomicInteger();
        private final AtomicReference<Throwable> failure = new AtomicReference<>();

        private LocalServer(HttpHandler handler) throws IOException {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.setExecutor(executor);
            server.createContext("/", exchange -> {
                count.incrementAndGet();
                try { handler.handle(exchange); }
                catch (IOException closedByClient) { /* Early rejection may close the peer stream. */ }
                catch (Throwable exception) { failure.set(exception); }
                finally { exchange.close(); }
            });
            server.start();
        }

        private URI uri() { return URI.create("http://127.0.0.1:" + server.getAddress().getPort()); }

        @Override
        public void close() throws InterruptedException {
            server.stop(0);
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(3, SECONDS), "Owned server executor must terminate");
            assertNull(failure.get(), "Server handler assertion failed");
        }
    }
}

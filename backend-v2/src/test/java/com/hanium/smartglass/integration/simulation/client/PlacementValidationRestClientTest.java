package com.hanium.smartglass.integration.simulation.client;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;

import java.io.IOException;
import java.io.InputStream;
import java.net.ConnectException;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import com.hanium.smartglass.application.simulation.model.*;
import com.hanium.smartglass.application.simulation.port.out.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** All responses and identifiers are SYNTHETIC_CONTRACT_TEST_ONLY. */
class PlacementValidationRestClientTest {
    private static final String URL = "http://placement.test/internal/v2/state-validations";
    private static final String TOKEN = "SYNTHETIC_TOKEN_SENTINEL";
    private static final String BODY_SENTINEL = "SYNTHETIC_BODY_SENTINEL";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private MockRestServiceServer server;
    private PlacementValidationRestClient client;

    @BeforeEach
    void setUp() {
        var builder = RestClient.builder().baseUrl("http://placement.test");
        server = MockRestServiceServer.bindTo(builder).build();
        client = new PlacementValidationRestClient(builder.build(), TOKEN, Duration.ofSeconds(35));
    }

    @AfterEach
    void closeAndVerify() {
        try {
            server.verify();
        } finally {
            client.close();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"matched_nominal", "nominal_approved", "matched_obstacle", "obstacle_absent"})
    void postsExactEightAndReturnsOriginalTypedMatchedOrMismatch(String fixture) throws Exception {
        byte[] raw = raw(fixture);
        var expected = PlacementValidationResponseValidator.decode(raw);
        var request = request(SceneCondition.valueOf(expected.requestedState().sceneCondition()));
        var stream = new CountingStream(raw);
        server.expect(once(), requestTo(URL)).andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer " + TOKEN))
                .andExpect(header("Accept", "application/json"))
                .andExpect(header("Content-Type", "application/json"))
                .andExpect(header("Accept-Encoding", "identity"))
                .andExpect(sent -> {
                    assertFalse(sent.getHeaders().containsHeader("Cookie"));
                    assertFalse(sent.getHeaders().containsHeader("X-CSRF-TOKEN"));
                    var n = JSON.readTree(((MockClientHttpRequest) sent).getBodyAsBytes());
                    assertEquals(Set.of("simulationRunId", "correlationId", "equipmentId", "scenarioType",
                            "sceneVersion", "robotType", "inspectionTarget", "sceneCondition"),
                            new HashSet<>(n.propertyNames()));
                    assertEquals(request.simulationRunId().toString(), n.get("simulationRunId").stringValue());
                    assertEquals(request.correlationId(), n.get("correlationId").stringValue());
                    assertEquals(request.equipmentId(), n.get("equipmentId").stringValue());
                    assertEquals(request.scenarioType().name(), n.get("scenarioType").stringValue());
                    assertEquals(request.sceneVersion().name(), n.get("sceneVersion").stringValue());
                    assertEquals(request.robotType().name(), n.get("robotType").stringValue());
                    assertEquals(request.inspectionTarget().name(), n.get("inspectionTarget").stringValue());
                    assertEquals(request.sceneCondition().name(), n.get("sceneCondition").stringValue());
                }).andRespond(sent -> response(200, headers(), stream));
        PlacementValidationPort port = client;
        var result = port.validate(request);
        assertEquals(fixture.startsWith("matched") ? "MATCHED" : "MISMATCH", result.validationOutcome());
        assertEquals(expected, result); // Includes every provenance/evidence field, without fabrication.
        assertEquals(raw.length, stream.readBytes);
        assertTrue(stream.closed);
    }

    @ParameterizedTest
    @ValueSource(strings = {"simulationRunId", "correlationId", "scenarioType", "sceneVersion", "robotType",
            "inspectionTarget"})
    void rejectsEachOfSixResponseIdentityDifferences(String field) throws Exception {
        ObjectNode n = (ObjectNode) JSON.readTree(raw("matched_nominal"));
        n.put(field, field.equals("simulationRunId")
                ? "00000000-0000-0000-0000-000000000001" : "DIFFERENT");
        reject(JSON.writeValueAsBytes(n), headers());
    }

    @Test
    void rejectsValidResponseBoundToOtherConditionInsteadOfDerivingExpectedFromResponse() throws Exception {
        byte[] raw = raw("matched_obstacle");
        assertEquals("MATCHED", PlacementValidationResponseValidator.decode(raw).validationOutcome());
        reject(raw, headers());
    }

    @ParameterizedTest
    @ValueSource(strings = {"pure_v1", "hybrid_v1_v2", "wrong_version", "wrong_kind", "missing_nullable",
            "unknown_top", "unknown_nested", "duplicate_top", "duplicate_nested", "boolean_number",
            "numeric_string", "null_required", "unpaired_high", "forged_matched", "forged_mismatch", "bom"})
    void routesInvalidRawFixturesThroughExistingStrictDecoder(String fixture) throws Exception {
        reject(raw(fixture), headers());
    }

    @Test
    void malformedUtf8DamagesOnlyAStringInsideOtherwiseValidShape() throws Exception {
        byte[] bytes = raw("matched_nominal");
        assertNotNull(PlacementValidationResponseValidator.decode(bytes));
        int offset = new String(bytes, UTF_8).indexOf("synthetic-corr-001");
        assertTrue(offset > 0);
        bytes[offset] = (byte) 0xc3;
        bytes[offset + 1] = (byte) 0x28;
        reject(bytes, headers());
    }

    @ParameterizedTest
    @ValueSource(strings = {"correlationLong", "equipmentLong", "correlationBlank", "equipmentBlank",
            "correlationSurrogate", "null"})
    void invalidDirectCallIsLocalInputErrorBeforeAnyNetwork(String kind) {
        var original = request(SceneCondition.NOMINAL);
        String value = kind.endsWith("Long") ? "x".repeat(129)
                : kind.endsWith("Blank") ? "\u00a0" : "\ud800";
        var invalid = kind.equals("null") ? null : new SimulationRequest(original.simulationRunId(),
                kind.startsWith("correlation") ? value : original.correlationId(),
                kind.startsWith("equipment") ? value : original.equipmentId(), original.scenarioType(),
                original.sceneVersion(), original.robotType(), original.inspectionTarget(), original.sceneCondition());
        var failure = assertThrows(IllegalArgumentException.class, () -> client.validate(invalid));
        assertEquals("Invalid placement request profile", failure.getMessage());
        assertNull(failure.getCause());
    }

    static Stream<Arguments> bounds() {
        return Stream.of(Arguments.of(65536, false), Arguments.of(65536, true),
                Arguments.of(65537, false), Arguments.of(65537, true), Arguments.of(200000, false));
    }

    @ParameterizedTest
    @MethodSource("bounds")
    void boundsApplicationReadsAndClosesWithoutDrain(int size, boolean declared) throws Exception {
        byte[] raw = Arrays.copyOf(raw("matched_nominal"), size);
        Arrays.fill(raw, raw("matched_nominal").length, size, (byte) ' ');
        var stream = new CountingStream(raw);
        var headers = headers();
        if (declared) {
            headers.setContentLength(size);
        }
        expect(200, headers, stream);
        if (size <= 65536) {
            assertEquals("MATCHED", client.validate(request(SceneCondition.NOMINAL)).validationOutcome());
        } else {
            safeFailure(SimulationPortFailure.INVALID_RESPONSE);
        }
        assertEquals(declared && size > 65536 ? 0 : Math.min(size, 65537), stream.readBytes);
        assertTrue(stream.largestReadRequest <= 65537);
        assertTrue(stream.closed);
    }

    @Test
    void excessiveDeclaredLengthDoesNotReadEvenOneByte() {
        var headers = headers();
        headers.setContentLength(Long.MAX_VALUE);
        var stream = new CountingStream(new byte[100000]);
        expect(200, headers, stream);
        safeFailure(SimulationPortFailure.INVALID_RESPONSE);
        assertEquals(0, stream.readBytes);
        assertTrue(stream.closed);
    }

    @ParameterizedTest
    @ValueSource(strings = {"application/json", "application/json; charset=UTF-8", "APPLICATION/JSON; charset=\"UTF-8\""})
    void acceptsUnambiguousJsonUtf8(String type) throws Exception {
        var headers = headers();
        headers.set("Content-Type", type);
        headers.set("Content-Encoding", "identity");
        var stream = new CountingStream(raw("matched_nominal"));
        expect(200, headers, stream);
        assertEquals("MATCHED", client.validate(request(SceneCondition.NOMINAL)).validationOutcome());
        assertTrue(stream.closed);
    }

    static Stream<Arguments> invalidHeaders() {
        return Stream.of(
                Arguments.of("Content-Type", List.of()),
                Arguments.of("Content-Type", List.of("application/problem+json")),
                Arguments.of("Content-Type", List.of("text/plain")),
                Arguments.of("Content-Type", List.of("application/json; charset=ISO-8859-1")),
                Arguments.of("Content-Type", List.of("application/json; charset=UTF-8; charset=UTF-8")),
                Arguments.of("Content-Type", List.of("application/json, application/json")),
                Arguments.of("Content-Type", List.of("application/json", "application/json")),
                Arguments.of("Content-Type", List.of("application/json; bad")),
                Arguments.of("Content-Encoding", List.of("gzip")),
                Arguments.of("Content-Encoding", List.of("br")),
                Arguments.of("Content-Encoding", List.of("identity, identity")),
                Arguments.of("Content-Encoding", List.of("identity", "identity")),
                Arguments.of("Content-Length", List.of("-1")),
                Arguments.of("Content-Length", List.of("10", "10")),
                Arguments.of("Content-Length", List.of("10,10")));
    }

    @ParameterizedTest
    @MethodSource("invalidHeaders")
    void rejectsInvalidOrAmbiguousHeadersBeforeReading(String key, List<String> values) throws Exception {
        var headers = headers();
        headers.remove(key);
        if (!values.isEmpty()) {
            headers.put(key, values);
        }
        var stream = reject(raw("matched_nominal"), headers);
        assertEquals(0, stream.readBytes);
    }

    @ParameterizedTest
    @ValueSource(ints = {201, 202, 204, 302, 307, 308, 401, 403, 404, 415, 422, 429, 500, 503, 504})
    void mapsStatusOnceWithoutReadingErrorBody(int status) {
        var stream = new CountingStream((BODY_SENTINEL + TOKEN).getBytes(UTF_8));
        expect(status, headers(), stream);
        var failure = safeFailure(status == 503 ? SimulationPortFailure.UNAVAILABLE
                : status == 504 ? SimulationPortFailure.TIMEOUT
                : status < 300 ? SimulationPortFailure.INVALID_RESPONSE : SimulationPortFailure.UPSTREAM_ERROR);
        assertEquals(status, failure.upstreamStatus());
        assertEquals(0, stream.readBytes);
        assertTrue(stream.closed);
    }

    static Stream<Arguments> transportErrors() {
        return Stream.of(Arguments.of(new ConnectException(TOKEN), SimulationPortFailure.UNAVAILABLE),
                Arguments.of(new HttpConnectTimeoutException(TOKEN), SimulationPortFailure.UNAVAILABLE),
                Arguments.of(new HttpTimeoutException(TOKEN), SimulationPortFailure.TIMEOUT),
                Arguments.of(new IOException(BODY_SENTINEL, new HttpTimeoutException(TOKEN)), SimulationPortFailure.TIMEOUT));
    }

    @ParameterizedTest
    @MethodSource("transportErrors")
    void classifiesNestedTransportCausesWithoutRetainingThem(IOException cause, SimulationPortFailure expected) {
        server.expect(once(), requestTo(URL)).andRespond(withException(cause));
        safeFailure(expected);
    }

    @Test
    void bodyReadFailureClosesAndDiscardsRawCause() {
        var stream = new CountingStream(new byte[0]);
        stream.readFailure = new IOException(TOKEN + BODY_SENTINEL);
        expect(200, headers(), stream);
        safeFailure(SimulationPortFailure.INVALID_RESPONSE);
        assertTrue(stream.closed);
    }

    @Test
    void interruptedBodyReadPreservesInterruptAndCloses() {
        var stream = new CountingStream(new byte[0]);
        stream.readFailure = new IOException(TOKEN, new InterruptedException(BODY_SENTINEL));
        expect(200, headers(), stream);
        try {
            safeFailure(SimulationPortFailure.UNAVAILABLE);
            assertTrue(Thread.currentThread().isInterrupted());
            assertTrue(stream.closed);
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void closeExceptionCannotLeakAsSuppressedOnStatusFailure() {
        var stream = new CountingStream(new byte[0]);
        stream.closeFailure = new IOException(TOKEN + BODY_SENTINEL);
        expect(500, headers(), stream);
        safeFailure(SimulationPortFailure.UPSTREAM_ERROR);
        assertTrue(stream.closed);
    }

    @Test
    void malformedPayloadSentinelsCannotEscapeParserBoundary() {
        reject(("{\"" + TOKEN + "\":\"" + BODY_SENTINEL).getBytes(UTF_8), headers());
    }

    @Test
    void explicitOwnershipClosesOnceAndRejectsReuse() {
        var closes = new AtomicInteger();
        var owned = new PlacementValidationRestClient(RestClient.create(), TOKEN, Duration.ofSeconds(1), closes::incrementAndGet);
        owned.close();
        owned.close();
        assertEquals(1, closes.get());
        assertThrows(IllegalStateException.class, () -> owned.validate(request(SceneCondition.NOMINAL)));
    }

    private CountingStream reject(byte[] raw, HttpHeaders headers) {
        var stream = new CountingStream(raw);
        expect(200, headers, stream);
        safeFailure(SimulationPortFailure.INVALID_RESPONSE);
        assertTrue(stream.closed);
        return stream;
    }

    private SimulationPortException safeFailure(SimulationPortFailure expected) {
        var exception = assertThrows(SimulationPortException.class, () -> client.validate(request(SceneCondition.NOMINAL)));
        assertEquals(expected, exception.failure());
        assertNull(exception.getCause());
        assertEquals(0, exception.getSuppressed().length);
        assertFalse(exception.toString().contains(TOKEN));
        assertFalse(exception.toString().contains(BODY_SENTINEL));
        return exception;
    }

    private void expect(int status, HttpHeaders headers, CountingStream body) {
        server.expect(once(), requestTo(URL)).andRespond(sent -> response(status, headers, body));
    }

    private static ClientHttpResponse response(int status, HttpHeaders headers, CountingStream body) {
        return new ClientHttpResponse() {
            public HttpStatusCode getStatusCode() { return HttpStatusCode.valueOf(status); }
            public String getStatusText() { return "synthetic"; }
            public HttpHeaders getHeaders() { return headers; }
            public InputStream getBody() { return body; }
            public void close() { fail("Response close must not introduce an unbounded drain"); }
        };
    }

    private static HttpHeaders headers() {
        var headers = new HttpHeaders();
        headers.set("Content-Type", "application/json");
        return headers;
    }

    private static byte[] raw(String name) throws IOException {
        return Files.readAllBytes(Path.of("..", "contracts", "placement-v2", "cases", name + ".json"));
    }

    private static SimulationRequest request(SceneCondition condition) {
        return new SimulationRequest(UUID.fromString("8e2c1a40-5b3d-4f11-9a7e-6c0d2b8f4e39"),
                "synthetic-corr-001", "synthetic-equipment", SimulationScenarioType.CNC_SPINDLE_INSPECTION,
                SimulationSceneVersion.CNC_CELL_V1, SimulationRobotType.UR10E, InspectionTarget.SPINDLE_AREA, condition);
    }

    private static final class CountingStream extends InputStream {
        private final byte[] bytes;
        private int readBytes;
        private int largestReadRequest;
        private boolean closed;
        private IOException readFailure;
        private IOException closeFailure;

        private CountingStream(byte[] bytes) { this.bytes = bytes; }

        @Override
        public int read(byte[] target, int offset, int length) throws IOException {
            assertFalse(closed, "No reads after close");
            largestReadRequest = Math.max(largestReadRequest, length);
            assertTrue(readBytes + length <= 65537, "Application read budget exceeded");
            if (readFailure != null) { throw readFailure; }
            if (readBytes == bytes.length) { return -1; }
            int n = Math.min(length, bytes.length - readBytes);
            System.arraycopy(bytes, readBytes, target, offset, n);
            readBytes += n;
            return n;
        }

        @Override
        public int read() { throw new AssertionError("Unexpected unbounded/single-byte collection"); }

        @Override
        public void close() throws IOException {
            closed = true;
            if (closeFailure != null) { throw closeFailure; }
        }
    }
}

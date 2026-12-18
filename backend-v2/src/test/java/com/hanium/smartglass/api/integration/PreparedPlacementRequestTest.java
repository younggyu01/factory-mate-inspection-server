package com.hanium.smartglass.api.integration;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.stream.Stream;

import com.hanium.smartglass.application.integration.PreparedPlacementException;
import com.hanium.smartglass.application.simulation.model.PhysicalObservationSourceType;
import com.hanium.smartglass.application.simulation.model.SceneCondition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

class PreparedPlacementRequestTest {
    static final String VALID = """
            {"correlationId":"prepared-correlation","equipmentId":"CNC-MILL-01",
            "sourceType":"PREPARED","intent":"INSPECT","inspectionTarget":"SPINDLE_AREA",
            "sceneCondition":"NOMINAL"}
            """;

    @ParameterizedTest
    @ValueSource(strings = {"NOMINAL", "KNOWN_OBSTACLE_PRESENT"})
    void producesAnExplicitPreparedObservation(String scene) {
        var request = decode(VALID.replace("NOMINAL", scene));
        var observation = request.toCommand("synthetic-test-principal");
        assertThat(request.sourceType()).isEqualTo(PhysicalObservationSourceType.PREPARED);
        assertThat(observation.correlationId()).isEqualTo("prepared-correlation");
        assertThat(observation.equipmentId()).isEqualTo("CNC-MILL-01");
        assertThat(observation.intent().name()).isEqualTo("INSPECT");
        assertThat(observation.inspectionTarget().name()).isEqualTo("SPINDLE_AREA");
        assertThat(observation.sceneCondition()).isEqualTo(SceneCondition.valueOf(scene));
        assertThat(observation.principalName()).isEqualTo("synthetic-test-principal");
    }

    @ParameterizedTest
    @MethodSource("invalidBodies")
    void rejectsAmbiguousMalformedOrUnboundedInputWithoutRetainingParserDetails(String json) {
        assertThatThrownBy(() -> decode(json))
                .isInstanceOf(PreparedPlacementException.class)
                .hasMessageNotContaining("prepared-correlation")
                .hasNoCause();
    }

    static Stream<String> invalidBodies() {
        return Stream.of(
                "", "null", "[]", "{}", "{", "\ufeff" + VALID,
                VALID + "{}", VALID + " true",
                VALID.replace("\"correlationId\":\"prepared-correlation\",", ""),
                VALID.replace("\"equipmentId\":\"CNC-MILL-01\",", ""),
                VALID.replace("\"sourceType\":\"PREPARED\",", ""),
                VALID.replace("\"intent\":\"INSPECT\",", ""),
                VALID.replace("\"inspectionTarget\":\"SPINDLE_AREA\",", ""),
                VALID.replace(",\n\"sceneCondition\":\"NOMINAL\"", ""),
                VALID.replace("\"prepared-correlation\"", "123"),
                VALID.replace("\"CNC-MILL-01\"", "false"),
                VALID.replace("\"PREPARED\"", "null"),
                VALID.replace("\"INSPECT\"", "0"),
                VALID.replace("\"SPINDLE_AREA\"", "[]"),
                VALID.replace("\"NOMINAL\"", "{}"),
                VALID.replace("PREPARED", "ROKID_RV101"),
                VALID.replace("PREPARED", "prepared"),
                VALID.replace("INSPECT", "OBSERVE"),
                VALID.replace("SPINDLE_AREA", "TOOL_AREA"),
                VALID.replace("NOMINAL", "COLLISION_FREE"),
                VALID.replace("prepared-correlation", " "),
                VALID.replace("prepared-correlation", "\u00a0"),
                VALID.replace("prepared-correlation", "\u3000"),
                VALID.replace("CNC-MILL-01", ""),
                VALID.replace("prepared-correlation", "c".repeat(129)),
                VALID.replace("CNC-MILL-01", "e".repeat(129)),
                VALID.replace("prepared-correlation", "\\ud800"),
                VALID.replace("CNC-MILL-01", "\\udc00"),
                VALID.replace("{", "{\"intent\":\"INSPECT\","),
                VALID.replace("{", "{\"correlation\\u0049d\":\"duplicate\","),
                VALID.replace("{", "{\"workerQuestion\":\"ignored\","),
                VALID.replace("{", "{\"simulationRunId\":\"client-owned\","),
                VALID.replace("{", "{\"workerUrl\":\"http://forbidden.invalid\","),
                VALID.replace("{", "{\"pose\":{\"x\":1},"),
                VALID.replace("{", "{/*comment*/"),
                VALID.replace("}", ",}"));
    }

    @Test
    void unicodeScalarLimitIsNotUtf16Length() {
        String id = "\ud83d\ude80".repeat(128);
        assertThat(decode(VALID.replace("prepared-correlation", id)).correlationId()).isEqualTo(id);
        assertThatThrownBy(() -> decode(VALID.replace("prepared-correlation", id + "a")))
                .isInstanceOf(PreparedPlacementException.class);
    }

    @Test
    void rawBytesHaveAnExactBoundAndUtf8Only() {
        byte[] exact = (VALID + " ".repeat(PreparedPlacementRequest.MAX_BODY_BYTES
                - VALID.getBytes(UTF_8).length)).getBytes(UTF_8);
        assertThat(exact).hasSize(4096);
        assertThat(PreparedPlacementRequest.decode(exact).sourceType())
                .isEqualTo(PhysicalObservationSourceType.PREPARED);
        byte[] oversized = java.util.Arrays.copyOf(exact, exact.length + 1);
        assertThatThrownBy(() -> PreparedPlacementRequest.decode(oversized))
                .isInstanceOf(PreparedPlacementException.class).hasNoCause();
        assertThatThrownBy(() -> PreparedPlacementRequest.decode(new byte[] {(byte) 0xc3, 0x28}))
                .isInstanceOf(PreparedPlacementException.class).hasNoCause();
    }

    private static PreparedPlacementRequest decode(String json) {
        return PreparedPlacementRequest.decode(json.getBytes(UTF_8));
    }
}

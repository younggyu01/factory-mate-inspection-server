package com.hanium.smartglass.integration.simulation.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;

import com.hanium.smartglass.application.simulation.model.InspectionTarget;
import com.hanium.smartglass.application.simulation.model.PlacementValidationResult;
import com.hanium.smartglass.application.simulation.model.SceneCondition;
import com.hanium.smartglass.application.simulation.model.SimulationRequest;
import com.hanium.smartglass.application.simulation.model.SimulationRobotType;
import com.hanium.smartglass.application.simulation.model.SimulationScenarioType;
import com.hanium.smartglass.application.simulation.model.SimulationSceneVersion;
import com.hanium.smartglass.integration.simulation.config.PlacementValidationHttpClientFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/** SYNTHETIC_CONTRACT_TEST_ONLY: TCP to an externally owned Uvicorn/Worker pair. */
@EnabledIfEnvironmentVariable(named = "RUN_PLACEMENT_V2_ADAPTER_LIVE_TESTS", matches = "(?i)true")
@Timeout(50)
class PlacementValidationRestClientLiveTest {
    @Test
    void matchedNominalCrossProcess() throws Exception {
        validate("MATCHED");
    }

    @Test
    void mismatchNominalCrossProcess() throws Exception {
        validate("MISMATCH");
    }

    private static void validate(String outcome) throws Exception {
        String base = required("PLACEMENT_V2_ADAPTER_BASE_URL");
        String token = required("SIMULATION_SERVICE_TOKEN");
        URI uri = URI.create(base);
        assertTrue("http".equals(uri.getScheme()) && "127.0.0.1".equals(uri.getHost())
                && uri.getPort() > 0 && uri.getPort() != 8226, "Test loopback origin required");
        SimulationRequest request = new SimulationRequest(UUID.randomUUID(),
                "g3c-" + UUID.randomUUID(), "CNC-G3C-BUSINESS-CONTEXT",
                SimulationScenarioType.CNC_SPINDLE_INSPECTION, SimulationSceneVersion.CNC_CELL_V1,
                SimulationRobotType.UR10E, InspectionTarget.SPINDLE_AREA, SceneCondition.NOMINAL);
        PlacementValidationResult result;
        // Keep the production defaults: connect5/read35; caller owns and closes the factory client.
        try (var client = PlacementValidationHttpClientFactory.create(uri, token)) {
            result = client.validate(request);
        }
        assertEquals(request.simulationRunId().toString(), result.simulationRunId());
        assertEquals(request.correlationId(), result.correlationId());
        assertEquals(request.scenarioType().name(), result.scenarioType());
        assertEquals(request.sceneVersion().name(), result.sceneVersion());
        assertEquals(request.robotType().name(), result.robotType());
        assertEquals(request.inspectionTarget().name(), result.inspectionTarget());
        assertEquals(request.sceneCondition().name(), result.requestedState().sceneCondition());
        assertEquals(request.inspectionTarget().name(), result.requestedState().inspectionTarget());
        assertEquals("2.0", result.resultSchemaVersion());
        assertEquals("PLACEMENT_STATE_VALIDATION", result.resultKind());
        assertEquals("COMPLETED", result.completionStatus());
        assertEquals(outcome, result.validationOutcome());
        assertEquals("NOT_PERFORMED", result.checks().collision());
        assertEquals("NOT_PERFORMED", result.checks().reachability());
        assertEquals("NOT_PERFORMED", result.checks().planning());
        assertEquals("NOT_PERFORMED", result.checks().trajectoryExecution());
        // ISAAC text, evidenceRef and fixture hashes are schema data, not actual execution.
        String identity = String.join("\n", result.simulationRunId(), result.correlationId(),
                result.scenarioType(), result.sceneVersion(), result.robotType(),
                result.inspectionTarget(), result.requestedState().sceneCondition());
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(identity.getBytes(StandardCharsets.UTF_8)));
        String evidence = "{\"label\":\"SYNTHETIC_CONTRACT_TEST_ONLY\",\"jvmPid\":"
                + ProcessHandle.current().pid() + ",\"identitySha256\":\"" + hash
                + "\",\"outcome\":\"" + outcome + "\",\"clientClosed\":true}\n";
        Files.writeString(Path.of(required("PLACEMENT_V2_PROCESS_EVIDENCE")), evidence,
                StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
    }

    private static String required(String name) {
        String value = System.getenv(name);
        // Only the variable name can appear on failure, never its credential value.
        assertTrue(value != null && !value.isBlank(), "Missing test configuration: " + name);
        return value;
    }
}

package com.hanium.smartglass.application.integration;

import static com.hanium.smartglass.application.integration.PreparedPlacementException.Code.*;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import com.hanium.smartglass.application.simulation.model.InspectionIntent;
import com.hanium.smartglass.application.simulation.model.InspectionTarget;
import com.hanium.smartglass.application.simulation.model.PhysicalObservation;
import com.hanium.smartglass.application.simulation.model.PhysicalObservationSourceType;
import com.hanium.smartglass.application.simulation.model.PlacementValidationResult;
import com.hanium.smartglass.application.simulation.model.SceneCondition;
import com.hanium.smartglass.application.simulation.model.SimulationRequest;
import com.hanium.smartglass.application.simulation.model.SimulationRobotType;
import com.hanium.smartglass.application.simulation.model.SimulationScenarioType;
import com.hanium.smartglass.application.simulation.model.SimulationSceneVersion;
import com.hanium.smartglass.application.simulation.port.out.PlacementValidationPort;
import com.hanium.smartglass.application.simulation.port.out.SimulationPortException;
import com.hanium.smartglass.config.integration.IntegrationPlacementProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

@Service
public final class PreparedPlacementService {
    private static final Logger LOG = LoggerFactory.getLogger(PreparedPlacementService.class);
    private static final JsonMapper AUDIT_JSON = JsonMapper.builder().build();
    private final ObjectProvider<PlacementValidationPort> ports;
    private final IntegrationPlacementProperties properties;

    public PreparedPlacementService(ObjectProvider<PlacementValidationPort> ports,
            IntegrationPlacementProperties properties) {
        this.ports = ports;
        this.properties = properties;
    }

    public PlacementValidationResult validate(PreparedPlacementCommand command) {
        PhysicalObservation observation = observation(command); // Validation precedes the disabled branch.
        String correlationId = observation.correlationId();
        if (!properties.enabled()) {
            throw new PreparedPlacementException(PLACEMENT_UNAVAILABLE, correlationId, null);
        }
        try {
            PlacementValidationPort port = ports.getIfAvailable();
            if (port == null) {
                throw new PreparedPlacementException(PLACEMENT_UNAVAILABLE, correlationId, null);
            }
            SimulationRequest request = new SimulationRequest(UUID.randomUUID(), correlationId,
                    observation.equipmentId(), SimulationScenarioType.CNC_SPINDLE_INSPECTION,
                    SimulationSceneVersion.CNC_CELL_V1, SimulationRobotType.UR10E,
                    observation.inspectionTarget(), observation.sceneCondition());
            // JSON escaping prevents control characters inside valid IDs from forging log lines.
            String audit = AUDIT_JSON.writeValueAsString(Map.of(
                    "timestamp", Instant.now().toString(), "principal", Objects.requireNonNullElse(command.principalName(), "unavailable"),
                    "correlationId", correlationId, "equipmentId", observation.equipmentId(),
                    "simulationRunId", request.simulationRunId().toString(), "inputSource", "PREPARED",
                    "executionEvidence", properties.executionEvidence().name()));
            LOG.info("prepared_placement_requested {}", logSafeJson(audit));
            return Objects.requireNonNull(port.validate(request)); // Exactly one invocation; no retry.
        } catch (PreparedPlacementException exception) {
            throw exception;
        } catch (SimulationPortException exception) {
            var code = switch (exception.failure()) {
                case UNAVAILABLE -> PLACEMENT_UNAVAILABLE;
                case TIMEOUT -> PLACEMENT_TIMEOUT;
                case UPSTREAM_ERROR -> PLACEMENT_UPSTREAM_ERROR;
                case INVALID_RESPONSE -> PLACEMENT_INVALID_RESPONSE;
            };
            throw new PreparedPlacementException(code, correlationId, exception.upstreamStatus());
        } catch (RuntimeException exception) {
            // Includes impossible post-validation client profile failures; do not blame public input.
            throw new PreparedPlacementException(PLACEMENT_PROCESSING_ERROR, correlationId, null);
        }
    }

    private static String logSafeJson(String json) {
        StringBuilder safe = new StringBuilder(json.length());
        for (int index = 0; index < json.length(); index++) {
            char value = json.charAt(index);
            if (Character.isISOControl(value) || value == '\u2028' || value == '\u2029') {
                safe.append("\\u");
                for (int shift = 12; shift >= 0; shift -= 4) {
                    safe.append(Character.forDigit((value >> shift) & 15, 16));
                }
            } else {
                safe.append(value);
            }
        }
        return safe.toString();
    }

    private static PhysicalObservation observation(PreparedPlacementCommand command) {
        try {
            Objects.requireNonNull(command);
            PlacementValidationResult.nonblankId(command.correlationId());
            PlacementValidationResult.nonblankId(command.equipmentId());
            if (command.intent() != InspectionIntent.INSPECT
                    || command.inspectionTarget() != InspectionTarget.SPINDLE_AREA
                    || (command.sceneCondition() != SceneCondition.NOMINAL
                        && command.sceneCondition() != SceneCondition.KNOWN_OBSTACLE_PRESENT)) {
                throw new IllegalArgumentException();
            }
            return new PhysicalObservation(command.correlationId(), command.equipmentId(),
                    PhysicalObservationSourceType.PREPARED, InspectionIntent.INSPECT,
                    InspectionTarget.SPINDLE_AREA, command.sceneCondition(), null, null);
        } catch (RuntimeException exception) {
            throw PreparedPlacementException.invalid();
        }
    }
}

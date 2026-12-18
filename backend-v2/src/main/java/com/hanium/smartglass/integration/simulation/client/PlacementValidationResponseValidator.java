package com.hanium.smartglass.integration.simulation.client;

import static com.hanium.smartglass.application.simulation.model.PlacementValidationResult.*;

import com.hanium.smartglass.application.simulation.model.PlacementValidationResult;
import com.hanium.smartglass.integration.simulation.dto.PlacementValidationResponseDto;

/** Stateless B1/B2/B3 binding only. No deployment allowlist or execution-history cache. */
public final class PlacementValidationResponseValidator {
    private PlacementValidationResponseValidator() {}

    /** The original exact-eight context, supplied independently of the returned result. */
    public record RequestContext(String simulationRunId, String correlationId, String equipmentId,
            String scenarioType, String sceneVersion, String robotType,
            String inspectionTarget, String sceneCondition) {
        public RequestContext {
            uuid(simulationRunId);
            nonblankId(correlationId);
            nonblankId(equipmentId);
            serverId(scenarioType);
            serverId(sceneVersion);
            serverId(robotType);
            serverId(inspectionTarget);
            require("NOMINAL".equals(sceneCondition) || "KNOWN_OBSTACLE_PRESENT".equals(sceneCondition));
        }
    }

    public static PlacementValidationResult decode(byte[] raw) {
        return PlacementValidationResponseDto.decode(raw).result();
    }

    public static PlacementValidationResult validate(RequestContext request, PlacementValidationResult result) {
        require(request != null && result != null);
        require(request.simulationRunId().equals(result.simulationRunId())
                && request.correlationId().equals(result.correlationId())
                && request.scenarioType().equals(result.scenarioType())
                && request.sceneVersion().equals(result.sceneVersion())
                && request.robotType().equals(result.robotType())
                && request.inspectionTarget().equals(result.inspectionTarget())
                && request.sceneCondition().equals(result.requestedState().sceneCondition())
                && request.inspectionTarget().equals(result.requestedState().inspectionTarget()));
        return result;
    }

    public static PlacementValidationResult decodeAndValidate(RequestContext request, byte[] raw) {
        return validate(request, decode(raw));
    }
}


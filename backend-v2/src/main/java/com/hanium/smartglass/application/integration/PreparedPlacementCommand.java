package com.hanium.smartglass.application.integration;

import com.hanium.smartglass.application.simulation.model.InspectionIntent;
import com.hanium.smartglass.application.simulation.model.InspectionTarget;
import com.hanium.smartglass.application.simulation.model.SceneCondition;

/** The authenticated principal is supplied by the server, never by the JSON payload. */
public record PreparedPlacementCommand(String correlationId, String equipmentId,
        InspectionIntent intent, InspectionTarget inspectionTarget, SceneCondition sceneCondition,
        String principalName) {
}

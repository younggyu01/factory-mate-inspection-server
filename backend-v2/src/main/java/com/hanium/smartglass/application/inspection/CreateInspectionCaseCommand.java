package com.hanium.smartglass.application.inspection;

/** correlationId is nullable; the service resolves a trace id when the caller omits it. */
public record CreateInspectionCaseCommand(String ownerPrincipal, String idempotencyKey, String equipmentId,
        String correlationId) {
}

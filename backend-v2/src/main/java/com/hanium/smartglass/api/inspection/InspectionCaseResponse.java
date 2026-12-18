package com.hanium.smartglass.api.inspection;

import com.hanium.smartglass.domain.inspection.InspectionCase;

/** Owner principal and idempotency key are deliberately not echoed. Timestamps are ISO-8601 UTC. */
public record InspectionCaseResponse(String caseId, String equipmentId, String correlationId, String status,
        String createdAt, String updatedAt) {

    public static InspectionCaseResponse from(InspectionCase inspectionCase) {
        return new InspectionCaseResponse(inspectionCase.caseId(), inspectionCase.equipmentId(),
                inspectionCase.correlationId(), inspectionCase.status().name(),
                inspectionCase.createdAt().toString(), inspectionCase.updatedAt().toString());
    }
}

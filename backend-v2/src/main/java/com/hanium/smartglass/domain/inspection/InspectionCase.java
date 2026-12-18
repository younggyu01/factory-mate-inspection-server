package com.hanium.smartglass.domain.inspection;

import java.time.Instant;
import java.util.Objects;

public record InspectionCase(String caseId, String ownerPrincipal, String idempotencyKey, String equipmentId,
        String correlationId, InspectionCaseStatus status, Instant createdAt, Instant updatedAt) {

    public InspectionCase {
        Objects.requireNonNull(caseId, "caseId");
        Objects.requireNonNull(ownerPrincipal, "ownerPrincipal");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        Objects.requireNonNull(equipmentId, "equipmentId");
        Objects.requireNonNull(correlationId, "correlationId");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(updatedAt, "updatedAt");
    }
}

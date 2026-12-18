package com.hanium.smartglass.application.inspection.port.out;

import java.util.Optional;

import com.hanium.smartglass.domain.inspection.InspectionCase;

public interface InspectionCasePersistencePort {

    /** Returns false when the database rejected the row as a duplicate. Other failures throw. */
    boolean insert(InspectionCase inspectionCase);

    Optional<InspectionCase> findByOwnerAndIdempotencyKey(String ownerPrincipal, String idempotencyKey);

    Optional<InspectionCase> findById(String caseId);
}

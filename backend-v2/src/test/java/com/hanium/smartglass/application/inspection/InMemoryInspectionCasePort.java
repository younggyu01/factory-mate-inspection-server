package com.hanium.smartglass.application.inspection;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.hanium.smartglass.application.inspection.port.out.InspectionCasePersistenceException;
import com.hanium.smartglass.application.inspection.port.out.InspectionCasePersistencePort;
import com.hanium.smartglass.domain.inspection.InspectionCase;

/** Test double mirroring the database PK and (owner, key) unique constraint. */
public class InMemoryInspectionCasePort implements InspectionCasePersistencePort {
    private final List<InspectionCase> rows = new ArrayList<>();
    private boolean failing;
    private boolean hideNextIdempotencyLookup;

    public synchronized void failAll() { failing = true; }

    /** Simulates losing the race: the pre-insert lookup misses a row another request already committed. */
    public synchronized void hideNextIdempotencyLookup() { hideNextIdempotencyLookup = true; }

    public synchronized void seed(InspectionCase inspectionCase) { rows.add(inspectionCase); }

    public synchronized List<InspectionCase> rows() { return List.copyOf(rows); }

    @Override
    public synchronized boolean insert(InspectionCase candidate) {
        failIfRequested();
        boolean duplicate = rows.stream().anyMatch(row -> row.caseId().equals(candidate.caseId())
                || (row.ownerPrincipal().equals(candidate.ownerPrincipal())
                        && row.idempotencyKey().equals(candidate.idempotencyKey())));
        if (duplicate) { return false; }
        rows.add(candidate);
        return true;
    }

    @Override
    public synchronized Optional<InspectionCase> findByOwnerAndIdempotencyKey(String ownerPrincipal, String idempotencyKey) {
        failIfRequested();
        if (hideNextIdempotencyLookup) {
            hideNextIdempotencyLookup = false;
            return Optional.empty();
        }
        return rows.stream().filter(row -> row.ownerPrincipal().equals(ownerPrincipal)
                && row.idempotencyKey().equals(idempotencyKey)).findFirst();
    }

    @Override
    public synchronized Optional<InspectionCase> findById(String caseId) {
        failIfRequested();
        return rows.stream().filter(row -> row.caseId().equals(caseId)).findFirst();
    }

    private void failIfRequested() {
        if (failing) {
            throw new InspectionCasePersistenceException("simulated failure jdbc:mariadb://secret-host password=hunter2",
                    new IllegalStateException("simulated"));
        }
    }
}

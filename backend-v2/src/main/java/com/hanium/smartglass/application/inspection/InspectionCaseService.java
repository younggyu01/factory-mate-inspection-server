package com.hanium.smartglass.application.inspection;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import com.hanium.smartglass.application.inspection.InspectionCaseException.Code;
import com.hanium.smartglass.application.inspection.port.out.InspectionCasePersistenceException;
import com.hanium.smartglass.application.inspection.port.out.InspectionCasePersistencePort;
import com.hanium.smartglass.domain.inspection.InspectionCase;
import com.hanium.smartglass.domain.inspection.InspectionCaseStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class InspectionCaseService {
    static final int MAX_OWNER_PRINCIPAL_CODE_POINTS = 255;
    private static final Logger log = LoggerFactory.getLogger(InspectionCaseService.class);

    private final InspectionCasePersistencePort port;
    private final Clock clock;
    private final Supplier<UUID> ids;

    @Autowired
    public InspectionCaseService(ObjectProvider<InspectionCasePersistencePort> port) {
        this(port.getIfAvailable(), Clock.systemUTC(), UUID::randomUUID);
    }

    InspectionCaseService(InspectionCasePersistencePort port, Clock clock, Supplier<UUID> ids) {
        this.port = port;
        this.clock = clock;
        this.ids = ids;
    }

    public InspectionCaseCreation create(CreateInspectionCaseCommand command) {
        String correlationId = command.correlationId() != null ? command.correlationId() : UUID.randomUUID().toString();
        InspectionCasePersistencePort persistence = requirePort(correlationId);
        String owner = requireOwner(command.ownerPrincipal(), correlationId);
        try {
            Optional<InspectionCase> existing = persistence.findByOwnerAndIdempotencyKey(owner, command.idempotencyKey());
            if (existing.isPresent()) {
                return replay(existing.get(), command, correlationId);
            }
            // Microsecond truncation keeps the returned value identical to the DATETIME(6) row.
            Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
            InspectionCase created = new InspectionCase(ids.get().toString(), owner, command.idempotencyKey(),
                    command.equipmentId(), correlationId, InspectionCaseStatus.OPEN, now, now);
            if (persistence.insert(created)) {
                return new InspectionCaseCreation(created, false);
            }
            // A concurrent request with the same owner and key won the unique constraint.
            InspectionCase winner = persistence.findByOwnerAndIdempotencyKey(owner, command.idempotencyKey())
                    .orElseThrow(() -> new InspectionCaseException(Code.INSPECTION_CASE_PERSISTENCE_ERROR, correlationId));
            return replay(winner, command, correlationId);
        } catch (InspectionCasePersistenceException exception) {
            log.error("Inspection case persistence failed (correlationId={})", correlationId, exception);
            throw new InspectionCaseException(Code.INSPECTION_CASE_PERSISTENCE_ERROR, correlationId, exception);
        }
    }

    public InspectionCase get(String ownerPrincipal, String caseId) {
        InspectionCasePersistencePort persistence = requirePort(null);
        String owner = requireOwner(ownerPrincipal, null);
        try {
            // Another principal's case is indistinguishable from a missing case to avoid id enumeration.
            return persistence.findById(caseId)
                    .filter(found -> found.ownerPrincipal().equals(owner))
                    .orElseThrow(() -> new InspectionCaseException(Code.INSPECTION_CASE_NOT_FOUND, null));
        } catch (InspectionCasePersistenceException exception) {
            log.error("Inspection case lookup failed", exception);
            throw new InspectionCaseException(Code.INSPECTION_CASE_PERSISTENCE_ERROR, null, exception);
        }
    }

    private static InspectionCaseCreation replay(InspectionCase existing, CreateInspectionCaseCommand command,
            String correlationId) {
        if (!existing.equipmentId().equals(command.equipmentId())) {
            throw new InspectionCaseException(Code.IDEMPOTENCY_KEY_CONFLICT, correlationId);
        }
        return new InspectionCaseCreation(existing, true);
    }

    private InspectionCasePersistencePort requirePort(String correlationId) {
        if (port == null) {
            throw new InspectionCaseException(Code.INSPECTION_CASE_UNAVAILABLE, correlationId);
        }
        return port;
    }

    private static String requireOwner(String ownerPrincipal, String correlationId) {
        if (ownerPrincipal == null || ownerPrincipal.isEmpty()
                || ownerPrincipal.codePointCount(0, ownerPrincipal.length()) > MAX_OWNER_PRINCIPAL_CODE_POINTS) {
            throw new InspectionCaseException(Code.INSPECTION_CASE_PROCESSING_ERROR, correlationId);
        }
        return ownerPrincipal;
    }
}

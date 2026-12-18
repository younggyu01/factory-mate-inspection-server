package com.hanium.smartglass.integration.persistence.inspection;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import com.hanium.smartglass.application.inspection.port.out.InspectionCasePersistenceException;
import com.hanium.smartglass.application.inspection.port.out.InspectionCasePersistencePort;
import com.hanium.smartglass.domain.inspection.InspectionCase;
import com.hanium.smartglass.domain.inspection.InspectionCaseStatus;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** DATETIME(6) columns hold UTC wall-clock values; LocalDateTime avoids any driver or JVM time-zone shift. */
@Repository
@Profile("persistence")
public class JdbcInspectionCaseRepository implements InspectionCasePersistencePort {
    private static final String COLUMNS = "case_id, owner_principal, idempotency_key, equipment_id, correlation_id, "
            + "status, created_at, updated_at";

    private final JdbcClient jdbc;

    public JdbcInspectionCaseRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean insert(InspectionCase inspectionCase) {
        try {
            jdbc.sql("INSERT INTO inspection_case (" + COLUMNS + ") VALUES (:caseId, :owner, :key, :equipmentId, "
                            + ":correlationId, :status, :createdAt, :updatedAt)")
                    .param("caseId", inspectionCase.caseId())
                    .param("owner", inspectionCase.ownerPrincipal())
                    .param("key", inspectionCase.idempotencyKey())
                    .param("equipmentId", inspectionCase.equipmentId())
                    .param("correlationId", inspectionCase.correlationId())
                    .param("status", inspectionCase.status().name())
                    .param("createdAt", utc(inspectionCase.createdAt()))
                    .param("updatedAt", utc(inspectionCase.updatedAt()))
                    .update();
            return true;
        } catch (DuplicateKeyException duplicate) {
            return false;
        } catch (DataAccessException exception) {
            throw new InspectionCasePersistenceException("inspection_case insert failed", exception);
        }
    }

    @Override
    public Optional<InspectionCase> findByOwnerAndIdempotencyKey(String ownerPrincipal, String idempotencyKey) {
        try {
            return jdbc.sql("SELECT " + COLUMNS + " FROM inspection_case WHERE owner_principal = :owner "
                            + "AND idempotency_key = :key")
                    .param("owner", ownerPrincipal)
                    .param("key", idempotencyKey)
                    .query(JdbcInspectionCaseRepository::map)
                    .optional();
        } catch (DataAccessException exception) {
            throw new InspectionCasePersistenceException("inspection_case idempotency lookup failed", exception);
        }
    }

    @Override
    public Optional<InspectionCase> findById(String caseId) {
        try {
            return jdbc.sql("SELECT " + COLUMNS + " FROM inspection_case WHERE case_id = :caseId")
                    .param("caseId", caseId)
                    .query(JdbcInspectionCaseRepository::map)
                    .optional();
        } catch (DataAccessException exception) {
            throw new InspectionCasePersistenceException("inspection_case lookup failed", exception);
        }
    }

    private static InspectionCase map(ResultSet rs, int row) throws SQLException {
        return new InspectionCase(rs.getString("case_id"), rs.getString("owner_principal"),
                rs.getString("idempotency_key"), rs.getString("equipment_id"), rs.getString("correlation_id"),
                InspectionCaseStatus.valueOf(rs.getString("status")),
                instant(rs.getObject("created_at", LocalDateTime.class)),
                instant(rs.getObject("updated_at", LocalDateTime.class)));
    }

    private static LocalDateTime utc(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static Instant instant(LocalDateTime utc) {
        return utc.toInstant(ZoneOffset.UTC);
    }
}

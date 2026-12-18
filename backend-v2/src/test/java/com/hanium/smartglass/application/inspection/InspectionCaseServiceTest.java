package com.hanium.smartglass.application.inspection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import com.hanium.smartglass.application.inspection.InspectionCaseException.Code;
import com.hanium.smartglass.domain.inspection.InspectionCase;
import com.hanium.smartglass.domain.inspection.InspectionCaseStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class InspectionCaseServiceTest {
    private static final String KEY = "key-0123456789abcdef";
    private static final Instant NOW = Instant.parse("2026-10-14T05:30:00.123456789Z");

    private InMemoryInspectionCasePort port;
    private InspectionCaseService service;

    @BeforeEach
    void setUp() {
        port = new InMemoryInspectionCasePort();
        service = new InspectionCaseService(port, Clock.fixed(NOW, ZoneOffset.UTC), UUID::randomUUID);
    }

    @Test
    void createsOpenCaseWithServerIssuedIdAndMicrosecondTimestamps() {
        InspectionCaseCreation creation = service.create(command("alice", KEY, "CNC-MILL-01", "corr-1"));

        InspectionCase created = creation.inspectionCase();
        assertThat(creation.replayed()).isFalse();
        assertThat(UUID.fromString(created.caseId()).toString()).isEqualTo(created.caseId());
        assertThat(created.status()).isEqualTo(InspectionCaseStatus.OPEN);
        assertThat(created.ownerPrincipal()).isEqualTo("alice");
        assertThat(created.equipmentId()).isEqualTo("CNC-MILL-01");
        assertThat(created.correlationId()).isEqualTo("corr-1");
        assertThat(created.createdAt()).isEqualTo(Instant.parse("2026-10-14T05:30:00.123456Z"));
        assertThat(created.updatedAt()).isEqualTo(created.createdAt());
        assertThat(port.rows()).containsExactly(created);
    }

    @Test
    void generatesCorrelationIdWhenOmitted() {
        InspectionCase created = service.create(command("alice", KEY, "CNC-MILL-01", null)).inspectionCase();

        assertThat(UUID.fromString(created.correlationId())).isNotNull();
    }

    @Test
    void sameOwnerKeyAndRequestReturnsTheExistingCaseWithoutCreatingAnother() {
        InspectionCase first = service.create(command("alice", KEY, "CNC-MILL-01", "corr-1")).inspectionCase();

        InspectionCaseCreation retry = service.create(command("alice", KEY, "CNC-MILL-01", "corr-retry"));

        assertThat(retry.replayed()).isTrue();
        assertThat(retry.inspectionCase()).isEqualTo(first);
        assertThat(port.rows()).hasSize(1);
    }

    @Test
    void sameOwnerAndKeyWithDifferentEquipmentIsAConflict() {
        service.create(command("alice", KEY, "CNC-MILL-01", "corr-1"));

        assertThatThrownBy(() -> service.create(command("alice", KEY, "CNC-MILL-02", "corr-2")))
                .isInstanceOfSatisfying(InspectionCaseException.class, failure -> {
                    assertThat(failure.code()).isEqualTo(Code.IDEMPOTENCY_KEY_CONFLICT);
                    assertThat(failure.correlationId()).isEqualTo("corr-2");
                });
        assertThat(port.rows()).hasSize(1);
    }

    @Test
    void keysAreScopedPerPrincipal() {
        InspectionCase alice = service.create(command("alice", KEY, "CNC-MILL-01", "c")).inspectionCase();
        InspectionCaseCreation bob = service.create(command("bob", KEY, "CNC-MILL-01", "c"));

        assertThat(bob.replayed()).isFalse();
        assertThat(bob.inspectionCase().caseId()).isNotEqualTo(alice.caseId());
        assertThat(port.rows()).hasSize(2);
    }

    @Test
    void losingTheUniqueConstraintRaceReturnsTheWinner() {
        InspectionCase winner = new InspectionCase(UUID.randomUUID().toString(), "alice", KEY, "CNC-MILL-01", "w",
                InspectionCaseStatus.OPEN, NOW, NOW);
        port.seed(winner);
        port.hideNextIdempotencyLookup();

        InspectionCaseCreation loser = service.create(command("alice", KEY, "CNC-MILL-01", "l"));

        assertThat(loser.replayed()).isTrue();
        assertThat(loser.inspectionCase()).isEqualTo(winner);
        assertThat(port.rows()).hasSize(1);
    }

    @Test
    void losingTheRaceWithDifferentContentIsStillAConflict() {
        port.seed(new InspectionCase(UUID.randomUUID().toString(), "alice", KEY, "CNC-MILL-01", "w",
                InspectionCaseStatus.OPEN, NOW, NOW));
        port.hideNextIdempotencyLookup();

        assertThatThrownBy(() -> service.create(command("alice", KEY, "CNC-MILL-09", "l")))
                .isInstanceOfSatisfying(InspectionCaseException.class,
                        failure -> assertThat(failure.code()).isEqualTo(Code.IDEMPOTENCY_KEY_CONFLICT));
    }

    @Test
    void persistenceFailureIsNeverReportedAsSuccess() {
        port.failAll();

        assertThatThrownBy(() -> service.create(command("alice", KEY, "CNC-MILL-01", "corr-1")))
                .isInstanceOfSatisfying(InspectionCaseException.class, failure -> {
                    assertThat(failure.code()).isEqualTo(Code.INSPECTION_CASE_PERSISTENCE_ERROR);
                    assertThat(failure.correlationId()).isEqualTo("corr-1");
                });
        assertThatThrownBy(() -> service.get("alice", UUID.randomUUID().toString()))
                .isInstanceOfSatisfying(InspectionCaseException.class,
                        failure -> assertThat(failure.code()).isEqualTo(Code.INSPECTION_CASE_PERSISTENCE_ERROR));
    }

    @Test
    void ownerCanReadOwnCaseButOtherPrincipalsSeeNotFound() {
        InspectionCase created = service.create(command("alice", KEY, "CNC-MILL-01", "c")).inspectionCase();

        assertThat(service.get("alice", created.caseId())).isEqualTo(created);
        assertThatThrownBy(() -> service.get("bob", created.caseId()))
                .isInstanceOfSatisfying(InspectionCaseException.class,
                        failure -> assertThat(failure.code()).isEqualTo(Code.INSPECTION_CASE_NOT_FOUND));
        assertThatThrownBy(() -> service.get("alice", UUID.randomUUID().toString()))
                .isInstanceOfSatisfying(InspectionCaseException.class,
                        failure -> assertThat(failure.code()).isEqualTo(Code.INSPECTION_CASE_NOT_FOUND));
    }

    @Test
    void withoutPersistenceEveryOperationIsExplicitlyUnavailable() {
        var disabled = new InspectionCaseService(null, Clock.systemUTC(), UUID::randomUUID);

        assertThatThrownBy(() -> disabled.create(command("alice", KEY, "CNC-MILL-01", "corr-1")))
                .isInstanceOfSatisfying(InspectionCaseException.class,
                        failure -> assertThat(failure.code()).isEqualTo(Code.INSPECTION_CASE_UNAVAILABLE));
        assertThatThrownBy(() -> disabled.get("alice", UUID.randomUUID().toString()))
                .isInstanceOfSatisfying(InspectionCaseException.class,
                        failure -> assertThat(failure.code()).isEqualTo(Code.INSPECTION_CASE_UNAVAILABLE));
    }

    @Test
    void missingOrOverlongPrincipalIsAProcessingErrorAndStoresNothing() {
        assertThatThrownBy(() -> service.create(command(null, KEY, "CNC-MILL-01", "c")))
                .isInstanceOfSatisfying(InspectionCaseException.class,
                        failure -> assertThat(failure.code()).isEqualTo(Code.INSPECTION_CASE_PROCESSING_ERROR));
        assertThatThrownBy(() -> service.create(command("p".repeat(256), KEY, "CNC-MILL-01", "c")))
                .isInstanceOfSatisfying(InspectionCaseException.class,
                        failure -> assertThat(failure.code()).isEqualTo(Code.INSPECTION_CASE_PROCESSING_ERROR));
        assertThat(port.rows()).isEmpty();
    }

    private static CreateInspectionCaseCommand command(String owner, String key, String equipmentId, String correlationId) {
        return new CreateInspectionCaseCommand(owner, key, equipmentId, correlationId);
    }
}

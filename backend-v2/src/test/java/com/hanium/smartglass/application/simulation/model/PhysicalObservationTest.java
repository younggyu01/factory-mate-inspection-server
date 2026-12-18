package com.hanium.smartglass.application.simulation.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;

import org.junit.jupiter.api.Test;

class PhysicalObservationTest {

    private static final Instant CAPTURED_AT = Instant.parse("2026-08-21T01:02:03Z");

    @Test
    void preservesOptionalMetadataWithoutNormalization() {
        PhysicalObservation observation = observation(
                "correlation",
                "CNC-MILL-01",
                PhysicalObservationSourceType.PREPARED,
                InspectionIntent.INSPECT,
                InspectionTarget.SPINDLE_AREA,
                SceneCondition.NOMINAL,
                "  keep worker wording exactly  ",
                CAPTURED_AT);

        assertThat(observation.workerQuestion())
                .isEqualTo("  keep worker wording exactly  ");
        assertThat(observation.capturedAt()).isSameAs(CAPTURED_AT);
    }

    @Test
    void allowsOptionalMetadataToBeNull() {
        PhysicalObservation observation = observation(
                "correlation",
                "CNC-MILL-01",
                PhysicalObservationSourceType.PREPARED,
                InspectionIntent.INSPECT,
                InspectionTarget.SPINDLE_AREA,
                SceneCondition.NOMINAL,
                null,
                null);

        assertThat(observation.workerQuestion()).isNull();
        assertThat(observation.capturedAt()).isNull();
    }

    @Test
    void rejectsNullOrBlankCorrelationId() {
        assertThatThrownBy(() -> validObservationWithIdentity(null, "CNC-MILL-01"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> validObservationWithIdentity("   ", "CNC-MILL-01"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsNullOrBlankEquipmentId() {
        assertThatThrownBy(() -> validObservationWithIdentity("correlation", null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> validObservationWithIdentity("correlation", "\t"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsNullRequiredEnumFields() {
        assertThatThrownBy(() -> observation(
                "correlation", "equipment", null, InspectionIntent.INSPECT,
                InspectionTarget.SPINDLE_AREA, SceneCondition.NOMINAL, null, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> observation(
                "correlation", "equipment", PhysicalObservationSourceType.PREPARED, null,
                InspectionTarget.SPINDLE_AREA, SceneCondition.NOMINAL, null, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> observation(
                "correlation", "equipment", PhysicalObservationSourceType.PREPARED,
                InspectionIntent.INSPECT, null, SceneCondition.NOMINAL, null, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> observation(
                "correlation", "equipment", PhysicalObservationSourceType.PREPARED,
                InspectionIntent.INSPECT, InspectionTarget.SPINDLE_AREA, null, null, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void commandRejectsNullObservation() {
        assertThatThrownBy(() -> new RunSpindleInspectionSimulationCommand(null, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("observation must not be null");
    }

    private static PhysicalObservation validObservationWithIdentity(
            String correlationId,
            String equipmentId
    ) {
        return observation(
                correlationId,
                equipmentId,
                PhysicalObservationSourceType.PREPARED,
                InspectionIntent.INSPECT,
                InspectionTarget.SPINDLE_AREA,
                SceneCondition.NOMINAL,
                null,
                null);
    }

    private static PhysicalObservation observation(
            String correlationId,
            String equipmentId,
            PhysicalObservationSourceType sourceType,
            InspectionIntent intent,
            InspectionTarget inspectionTarget,
            SceneCondition sceneCondition,
            String workerQuestion,
            Instant capturedAt
    ) {
        return new PhysicalObservation(
                correlationId,
                equipmentId,
                sourceType,
                intent,
                inspectionTarget,
                sceneCondition,
                workerQuestion,
                capturedAt);
    }
}

package com.hanium.smartglass.application.simulation.model;

import static com.hanium.smartglass.application.simulation.model.PlacementValidationResult.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class PlacementValidationResultTest {
    // Independent table, not derived from a production validator.
    private static final Map<String, String> TRUTH = Map.ofEntries(
            Map.entry("NOMINAL/true/false/CLEAR", "MATCHED"),
            Map.entry("NOMINAL/false/false/CLEAR", "MISMATCH"),
            Map.entry("NOMINAL/true/true/APPROVED_OBSTACLE_PLACEMENT", "MISMATCH"),
            Map.entry("NOMINAL/false/true/APPROVED_OBSTACLE_PLACEMENT", "MISMATCH"),
            Map.entry("NOMINAL/true/true/UNEXPECTED", "MISMATCH"),
            Map.entry("NOMINAL/false/true/UNEXPECTED", "MISMATCH"),
            Map.entry("KNOWN_OBSTACLE_PRESENT/true/false/CLEAR", "MISMATCH"),
            Map.entry("KNOWN_OBSTACLE_PRESENT/false/false/CLEAR", "MISMATCH"),
            Map.entry("KNOWN_OBSTACLE_PRESENT/true/true/APPROVED_OBSTACLE_PLACEMENT", "MATCHED"),
            Map.entry("KNOWN_OBSTACLE_PRESENT/false/true/APPROVED_OBSTACLE_PLACEMENT", "MISMATCH"),
            Map.entry("KNOWN_OBSTACLE_PRESENT/true/true/UNEXPECTED", "MISMATCH"),
            Map.entry("KNOWN_OBSTACLE_PRESENT/false/true/UNEXPECTED", "MISMATCH"));

    static Stream<Arguments> truthCases() {
        Stream.Builder<Arguments> cases = Stream.builder();
        for (String condition : new String[]{"NOMINAL", "KNOWN_OBSTACLE_PRESENT"}) {
            for (boolean baseline : new boolean[]{true, false}) {
                for (boolean presence : new boolean[]{true, false}) {
                    for (String placement : new String[]{"CLEAR", "APPROVED_OBSTACLE_PLACEMENT", "UNEXPECTED"}) {
                        for (String declared : new String[]{"MATCHED", "MISMATCH"}) {
                            String key = condition + "/" + baseline + "/" + presence + "/" + placement;
                            cases.add(Arguments.of(condition, baseline, presence, placement,
                                    declared, declared.equals(TRUTH.get(key))));
                        }
                    }
                }
            }
        }
        return cases.build();
    }

    @ParameterizedTest(name = "{0}/{1}/{2}/{3}/{4}")
    @MethodSource("truthCases")
    void all48ConstructorTruthCombinations(String condition, boolean baseline, boolean presence,
            String placement, String declared, boolean accepted) {
        if (accepted) {
            assertEquals(declared, result(condition, baseline, presence, placement, declared,
                    "synthetic-corr-001").validationOutcome());
        } else {
            assertThrows(ContractException.class, () -> result(condition, baseline, presence,
                    placement, declared, "synthetic-corr-001"));
        }
    }

    @Test
    void independentOracleCounts() {
        assertEquals(48, truthCases().count());
        assertEquals(12, TRUTH.size());
        assertEquals(2, TRUTH.values().stream().filter("MATCHED"::equals).count());
        assertEquals(10, TRUTH.values().stream().filter("MISMATCH"::equals).count());
    }

    @Test
    void publicConstructorsCannotBypassNestedInvariants() {
        assertThrows(ContractException.class, () -> new RequestedState("NOMINAL", "OTHER"));
        assertThrows(ContractException.class, () -> new ObservedState(true, false, "UNEXPECTED"));
        assertThrows(ContractException.class, () -> new SceneIdentity(
                "synthetic-scene", "r1", "b".repeat(64), null, "FULL_CLOSURE"));
        assertThrows(ContractException.class, () -> new SceneIdentity(
                "synthetic-scene", "r1", "b".repeat(64), "d".repeat(64), "ROOT_ONLY"));
        assertThrows(ContractException.class, () -> new Checks(
                "PERFORMED_OK", "PERFORMED_OK", "PERFORMED_OK", "PERFORMED_OK",
                "NOT_PERFORMED", "NOT_PERFORMED", "NOT_PERFORMED"));
        assertThrows(ContractException.class, () -> provenance("2026-02-30T00:00:00.000Z"));
        assertThrows(ContractException.class, () -> provenance("2026-09-22T10:15:29.123Z"));
        assertThrows(ContractException.class, () -> new PlacementValidationResult(
                "2.0", "PLACEMENT_STATE_VALIDATION", "8e2c1a40-5b3d-4f11-9a7e-6c0d2b8f4e39",
                "synthetic", "CNC_SPINDLE_INSPECTION", "CNC_CELL_V1", "UR10E", "SPINDLE_AREA",
                "COMPLETED", "MATCHED", null, null, null, null, null, null, "synthetic-evidence"));
    }

    @Test
    void correlationScalarLengthBlankAndPreservation() {
        for (String invalid : new String[]{"", "\u0085\u00a0", "\ud800", "\udfff", "😀".repeat(129)}) {
            assertThrows(ContractException.class,
                    () -> result("NOMINAL", true, false, "CLEAR", "MATCHED", invalid));
        }
        for (String valid : new String[]{"😀".repeat(128), " \t synthetic-id \u00a0 ", "\u200b"}) {
            assertEquals(valid, result("NOMINAL", true, false, "CLEAR", "MATCHED", valid).correlationId());
        }
    }

    private static RuntimeProvenance provenance(String completedAt) {
        return new RuntimeProvenance("ISAAC", "synthetic-contract-only", "a".repeat(40), false,
                "3f7b9d22-1c44-4a6e-8b05-7e91c3a0d5f8", "b1d5e7a3-9f28-4c60-bb14-2a6f8e4d1c07",
                "2026-09-22T10:15:30.123Z", completedAt);
    }

    private static PlacementValidationResult result(String condition, boolean baseline,
            boolean presence, String placement, String outcome, String correlation) {
        return new PlacementValidationResult("2.0", "PLACEMENT_STATE_VALIDATION",
                "8e2c1a40-5b3d-4f11-9a7e-6c0d2b8f4e39", correlation,
                "CNC_SPINDLE_INSPECTION", "CNC_CELL_V1", "UR10E", "SPINDLE_AREA",
                "COMPLETED", outcome, new RequestedState(condition, "SPINDLE_AREA"),
                new ObservedState(baseline, presence, placement),
                new Checks("PERFORMED_OK", "PERFORMED_OK", "PERFORMED_OK",
                        "NOT_PERFORMED", "NOT_PERFORMED", "NOT_PERFORMED", "NOT_PERFORMED"),
                provenance("2026-09-22T10:15:41.987Z"),
                new SceneIdentity("synthetic-scene", "r1", "b".repeat(64), null, "ROOT_ONLY"),
                new MappingIdentity("synthetic-mapping", "r1", "c".repeat(64)), "synthetic-evidence");
    }
}


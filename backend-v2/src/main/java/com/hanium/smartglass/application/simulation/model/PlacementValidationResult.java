package com.hanium.smartglass.application.simulation.model;

import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.util.Set;

/**
 * Immutable v2 placement facts. Construction checks consistency, not runtime authenticity.
 * No collision, reachability, planning or trajectory execution is claimed.
 */
public record PlacementValidationResult(
        String resultSchemaVersion, String resultKind,
        String simulationRunId, String correlationId,
        String scenarioType, String sceneVersion, String robotType, String inspectionTarget,
        String completionStatus, String validationOutcome,
        RequestedState requestedState, ObservedState observedState, Checks checks,
        RuntimeProvenance runtimeProvenance, SceneIdentity sceneIdentity,
        MappingIdentity mappingIdentity, String evidenceRef) {

    public PlacementValidationResult {
        exact(resultSchemaVersion, "2.0");
        exact(resultKind, "PLACEMENT_STATE_VALIDATION");
        uuid(simulationRunId);
        nonblankId(correlationId);
        exact(scenarioType, "CNC_SPINDLE_INSPECTION");
        exact(sceneVersion, "CNC_CELL_V1");
        exact(robotType, "UR10E");
        exact(inspectionTarget, "SPINDLE_AREA");
        exact(completionStatus, "COMPLETED");
        oneOf(validationOutcome, "MATCHED", "MISMATCH");
        require(requestedState != null && observedState != null && checks != null
                && runtimeProvenance != null && sceneIdentity != null && mappingIdentity != null);
        serverId(evidenceRef);
        require(inspectionTarget.equals(requestedState.inspectionTarget()));
        boolean matched = observedState.baselineAnchorsRestored()
                && (requestedState.sceneCondition().equals("NOMINAL")
                        ? !observedState.obstacleEffectivePresence()
                        : observedState.obstacleEffectivePresence()
                            && observedState.placementClass().equals("APPROVED_OBSTACLE_PLACEMENT"));
        require(validationOutcome.equals(matched ? "MATCHED" : "MISMATCH"));
    }

    public record RequestedState(String sceneCondition, String inspectionTarget) {
        public RequestedState {
            oneOf(sceneCondition, "NOMINAL", "KNOWN_OBSTACLE_PRESENT");
            exact(inspectionTarget, "SPINDLE_AREA");
        }
    }

    /** Final, post-apply anchors; reset's pre-apply postcondition is a separate check. */
    public record ObservedState(boolean baselineAnchorsRestored,
            boolean obstacleEffectivePresence, String placementClass) {
        public ObservedState {
            oneOf(placementClass, "CLEAR", "APPROVED_OBSTACLE_PLACEMENT", "UNEXPECTED");
            require(obstacleEffectivePresence != placementClass.equals("CLEAR"));
        }
    }

    public record Checks(String sceneLoaded, String reset, String semanticReadBack,
            String collision, String reachability, String planning, String trajectoryExecution) {
        public Checks {
            exact(sceneLoaded, "PERFORMED_OK");
            exact(reset, "PERFORMED_OK");
            exact(semanticReadBack, "PERFORMED_OK");
            exact(collision, "NOT_PERFORMED");
            exact(reachability, "NOT_PERFORMED");
            exact(planning, "NOT_PERFORMED");
            exact(trajectoryExecution, "NOT_PERFORMED");
        }
    }

    public record RuntimeProvenance(String runtimeType, String runtimeVersion,
            String workerSourceRevision, boolean workerSourceClean,
            String executionId, String resetSequenceId, String startedAt, String completedAt) {
        public RuntimeProvenance {
            exact(runtimeType, "ISAAC");
            serverId(runtimeVersion);
            pattern(workerSourceRevision, "(?:[0-9a-f]{40}|[0-9a-f]{64})");
            uuid(executionId);
            uuid(resetSequenceId);
            require(!timestamp(completedAt).isBefore(timestamp(startedAt)));
        }
    }

    public record SceneIdentity(String sceneLogicalId, String sceneRevision,
            String rootAssetSha256, String assetClosureSha256, String assetClosureCoverage) {
        public SceneIdentity {
            serverId(sceneLogicalId);
            serverId(sceneRevision);
            hash(rootAssetSha256);
            oneOf(assetClosureCoverage, "ROOT_ONLY", "FULL_CLOSURE");
            if (assetClosureCoverage.equals("ROOT_ONLY")) {
                require(assetClosureSha256 == null);
            } else {
                hash(assetClosureSha256);
            }
        }
    }

    public record MappingIdentity(String mappingLogicalId, String mappingRevision,
            String mappingSha256) {
        public MappingIdentity {
            serverId(mappingLogicalId);
            serverId(mappingRevision);
            hash(mappingSha256);
        }
    }

    /** Public-safe local contract exception: never includes payload, parser cause or credentials. */
    public static final class ContractException extends IllegalArgumentException {
        public ContractException() {
            super("Invalid placement v2 contract");
        }
    }

    public static void require(boolean condition) {
        if (!condition) {
            throw new ContractException();
        }
    }

    public static void scalar(String value) {
        require(value != null);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (Character.isHighSurrogate(c)) {
                require(i + 1 < value.length() && Character.isLowSurrogate(value.charAt(i + 1)));
                i++;
            } else {
                require(!Character.isLowSurrogate(c));
            }
        }
    }

    public static void nonblankId(String value) {
        scalar(value);
        int count = value.codePointCount(0, value.length());
        require(count >= 1 && count <= 128);
        require(value.codePoints().anyMatch(cp -> !isContractBlank(cp)));
    }

    private static boolean isContractBlank(int cp) {
        return (cp >= 0x9 && cp <= 0xd) || (cp >= 0x1c && cp <= 0x1f)
                || cp == 0x20 || cp == 0x85 || cp == 0xa0 || cp == 0x1680
                || (cp >= 0x2000 && cp <= 0x200a) || cp == 0x2028 || cp == 0x2029
                || cp == 0x202f || cp == 0x205f || cp == 0x3000;
    }

    public static void uuid(String value) {
        pattern(value, "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    }

    public static void serverId(String value) {
        pattern(value, "[A-Za-z0-9._:-]{1,128}");
    }

    private static void hash(String value) {
        pattern(value, "[0-9a-f]{64}");
    }

    private static void pattern(String value, String regex) {
        scalar(value);
        require(value.matches(regex));
    }

    private static void exact(String value, String expected) {
        scalar(value);
        require(expected.equals(value));
    }

    private static void oneOf(String value, String... choices) {
        scalar(value);
        require(Set.of(choices).contains(value));
    }

    private static LocalDateTime timestamp(String value) {
        pattern(value, "[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}\\.[0-9]{3}Z");
        try {
            int year = Integer.parseInt(value.substring(0, 4));
            require(year >= 1);
            return LocalDateTime.of(year,
                    Integer.parseInt(value.substring(5, 7)),
                    Integer.parseInt(value.substring(8, 10)),
                    Integer.parseInt(value.substring(11, 13)),
                    Integer.parseInt(value.substring(14, 16)),
                    Integer.parseInt(value.substring(17, 19)),
                    Integer.parseInt(value.substring(20, 23)) * 1_000_000);
        } catch (DateTimeException exception) {
            throw new ContractException();
        }
    }
}


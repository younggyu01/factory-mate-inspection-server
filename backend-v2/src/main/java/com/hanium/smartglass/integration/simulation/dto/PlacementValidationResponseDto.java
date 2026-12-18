package com.hanium.smartglass.integration.simulation.dto;

import static com.hanium.smartglass.application.simulation.model.PlacementValidationResult.require;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

import com.hanium.smartglass.application.simulation.model.PlacementValidationResult;
import com.hanium.smartglass.application.simulation.model.PlacementValidationResult.*;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Dedicated raw decoder. Not a Spring bean and not a generic Jackson POJO binding target. */
public record PlacementValidationResponseDto(PlacementValidationResult result) {
    public static final int MAX_BODY_BYTES = 64 * 1024;
    private static final JsonMapper MAPPER = strictMapper();

    public PlacementValidationResponseDto {
        require(result != null);
    }

    private static JsonMapper strictMapper() {
        var factory = JsonFactory.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION);
        for (JsonReadFeature feature : JsonReadFeature.values()) {
            factory.disable(feature);
        }
        return JsonMapper.builder(factory.build())
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
    }

    public static PlacementValidationResponseDto decode(byte[] raw) {
        require(raw != null && raw.length <= MAX_BODY_BYTES);
        try {
            String json = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(raw)).toString();
            require(!json.startsWith("\ufeff"));
            JsonNode n = MAPPER.readTree(json);
            keys(n, "resultSchemaVersion", "resultKind", "simulationRunId", "correlationId",
                    "scenarioType", "sceneVersion", "robotType", "inspectionTarget",
                    "completionStatus", "validationOutcome", "requestedState", "observedState",
                    "checks", "runtimeProvenance", "sceneIdentity", "mappingIdentity", "evidenceRef");
            JsonNode r = n.get("requestedState");
            keys(r, "sceneCondition", "inspectionTarget");
            JsonNode o = n.get("observedState");
            keys(o, "baselineAnchorsRestored", "obstacleEffectivePresence", "placementClass");
            JsonNode c = n.get("checks");
            keys(c, "sceneLoaded", "reset", "semanticReadBack", "collision", "reachability",
                    "planning", "trajectoryExecution");
            JsonNode p = n.get("runtimeProvenance");
            keys(p, "runtimeType", "runtimeVersion", "workerSourceRevision", "workerSourceClean",
                    "executionId", "resetSequenceId", "startedAt", "completedAt");
            JsonNode s = n.get("sceneIdentity");
            keys(s, "sceneLogicalId", "sceneRevision", "rootAssetSha256", "assetClosureSha256",
                    "assetClosureCoverage");
            JsonNode m = n.get("mappingIdentity");
            keys(m, "mappingLogicalId", "mappingRevision", "mappingSha256");
            return new PlacementValidationResponseDto(new PlacementValidationResult(
                    string(n, "resultSchemaVersion"), string(n, "resultKind"),
                    string(n, "simulationRunId"), string(n, "correlationId"),
                    string(n, "scenarioType"), string(n, "sceneVersion"), string(n, "robotType"),
                    string(n, "inspectionTarget"), string(n, "completionStatus"),
                    string(n, "validationOutcome"),
                    new RequestedState(string(r, "sceneCondition"), string(r, "inspectionTarget")),
                    new ObservedState(bool(o, "baselineAnchorsRestored"),
                            bool(o, "obstacleEffectivePresence"), string(o, "placementClass")),
                    new Checks(string(c, "sceneLoaded"), string(c, "reset"),
                            string(c, "semanticReadBack"), string(c, "collision"),
                            string(c, "reachability"), string(c, "planning"), string(c, "trajectoryExecution")),
                    new RuntimeProvenance(string(p, "runtimeType"), string(p, "runtimeVersion"),
                            string(p, "workerSourceRevision"), bool(p, "workerSourceClean"),
                            string(p, "executionId"), string(p, "resetSequenceId"),
                            string(p, "startedAt"), string(p, "completedAt")),
                    new SceneIdentity(string(s, "sceneLogicalId"), string(s, "sceneRevision"),
                            string(s, "rootAssetSha256"),
                            s.get("assetClosureSha256").isNull() ? null : string(s, "assetClosureSha256"),
                            string(s, "assetClosureCoverage")),
                    new MappingIdentity(string(m, "mappingLogicalId"), string(m, "mappingRevision"),
                            string(m, "mappingSha256")),
                    string(n, "evidenceRef")));
        } catch (CharacterCodingException | RuntimeException exception) {
            // Deliberately do not attach a parser exception: it can include source payload.
            throw new ContractException();
        }
    }

    private static void keys(JsonNode node, String... expected) {
        require(node != null && node.isObject());
        require(new HashSet<>(node.propertyNames()).equals(Set.of(expected)));
    }

    private static String string(JsonNode node, String name) {
        JsonNode value = node.get(name);
        require(value != null && value.isString());
        return value.stringValue();
    }

    private static boolean bool(JsonNode node, String name) {
        JsonNode value = node.get(name);
        require(value != null && value.isBoolean());
        return value.booleanValue();
    }
}


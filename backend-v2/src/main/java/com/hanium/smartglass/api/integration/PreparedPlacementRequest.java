package com.hanium.smartglass.api.integration;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

import com.hanium.smartglass.application.integration.PreparedPlacementCommand;
import com.hanium.smartglass.application.integration.PreparedPlacementException;
import com.hanium.smartglass.application.simulation.model.InspectionIntent;
import com.hanium.smartglass.application.simulation.model.InspectionTarget;
import com.hanium.smartglass.application.simulation.model.PhysicalObservationSourceType;
import com.hanium.smartglass.application.simulation.model.PlacementValidationResult;
import com.hanium.smartglass.application.simulation.model.SceneCondition;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Dedicated strict public decoder; it does not change any global Jackson policy. */
public record PreparedPlacementRequest(String correlationId, String equipmentId,
        PhysicalObservationSourceType sourceType, InspectionIntent intent,
        InspectionTarget inspectionTarget, SceneCondition sceneCondition) {
    public static final int MAX_BODY_BYTES = 4096;
    private static final Set<String> KEYS = Set.of("correlationId", "equipmentId", "sourceType",
            "intent", "inspectionTarget", "sceneCondition");
    private static final JsonMapper MAPPER = strictMapper();

    private static JsonMapper strictMapper() {
        var factory = JsonFactory.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION);
        for (JsonReadFeature feature : JsonReadFeature.values()) { factory.disable(feature); }
        return JsonMapper.builder(factory.build()).enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
    }

    public static PreparedPlacementRequest decode(byte[] bytes) {
        try {
            require(bytes != null && bytes.length <= MAX_BODY_BYTES);
            String json = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
            require(!json.startsWith("\ufeff"));
            JsonNode node = MAPPER.readTree(json);
            require(node != null && node.isObject() && new HashSet<>(node.propertyNames()).equals(KEYS));
            String correlationId = string(node, "correlationId");
            String equipmentId = string(node, "equipmentId");
            PlacementValidationResult.nonblankId(correlationId);
            PlacementValidationResult.nonblankId(equipmentId);
            require(string(node, "sourceType").equals("PREPARED"));
            require(string(node, "intent").equals("INSPECT"));
            require(string(node, "inspectionTarget").equals("SPINDLE_AREA"));
            String scene = string(node, "sceneCondition");
            require(scene.equals("NOMINAL") || scene.equals("KNOWN_OBSTACLE_PRESENT"));
            // sourceType is a literal confirmation, not a client-selected provenance enum.
            return new PreparedPlacementRequest(correlationId, equipmentId, PhysicalObservationSourceType.PREPARED,
                    InspectionIntent.INSPECT, InspectionTarget.SPINDLE_AREA,
                    scene.equals("NOMINAL") ? SceneCondition.NOMINAL : SceneCondition.KNOWN_OBSTACLE_PRESENT);
        } catch (CharacterCodingException | RuntimeException exception) {
            throw PreparedPlacementException.invalid();
        }
    }

    public PreparedPlacementCommand toCommand(String authenticatedPrincipal) {
        return new PreparedPlacementCommand(correlationId, equipmentId, intent, inspectionTarget,
                sceneCondition, authenticatedPrincipal);
    }

    private static String string(JsonNode node, String key) {
        JsonNode value = node.get(key);
        require(value != null && value.isString());
        return value.stringValue();
    }

    private static void require(boolean condition) {
        if (!condition) { throw PreparedPlacementException.invalid(); }
    }
}

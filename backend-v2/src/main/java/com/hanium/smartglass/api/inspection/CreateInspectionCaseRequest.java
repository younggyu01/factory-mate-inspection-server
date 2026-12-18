package com.hanium.smartglass.api.inspection;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

import com.hanium.smartglass.application.inspection.CreateInspectionCaseCommand;
import com.hanium.smartglass.application.inspection.InspectionCaseException;
import com.hanium.smartglass.application.inspection.InspectionCaseException.Code;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Strict public decoder: equipmentId is required, correlationId is optional, nothing else is accepted. */
public record CreateInspectionCaseRequest(String equipmentId, String correlationId) {
    public static final int MAX_BODY_BYTES = 4096;
    public static final int MAX_TEXT_CODE_POINTS = 128;
    private static final Set<String> ALLOWED_KEYS = Set.of("equipmentId", "correlationId");
    private static final JsonMapper MAPPER = strictMapper();

    private static JsonMapper strictMapper() {
        var factory = JsonFactory.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION);
        for (JsonReadFeature feature : JsonReadFeature.values()) { factory.disable(feature); }
        return JsonMapper.builder(factory.build()).enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
    }

    public static CreateInspectionCaseRequest decode(byte[] bytes) {
        try {
            require(bytes != null && bytes.length <= MAX_BODY_BYTES);
            String json = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
            require(!json.startsWith("﻿"));
            JsonNode node = MAPPER.readTree(json);
            require(node != null && node.isObject());
            Set<String> keys = new HashSet<>(node.propertyNames());
            require(keys.contains("equipmentId") && ALLOWED_KEYS.containsAll(keys));
            String equipmentId = text(node.get("equipmentId"));
            String correlationId = keys.contains("correlationId") ? text(node.get("correlationId")) : null;
            return new CreateInspectionCaseRequest(equipmentId, correlationId);
        } catch (CharacterCodingException | RuntimeException exception) {
            throw new InspectionCaseException(Code.INVALID_INSPECTION_CASE_REQUEST, null);
        }
    }

    public CreateInspectionCaseCommand toCommand(String ownerPrincipal, String idempotencyKey) {
        return new CreateInspectionCaseCommand(ownerPrincipal, idempotencyKey, equipmentId, correlationId);
    }

    private static String text(JsonNode value) {
        require(value != null && value.isString());
        String text = value.stringValue();
        require(!text.isBlank() && text.codePointCount(0, text.length()) <= MAX_TEXT_CODE_POINTS);
        // Lone surrogates can arrive through JSON escapes and cannot be stored as utf8mb4.
        require(text.codePoints().noneMatch(cp -> Character.isISOControl(cp)
                || Character.getType(cp) == Character.SURROGATE));
        return text;
    }

    private static void require(boolean condition) {
        if (!condition) { throw new InspectionCaseException(Code.INVALID_INSPECTION_CASE_REQUEST, null); }
    }
}

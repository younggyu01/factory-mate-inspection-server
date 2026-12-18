package com.hanium.smartglass.api.inspection;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hanium.smartglass.application.inspection.InspectionCaseException;
import com.hanium.smartglass.application.inspection.InspectionCaseException.Code;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CreateInspectionCaseRequestTest {

    @Test
    void decodesRequiredEquipmentAndOptionalCorrelation() {
        assertThat(decode("{\"equipmentId\":\"CNC-MILL-01\",\"correlationId\":\"corr-1\"}"))
                .isEqualTo(new CreateInspectionCaseRequest("CNC-MILL-01", "corr-1"));
        assertThat(decode("{\"equipmentId\":\"CNC-MILL-01\"}"))
                .isEqualTo(new CreateInspectionCaseRequest("CNC-MILL-01", null));
    }

    @Test
    void lengthIsCountedInUnicodeCodePoints() {
        String emoji = "🔧".repeat(128);
        assertThat(decode("{\"equipmentId\":\"" + emoji + "\"}").equipmentId()).isEqualTo(emoji);
        assertInvalid("{\"equipmentId\":\"" + "a".repeat(129) + "\"}");
        assertInvalid("{\"equipmentId\":\"E\",\"correlationId\":\"" + "c".repeat(129) + "\"}");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            "[]",
            "null",
            "{\"equipmentId\":null}",
            "{\"equipmentId\":1}",
            "{\"equipmentId\":\"\"}",
            "{\"equipmentId\":\"   \"}",
            "{\"equipmentId\":\"CNC\\u0000\"}",
            "{\"equipmentId\":\"CNC\\n01\"}",
            "{\"equipmentId\":\"CNC\\ud800\"}",
            "{\"equipmentId\":\"CNC\",\"correlationId\":null}",
            "{\"equipmentId\":\"CNC\",\"correlationId\":\"\"}",
            "{\"equipmentId\":\"CNC\",\"caseId\":\"0d2d3f7e-1c8a-4c55-9d8e-3a0f6b1c2d3e\"}",
            "{\"equipmentId\":\"CNC\",\"status\":\"CLOSED\"}",
            "{\"equipmentId\":\"A\",\"equipmentId\":\"B\"}",
            "{\"equipmentId\":\"CNC\"} {}",
            "{'equipmentId':'CNC'}",
            "{\"equipmentId\":\"CNC\",}"
    })
    void rejectsMalformedOrUnexpectedContent(String json) {
        assertInvalid(json);
    }

    @Test
    void rejectsBomMalformedUtf8AndOversizedBodies() {
        assertInvalidBytes(("﻿{\"equipmentId\":\"CNC\"}").getBytes(UTF_8));
        assertInvalidBytes(new byte[] {'{', '"', 'e', '"', ':', '"', (byte) 0xC3, '"', '}'});
        byte[] padded = ("{\"equipmentId\":\"CNC\"}" + " ".repeat(CreateInspectionCaseRequest.MAX_BODY_BYTES)).getBytes(UTF_8);
        assertInvalidBytes(padded);
    }

    private static CreateInspectionCaseRequest decode(String json) {
        return CreateInspectionCaseRequest.decode(json.getBytes(UTF_8));
    }

    private static void assertInvalid(String json) {
        assertInvalidBytes(json.getBytes(UTF_8));
    }

    private static void assertInvalidBytes(byte[] bytes) {
        assertThatThrownBy(() -> CreateInspectionCaseRequest.decode(bytes))
                .isInstanceOfSatisfying(InspectionCaseException.class,
                        failure -> assertThat(failure.code()).isEqualTo(Code.INVALID_INSPECTION_CASE_REQUEST));
    }
}

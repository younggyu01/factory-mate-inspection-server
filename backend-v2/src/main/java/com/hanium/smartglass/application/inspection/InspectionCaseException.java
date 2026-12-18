package com.hanium.smartglass.application.inspection;

/** Public-safe failure metadata; causes are never exposed through the public response. */
public final class InspectionCaseException extends RuntimeException {
    public enum Code {
        INVALID_INSPECTION_CASE_REQUEST, UNSUPPORTED_INSPECTION_CASE_MEDIA_TYPE, INVALID_IDEMPOTENCY_KEY,
        INVALID_CASE_ID, INSPECTION_CASE_NOT_FOUND, IDEMPOTENCY_KEY_CONFLICT, INSPECTION_CASE_UNAVAILABLE,
        INSPECTION_CASE_PERSISTENCE_ERROR, INSPECTION_CASE_PROCESSING_ERROR
    }

    private final Code code;
    private final String correlationId;

    public InspectionCaseException(Code code, String correlationId) {
        super(code.name());
        this.code = code;
        this.correlationId = correlationId;
    }

    public InspectionCaseException(Code code, String correlationId, Throwable cause) {
        super(code.name(), cause);
        this.code = code;
        this.correlationId = correlationId;
    }

    public Code code() { return code; }
    public String correlationId() { return correlationId; }
}

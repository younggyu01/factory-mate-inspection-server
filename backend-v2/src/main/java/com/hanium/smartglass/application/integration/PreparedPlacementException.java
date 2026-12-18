package com.hanium.smartglass.application.integration;

/** Public-safe failure metadata; raw peer exceptions and bodies are never retained. */
public final class PreparedPlacementException extends RuntimeException {
    public enum Code {
        INVALID_PLACEMENT_REQUEST, UNSUPPORTED_PLACEMENT_MEDIA_TYPE,
        PLACEMENT_UNAVAILABLE, PLACEMENT_TIMEOUT, PLACEMENT_UPSTREAM_ERROR,
        PLACEMENT_INVALID_RESPONSE, PLACEMENT_PROCESSING_ERROR
    }

    private final Code code;
    private final String correlationId;
    private final Integer upstreamStatus;

    public PreparedPlacementException(Code code, String correlationId, Integer upstreamStatus) {
        super(code.name());
        this.code = code;
        this.correlationId = correlationId;
        this.upstreamStatus = upstreamStatus;
    }

    public Code code() { return code; }
    public String correlationId() { return correlationId; }
    public Integer upstreamStatus() { return upstreamStatus; }

    public static PreparedPlacementException invalid() {
        return new PreparedPlacementException(Code.INVALID_PLACEMENT_REQUEST, null, null);
    }
}

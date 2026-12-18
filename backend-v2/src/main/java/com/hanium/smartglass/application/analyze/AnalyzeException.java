package com.hanium.smartglass.application.analyze;

public final class AnalyzeException extends RuntimeException {

    private final AnalyzeErrorCode errorCode;
    private final String correlationId;
    private final Integer upstreamStatus;

    public AnalyzeException(AnalyzeErrorCode errorCode, String correlationId) {
        this(errorCode, correlationId, null, null);
    }

    public AnalyzeException(AnalyzeErrorCode errorCode, String correlationId, Throwable cause) {
        this(errorCode, correlationId, null, cause);
    }

    public AnalyzeException(
            AnalyzeErrorCode errorCode,
            String correlationId,
            Integer upstreamStatus,
            Throwable cause
    ) {
        super(errorCode.name(), cause);
        this.errorCode = errorCode;
        this.correlationId = correlationId;
        this.upstreamStatus = upstreamStatus;
    }

    public AnalyzeErrorCode errorCode() {
        return errorCode;
    }

    public String correlationId() {
        return correlationId;
    }

    public Integer upstreamStatus() {
        return upstreamStatus;
    }
}

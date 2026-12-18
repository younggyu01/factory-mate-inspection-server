package com.hanium.smartglass.application.simulation;

import java.util.Objects;

public final class SimulationApplicationException extends RuntimeException {

    private final SimulationErrorCode errorCode;
    private final String correlationId;
    private final Integer upstreamStatus;

    public SimulationApplicationException(
            SimulationErrorCode errorCode,
            String correlationId,
            Throwable cause
    ) {
        this(errorCode, correlationId, null, cause);
    }

    public SimulationApplicationException(
            SimulationErrorCode errorCode,
            String correlationId,
            Integer upstreamStatus,
            Throwable cause
    ) {
        super(Objects.requireNonNull(errorCode, "errorCode must not be null").name(), cause);
        this.errorCode = errorCode;
        this.correlationId = correlationId;
        this.upstreamStatus = upstreamStatus;
    }

    public SimulationErrorCode errorCode() {
        return errorCode;
    }

    public String correlationId() {
        return correlationId;
    }

    public Integer upstreamStatus() {
        return upstreamStatus;
    }
}

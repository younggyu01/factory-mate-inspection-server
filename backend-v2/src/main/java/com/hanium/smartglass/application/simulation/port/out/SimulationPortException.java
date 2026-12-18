package com.hanium.smartglass.application.simulation.port.out;

import java.util.Objects;

public final class SimulationPortException extends RuntimeException {

    private final SimulationPortFailure failure;
    private final Integer upstreamStatus;

    public SimulationPortException(
            SimulationPortFailure failure,
            Throwable cause
    ) {
        this(failure, null, cause);
    }

    public SimulationPortException(
            SimulationPortFailure failure,
            Integer upstreamStatus
    ) {
        this(failure, upstreamStatus, null);
    }

    public SimulationPortException(
            SimulationPortFailure failure,
            Integer upstreamStatus,
            Throwable cause
    ) {
        super(message(failure, upstreamStatus), cause);
        this.failure = failure;
        this.upstreamStatus = upstreamStatus;
    }

    public SimulationPortFailure failure() {
        return failure;
    }

    public Integer upstreamStatus() {
        return upstreamStatus;
    }

    private static String message(
            SimulationPortFailure failure,
            Integer upstreamStatus
    ) {
        SimulationPortFailure requiredFailure = Objects.requireNonNull(
                failure,
                "failure must not be null");
        if (upstreamStatus == null) {
            return "Simulation port failure: " + requiredFailure.name();
        }
        return "Simulation port failure: " + requiredFailure.name()
                + " (HTTP " + upstreamStatus + ")";
    }
}

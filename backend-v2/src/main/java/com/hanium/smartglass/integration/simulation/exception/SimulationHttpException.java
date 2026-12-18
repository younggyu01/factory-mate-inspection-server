package com.hanium.smartglass.integration.simulation.exception;

public final class SimulationHttpException extends SimulationIntegrationException {

    private final int upstreamStatus;

    public SimulationHttpException(int upstreamStatus) {
        super("Simulation service returned HTTP status " + upstreamStatus);
        this.upstreamStatus = upstreamStatus;
    }

    public int upstreamStatus() {
        return upstreamStatus;
    }
}

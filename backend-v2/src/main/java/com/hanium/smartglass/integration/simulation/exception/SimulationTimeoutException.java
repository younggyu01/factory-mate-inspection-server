package com.hanium.smartglass.integration.simulation.exception;

public final class SimulationTimeoutException extends SimulationIntegrationException {

    public SimulationTimeoutException(Throwable cause) {
        super("Simulation service response timed out", cause);
    }
}

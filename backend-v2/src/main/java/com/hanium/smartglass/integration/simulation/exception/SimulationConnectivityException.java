package com.hanium.smartglass.integration.simulation.exception;

public final class SimulationConnectivityException extends SimulationIntegrationException {

    public SimulationConnectivityException(Throwable cause) {
        super("Simulation service is unreachable", cause);
    }
}

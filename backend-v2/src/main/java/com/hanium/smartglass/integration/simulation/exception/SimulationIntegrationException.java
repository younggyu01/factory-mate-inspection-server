package com.hanium.smartglass.integration.simulation.exception;

public class SimulationIntegrationException extends RuntimeException {

    protected SimulationIntegrationException(String message) {
        super(message);
    }

    protected SimulationIntegrationException(String message, Throwable cause) {
        super(message, cause);
    }
}

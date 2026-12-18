package com.hanium.smartglass.integration.simulation.exception;

public final class SimulationInvalidResponseException extends SimulationIntegrationException {

    public SimulationInvalidResponseException(String message) {
        super(message);
    }

    public SimulationInvalidResponseException(String message, Throwable cause) {
        super(message, cause);
    }
}

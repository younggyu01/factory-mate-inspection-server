package com.hanium.smartglass.integration.lstm.exception;

public class LstmIntegrationException extends RuntimeException {

    protected LstmIntegrationException(String message) {
        super(message);
    }

    protected LstmIntegrationException(String message, Throwable cause) {
        super(message, cause);
    }
}

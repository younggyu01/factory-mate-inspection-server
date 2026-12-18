package com.hanium.smartglass.integration.lstm.exception;

public final class LstmInvalidResponseException extends LstmIntegrationException {

    public LstmInvalidResponseException(String message) {
        super(message);
    }

    public LstmInvalidResponseException(String message, Throwable cause) {
        super(message, cause);
    }
}

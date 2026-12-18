package com.hanium.smartglass.integration.lstm.exception;

public final class LstmHttpException extends LstmIntegrationException {

    private final int statusCode;

    public LstmHttpException(int statusCode, Throwable cause) {
        super("LSTM service returned HTTP status " + statusCode, cause);
        this.statusCode = statusCode;
    }

    public int statusCode() {
        return statusCode;
    }
}

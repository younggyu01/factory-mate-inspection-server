package com.hanium.smartglass.integration.lstm.exception;

public final class LstmConnectivityException extends LstmIntegrationException {

    public LstmConnectivityException(Throwable cause) {
        super("LSTM service is unreachable", cause);
    }
}

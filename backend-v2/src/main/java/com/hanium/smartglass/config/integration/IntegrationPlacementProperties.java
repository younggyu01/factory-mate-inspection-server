package com.hanium.smartglass.config.integration;

import java.net.URI;
import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Deliberately not a record: generated toString must not expose the service token. */
@ConfigurationProperties("app.integrations.placement")
public final class IntegrationPlacementProperties {
    /** Operator classification; never inferred from runtimeType or promoted to Actual evidence. */
    public enum ExecutionEvidence { UNADJUDICATED, SYNTHETIC_CONTRACT_TEST_ONLY }

    private final boolean enabled;
    private final URI baseUrl;
    private final String serviceToken;
    private final Duration connectTimeout;
    private final Duration readTimeout;
    private final ExecutionEvidence executionEvidence;

    public IntegrationPlacementProperties(boolean enabled, URI baseUrl, String serviceToken,
            Duration connectTimeout, Duration readTimeout, ExecutionEvidence executionEvidence) {
        this.enabled = enabled;
        this.baseUrl = baseUrl;
        this.serviceToken = serviceToken;
        this.connectTimeout = connectTimeout;
        this.readTimeout = readTimeout;
        this.executionEvidence = executionEvidence == null ? ExecutionEvidence.UNADJUDICATED : executionEvidence;
    }

    public boolean enabled() { return enabled; }
    public URI baseUrl() { return baseUrl; }
    public String serviceToken() { return serviceToken; }
    public Duration connectTimeout() { return connectTimeout; }
    public Duration readTimeout() { return readTimeout; }
    public ExecutionEvidence executionEvidence() { return executionEvidence; }
}

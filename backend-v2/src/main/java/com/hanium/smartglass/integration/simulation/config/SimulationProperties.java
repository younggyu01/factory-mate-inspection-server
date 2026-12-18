package com.hanium.smartglass.integration.simulation.config;

import java.net.URI;
import java.time.Duration;

import jakarta.validation.constraints.AssertTrue;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("app.integrations.simulation")
public final class SimulationProperties {

    private static final Duration MINIMUM_TIMEOUT = Duration.ofMillis(1);

    private final boolean enabled;
    private final URI baseUrl;
    private final String serviceToken;
    private final Duration connectTimeout;
    private final Duration readTimeout;

    public SimulationProperties(
            boolean enabled,
            URI baseUrl,
            String serviceToken,
            Duration connectTimeout,
            Duration readTimeout
    ) {
        this.enabled = enabled;
        this.baseUrl = baseUrl;
        this.serviceToken = serviceToken;
        this.connectTimeout = connectTimeout;
        this.readTimeout = readTimeout;
    }

    public boolean enabled() {
        return enabled;
    }

    public URI baseUrl() {
        return baseUrl;
    }

    public String serviceToken() {
        return serviceToken;
    }

    public Duration connectTimeout() {
        return connectTimeout;
    }

    public Duration readTimeout() {
        return readTimeout;
    }

    @AssertTrue(message = "base-url must be an absolute HTTP(S) URL with a host")
    public boolean isBaseUrlValid() {
        if (baseUrl == null || !baseUrl.isAbsolute() || baseUrl.getHost() == null) {
            return false;
        }

        String scheme = baseUrl.getScheme();
        return "http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme);
    }

    @AssertTrue(message = "service-token must be configured when simulation is enabled")
    public boolean isServiceTokenConfigured() {
        return StringUtils.hasText(serviceToken);
    }

    @AssertTrue(message = "connect-timeout must be at least 1ms")
    public boolean isConnectTimeoutValid() {
        return isValidTimeout(connectTimeout);
    }

    @AssertTrue(message = "read-timeout must be at least 1ms")
    public boolean isReadTimeoutValid() {
        return isValidTimeout(readTimeout);
    }

    @AssertTrue(message = "connect-timeout must be less than read-timeout")
    public boolean isTimeoutOrderValid() {
        if (connectTimeout == null || readTimeout == null) {
            return true;
        }
        return connectTimeout.compareTo(readTimeout) < 0;
    }

    private static boolean isValidTimeout(Duration timeout) {
        return timeout != null && timeout.compareTo(MINIMUM_TIMEOUT) >= 0;
    }
}

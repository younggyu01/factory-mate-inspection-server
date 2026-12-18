package com.hanium.smartglass.integration.lstm.config;

import java.net.URI;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "app.integrations.lstm")
public record LstmProperties(@NotNull URI baseUrl) {

    @AssertTrue(message = "base-url must be an absolute HTTP(S) URL with a host")
    public boolean isBaseUrlValid() {
        if (baseUrl == null || !baseUrl.isAbsolute() || baseUrl.getHost() == null) {
            return false;
        }

        String scheme = baseUrl.getScheme();
        return "http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme);
    }
}

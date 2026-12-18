package com.hanium.smartglass.integration.lstm.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

class LstmPropertiesTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(PropertiesConfiguration.class);

    @Test
    void rejectsBlankBaseUrlDuringConfigurationBinding() {
        contextRunner
                .withPropertyValues("app.integrations.lstm.base-url=")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .hasStackTraceContaining("base-url must be an absolute HTTP(S) URL with a host");
                });
    }

    @Test
    void rejectsNonHttpBaseUrlDuringConfigurationBinding() {
        contextRunner
                .withPropertyValues("app.integrations.lstm.base-url=ftp://lstm.test")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .hasStackTraceContaining("base-url must be an absolute HTTP(S) URL with a host");
                });
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(LstmProperties.class)
    static class PropertiesConfiguration {
    }
}

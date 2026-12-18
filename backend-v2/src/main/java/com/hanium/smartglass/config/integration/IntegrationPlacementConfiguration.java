package com.hanium.smartglass.config.integration;

import com.hanium.smartglass.integration.simulation.client.PlacementValidationRestClient;
import com.hanium.smartglass.integration.simulation.config.PlacementValidationHttpClientFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(IntegrationPlacementProperties.class)
public class IntegrationPlacementConfiguration {
    @Bean(destroyMethod = "close")
    @ConditionalOnBooleanProperty(prefix = "app.integrations.placement", name = "enabled", havingValue = true)
    PlacementValidationRestClient integrationPlacementClient(IntegrationPlacementProperties properties) {
        // The unchanged factory validates configuration and owns transport resources. No startup HTTP call.
        return PlacementValidationHttpClientFactory.create(properties.baseUrl(), properties.serviceToken(),
                properties.connectTimeout(), properties.readTimeout());
    }
}

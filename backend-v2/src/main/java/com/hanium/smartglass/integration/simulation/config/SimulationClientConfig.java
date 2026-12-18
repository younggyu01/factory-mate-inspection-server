package com.hanium.smartglass.integration.simulation.config;

import java.net.http.HttpClient;

import com.hanium.smartglass.integration.simulation.client.SimulationRestClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration(proxyBeanMethods = false)
@ConditionalOnBooleanProperty(
        prefix = "app.integrations.simulation",
        name = "enabled",
        havingValue = true,
        matchIfMissing = false)
@EnableConfigurationProperties(SimulationProperties.class)
public class SimulationClientConfig {

    @Bean("simulationHttpClient")
    HttpClient simulationHttpClient(SimulationProperties properties) {
        return HttpClient.newBuilder()
                .connectTimeout(properties.connectTimeout())
                .build();
    }

    @Bean("simulationClientHttpRequestFactory")
    JdkClientHttpRequestFactory simulationClientHttpRequestFactory(
            @Qualifier("simulationHttpClient") HttpClient httpClient,
            SimulationProperties properties
    ) {
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(properties.readTimeout());
        return requestFactory;
    }

    @Bean("simulationApiRestClient")
    RestClient simulationApiRestClient(
            @Qualifier("simulationClientHttpRequestFactory")
            JdkClientHttpRequestFactory requestFactory,
            SimulationProperties properties
    ) {
        return RestClient.builder()
                .baseUrl(properties.baseUrl())
                .requestFactory(requestFactory)
                .build();
    }

    @Bean("simulationRestClient")
    SimulationRestClient simulationRestClient(
            @Qualifier("simulationApiRestClient") RestClient restClient,
            SimulationProperties properties
    ) {
        return new SimulationRestClient(restClient, properties.serviceToken());
    }
}

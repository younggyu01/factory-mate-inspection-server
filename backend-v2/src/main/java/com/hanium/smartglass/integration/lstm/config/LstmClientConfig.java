package com.hanium.smartglass.integration.lstm.config;

import com.hanium.smartglass.integration.lstm.client.LstmClient;
import com.hanium.smartglass.integration.lstm.client.LstmRestClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(LstmProperties.class)
public class LstmClientConfig {

    @Bean
    RestClient lstmApiRestClient(LstmProperties properties) {
        return RestClient.builder()
                .baseUrl(properties.baseUrl())
                .build();
    }

    @Bean
    LstmClient lstmClient(@Qualifier("lstmApiRestClient") RestClient restClient) {
        return new LstmRestClient(restClient);
    }
}

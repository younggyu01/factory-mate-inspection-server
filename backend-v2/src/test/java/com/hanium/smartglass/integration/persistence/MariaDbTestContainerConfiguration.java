package com.hanium.smartglass.integration.persistence;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.mariadb.MariaDBContainer;

/** Shared Testcontainers MariaDB (PHASE2A §20). Tests fail, not skip, when Docker is unavailable. */
@TestConfiguration(proxyBeanMethods = false)
public class MariaDbTestContainerConfiguration {
    public static final String IMAGE = "mariadb:10.11.18";
    public static final String DATABASE = "smartglass_v2";

    @Bean
    @ServiceConnection
    public MariaDBContainer mariaDbContainer() {
        return new MariaDBContainer(IMAGE).withDatabaseName(DATABASE);
    }
}

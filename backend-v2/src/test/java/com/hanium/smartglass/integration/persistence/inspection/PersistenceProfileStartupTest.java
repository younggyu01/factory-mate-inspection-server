package com.hanium.smartglass.integration.persistence.inspection;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hanium.smartglass.BackendV2Application;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;

/** With the persistence profile active the server must refuse to start instead of degrading silently. */
class PersistenceProfileStartupTest {

    @Test
    void missingDatasourceUrlFailsStartup() {
        assertThatThrownBy(() -> new SpringApplicationBuilder(BackendV2Application.class).run(
                "--spring.profiles.active=persistence", "--server.port=0", "--server.address=127.0.0.1"))
                .hasStackTraceContaining("DataSourceBeanCreationException");
    }

    @Test
    void unreachableDatabaseFailsStartup() {
        assertThatThrownBy(() -> new SpringApplicationBuilder(BackendV2Application.class).run(
                "--spring.profiles.active=persistence", "--server.port=0", "--server.address=127.0.0.1",
                "--spring.datasource.url=jdbc:mariadb://127.0.0.1:1/smartglass_v2?connectTimeout=1000",
                "--spring.datasource.username=nobody",
                "--spring.datasource.password=unused",
                "--spring.datasource.hikari.connection-timeout=2000"))
                .hasStackTraceContaining("FlywaySqlUnableToConnectToDbException")
                .rootCause().isInstanceOf(java.net.ConnectException.class);
    }
}

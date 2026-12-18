package com.hanium.smartglass.integration.persistence.inspection;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Base64;
import java.util.UUID;

import com.hanium.smartglass.BackendV2Application;
import com.hanium.smartglass.integration.persistence.MariaDbTestContainerConfiguration;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.testcontainers.mariadb.MariaDBContainer;

/**
 * Restarts the Spring application (new context, pool, Tomcat and Flyway run) inside the same JVM against one
 * MariaDB container and talks real HTTP with Basic + CSRF + session. It is not an OS-process restart.
 */
class InspectionCaseRestartTest {
    private static final MariaDBContainer DATABASE = new MariaDBContainer(MariaDbTestContainerConfiguration.IMAGE)
            .withDatabaseName(MariaDbTestContainerConfiguration.DATABASE);
    private static final String USER = "restart-user-" + UUID.randomUUID();
    private static final String PASSWORD = "restart-password-" + UUID.randomUUID();
    private static final String KEY = "restart-key-" + UUID.randomUUID();
    private static final String BODY = "{\"equipmentId\":\"CNC-MILL-01\",\"correlationId\":\"restart-corr\"}";

    @BeforeAll
    static void startDatabase() {
        DATABASE.start();
    }

    @AfterAll
    static void stopDatabase() {
        DATABASE.stop();
    }

    @Test
    void caseAndIdempotencySurviveApplicationRestart() throws Exception {
        String created;
        try (ConfigurableApplicationContext app = start()) {
            var http = new Http(app);
            HttpResponse<String> response = http.post(KEY, BODY);
            assertThat(response.statusCode()).isEqualTo(201);
            created = response.body();
        }
        String caseId = JsonPath.read(created, "$.caseId");

        try (ConfigurableApplicationContext app = start()) {
            var http = new Http(app);
            HttpResponse<String> read = http.get(caseId);
            assertThat(read.statusCode()).isEqualTo(200);
            assertThat(read.body()).isEqualTo(created);

            HttpResponse<String> retry = http.post(KEY, BODY);
            assertThat(retry.statusCode()).isEqualTo(200);
            assertThat(retry.headers().firstValue("Idempotent-Replayed")).contains("true");
            assertThat(retry.body()).isEqualTo(created);
        }

        try (Connection connection = DriverManager.getConnection(DATABASE.getJdbcUrl(), DATABASE.getUsername(),
                DATABASE.getPassword()); Statement statement = connection.createStatement()) {
            try (ResultSet rs = statement.executeQuery("SELECT COUNT(*) FROM inspection_case")) {
                rs.next();
                assertThat(rs.getInt(1)).isEqualTo(1);
            }
            try (ResultSet rs = statement.executeQuery(
                    "SELECT COUNT(*) FROM flyway_schema_history WHERE version IS NOT NULL")) {
                rs.next();
                assertThat(rs.getInt(1)).isEqualTo(1);
            }
        }
    }

    private static ConfigurableApplicationContext start() {
        // Command-line arguments outrank application.properties (for example server.port).
        return new SpringApplicationBuilder(BackendV2Application.class).run(
                "--spring.profiles.active=persistence",
                "--server.port=0",
                "--server.address=127.0.0.1",
                "--spring.datasource.url=" + DATABASE.getJdbcUrl(),
                "--spring.datasource.username=" + DATABASE.getUsername(),
                "--spring.datasource.password=" + DATABASE.getPassword(),
                "--spring.security.user.name=" + USER,
                "--spring.security.user.password=" + PASSWORD);
    }

    private static final class Http {
        private final HttpClient client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
        private final String base;
        private final String basic = "Basic " + Base64.getEncoder()
                .encodeToString((USER + ":" + PASSWORD).getBytes(StandardCharsets.UTF_8));

        Http(ConfigurableApplicationContext app) {
            base = "http://127.0.0.1:" + app.getEnvironment().getProperty("local.server.port");
        }

        HttpResponse<String> post(String key, String body) throws Exception {
            HttpResponse<String> csrf = send(HttpRequest.newBuilder(URI.create(base + "/api/v1/security/csrf"))
                    .header("Authorization", basic).GET());
            assertThat(csrf.statusCode()).isEqualTo(200);
            return send(HttpRequest.newBuilder(URI.create(base + "/api/v1/inspection-cases"))
                    .header("Authorization", basic)
                    .header(JsonPath.read(csrf.body(), "$.headerName"), JsonPath.read(csrf.body(), "$.token"))
                    .header("Content-Type", "application/json")
                    .header("Idempotency-Key", key)
                    .POST(HttpRequest.BodyPublishers.ofString(body)));
        }

        HttpResponse<String> get(String caseId) throws Exception {
            return send(HttpRequest.newBuilder(URI.create(base + "/api/v1/inspection-cases/" + caseId))
                    .header("Authorization", basic).GET());
        }

        private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
            return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        }
    }
}

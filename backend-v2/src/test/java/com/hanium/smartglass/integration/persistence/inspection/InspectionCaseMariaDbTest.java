package com.hanium.smartglass.integration.persistence.inspection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.hanium.smartglass.application.inspection.CreateInspectionCaseCommand;
import com.hanium.smartglass.application.inspection.InspectionCaseCreation;
import com.hanium.smartglass.application.inspection.InspectionCaseException;
import com.hanium.smartglass.application.inspection.InspectionCaseService;
import com.hanium.smartglass.domain.inspection.InspectionCase;
import com.hanium.smartglass.domain.inspection.InspectionCaseStatus;
import com.hanium.smartglass.integration.persistence.MariaDbTestContainerConfiguration;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.mariadb.MariaDBContainer;

/** Real MariaDB 10.11.18 via Testcontainers; requires Docker and fails (never skips) without it. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("persistence")
@Import(MariaDbTestContainerConfiguration.class)
class InspectionCaseMariaDbTest {
    private static final String ENDPOINT = "/api/v1/inspection-cases";
    private static final String KEY = "0b7c1f0e-5d1a-4c1e-9f6a-2b3c4d5e6f70";
    private static final String BODY = "{\"equipmentId\":\"CNC-MILL-01\",\"correlationId\":\"corr-1\"}";

    @Autowired private MockMvc mockMvc;
    @Autowired private MariaDBContainer container;
    @Autowired private InspectionCaseService service;
    @Autowired private JdbcInspectionCaseRepository repository;

    @BeforeEach
    void cleanTable() throws SQLException {
        try (Connection connection = rawConnection(); Statement statement = connection.createStatement()) {
            statement.executeUpdate("DELETE FROM inspection_case");
        }
    }

    @Test
    void flywayAppliedOnlyV1AndSchemaMatchesTheContract() throws SQLException {
        try (Connection connection = rawConnection(); Statement statement = connection.createStatement()) {
            try (ResultSet rs = statement.executeQuery(
                    "SELECT version, description, success FROM flyway_schema_history WHERE version IS NOT NULL")) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString("version")).isEqualTo("1");
                assertThat(rs.getString("description")).isEqualTo("create inspection case");
                assertThat(rs.getBoolean("success")).isTrue();
                assertThat(rs.next()).isFalse();
            }
            Map<String, String> columns = new LinkedHashMap<>();
            try (ResultSet rs = statement.executeQuery("SELECT column_name, column_type, collation_name, is_nullable "
                    + "FROM information_schema.columns WHERE table_schema = DATABASE() "
                    + "AND table_name = 'inspection_case' ORDER BY ordinal_position")) {
                while (rs.next()) {
                    columns.put(rs.getString(1), rs.getString(2) + "|" + rs.getString(3) + "|" + rs.getString(4));
                }
            }
            assertThat(columns).containsExactly(
                    Map.entry("case_id", "char(36)|ascii_nopad_bin|NO"),
                    Map.entry("owner_principal", "varchar(255)|utf8mb4_nopad_bin|NO"),
                    Map.entry("idempotency_key", "varchar(128)|ascii_nopad_bin|NO"),
                    Map.entry("equipment_id", "varchar(128)|utf8mb4_nopad_bin|NO"),
                    Map.entry("correlation_id", "varchar(128)|utf8mb4_nopad_bin|NO"),
                    Map.entry("status", "varchar(32)|ascii_nopad_bin|NO"),
                    Map.entry("created_at", "datetime(6)|null|NO"),
                    Map.entry("updated_at", "datetime(6)|null|NO"));
            List<String> indexes = new ArrayList<>();
            try (ResultSet rs = statement.executeQuery("SELECT index_name, non_unique, seq_in_index, column_name, "
                    + "sub_part FROM information_schema.statistics WHERE table_schema = DATABASE() "
                    + "AND table_name = 'inspection_case' ORDER BY index_name, seq_in_index")) {
                while (rs.next()) {
                    indexes.add(rs.getString(1) + ":" + rs.getInt(2) + ":" + rs.getInt(3) + ":" + rs.getString(4)
                            + ":" + rs.getString(5));
                }
            }
            assertThat(indexes).containsExactly(
                    "PRIMARY:0:1:case_id:null",
                    "uk_inspection_case_owner_idempotency:0:1:owner_principal:null",
                    "uk_inspection_case_owner_idempotency:0:2:idempotency_key:null");
        }
    }

    @Test
    void postPersistsAndASeparateConnectionReadsTheSameValues() throws Exception {
        String created = create("alice", KEY, BODY).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String caseId = JsonPath.read(created, "$.caseId");
        Instant createdAt = Instant.parse(JsonPath.read(created, "$.createdAt"));

        try (Connection connection = rawConnection();
                PreparedStatement select = connection.prepareStatement("SELECT * FROM inspection_case WHERE case_id = ?")) {
            select.setString(1, caseId);
            try (ResultSet rs = select.executeQuery()) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString("owner_principal")).isEqualTo("alice");
                assertThat(rs.getString("idempotency_key")).isEqualTo(KEY);
                assertThat(rs.getString("equipment_id")).isEqualTo("CNC-MILL-01");
                assertThat(rs.getString("correlation_id")).isEqualTo("corr-1");
                assertThat(rs.getString("status")).isEqualTo("OPEN");
                assertThat(rs.getObject("created_at", LocalDateTime.class).toInstant(ZoneOffset.UTC)).isEqualTo(createdAt);
                assertThat(rs.getObject("updated_at", LocalDateTime.class).toInstant(ZoneOffset.UTC)).isEqualTo(createdAt);
                assertThat(rs.next()).isFalse();
            }
        }
        String read = mockMvc.perform(get(ENDPOINT + "/" + caseId).with(user("alice")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(read).isEqualTo(created);
    }

    @Test
    void retryAfterLostResponseReturnsTheSameCase() throws Exception {
        String first = create("alice", KEY, BODY).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        String retry = create("alice", KEY, BODY)
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andReturn().getResponse().getContentAsString();

        assertThat(retry).isEqualTo(first);
        assertThat(rowCount()).isEqualTo(1);
    }

    @Test
    void sameKeyDifferentRequestIsConflictAndOtherPrincipalsAreIsolated() throws Exception {
        String created = create("alice", KEY, BODY).andReturn().getResponse().getContentAsString();
        String caseId = JsonPath.read(created, "$.caseId");

        create("alice", KEY, "{\"equipmentId\":\"CNC-MILL-02\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("IDEMPOTENCY_KEY_CONFLICT"));
        mockMvc.perform(get(ENDPOINT + "/" + caseId).with(user("bob")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("INSPECTION_CASE_NOT_FOUND"));
        create("bob", KEY, BODY).andExpect(status().isCreated());
        assertThat(rowCount()).isEqualTo(2);
    }

    @Test
    void concurrentIdenticalRequestsCreateExactlyOneCase() throws Exception {
        List<InspectionCaseCreation> results = race(16, i -> command("alice", "CNC-MILL-01"));

        assertThat(results).hasSize(16);
        assertThat(results).filteredOn(result -> !result.replayed()).hasSize(1);
        assertThat(results).extracting(result -> result.inspectionCase().caseId()).containsOnly(
                results.getFirst().inspectionCase().caseId());
        assertThat(rowCount()).isEqualTo(1);
    }

    @Test
    void concurrentConflictingRequestsKeepOneCaseAndRejectTheRest() throws Exception {
        List<Object> outcomes = raceOutcomes(16, i -> command("alice", i % 2 == 0 ? "CNC-MILL-01" : "CNC-MILL-02"));

        List<InspectionCaseCreation> successes = outcomes.stream()
                .filter(InspectionCaseCreation.class::isInstance).map(InspectionCaseCreation.class::cast).toList();
        List<InspectionCaseException> conflicts = outcomes.stream()
                .filter(InspectionCaseException.class::isInstance).map(InspectionCaseException.class::cast).toList();
        assertThat(successes.size() + conflicts.size()).isEqualTo(16);
        assertThat(successes).filteredOn(result -> !result.replayed()).hasSize(1);
        String winnerEquipment = successes.getFirst().inspectionCase().equipmentId();
        assertThat(successes).allSatisfy(result -> assertThat(result.inspectionCase().equipmentId()).isEqualTo(winnerEquipment));
        assertThat(conflicts).hasSize(8).allSatisfy(failure ->
                assertThat(failure.code()).isEqualTo(InspectionCaseException.Code.IDEMPOTENCY_KEY_CONFLICT));
        assertThat(rowCount()).isEqualTo(1);
    }

    @Test
    void databaseConstraintsAreExactAndNotBypassableByNulls() throws SQLException {
        Instant now = Instant.parse("2026-10-14T05:00:00.000001Z");
        assertThat(repository.insert(row("alice", KEY, now))).isTrue();
        assertThat(repository.insert(row("alice", KEY, now))).isFalse();
        assertThat(repository.insert(row("alice ", KEY, now))).isTrue();
        assertThat(repository.insert(row("Alice", KEY, now))).isTrue();
        assertThat(repository.insert(row("alice", KEY.toUpperCase(), now))).isTrue();
        assertThat(rowCount()).isEqualTo(4);

        try (Connection connection = rawConnection(); Statement statement = connection.createStatement()) {
            assertThatThrownBy(() -> statement.executeUpdate("INSERT INTO inspection_case VALUES ('"
                    + UUID.randomUUID() + "', 'alice', NULL, 'E', 'C', 'OPEN', NOW(6), NOW(6))"))
                    .isInstanceOf(SQLException.class);
            assertThatThrownBy(() -> statement.executeUpdate("INSERT INTO inspection_case VALUES ('"
                    + UUID.randomUUID() + "', NULL, 'k', 'E', 'C', 'OPEN', NOW(6), NOW(6))"))
                    .isInstanceOf(SQLException.class);
        }
        assertThat(rowCount()).isEqualTo(4);
    }

    @Test
    void timestampsRoundTripExactlyRegardlessOfJvmTimeZone() {
        TimeZone original = TimeZone.getDefault();
        Instant instant = Instant.parse("2026-10-14T23:59:59.654321Z");
        InspectionCase stored = row("tz-user", KEY, instant);
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Kiritimati"));
            assertThat(repository.insert(stored)).isTrue();
            TimeZone.setDefault(TimeZone.getTimeZone("America/Adak"));
            assertThat(repository.findById(stored.caseId())).contains(stored);
        } finally {
            TimeZone.setDefault(original);
        }
    }

    @Test
    void databaseFailureIs500AndNeverASuccess() throws Exception {
        try (Connection connection = rawConnection(); Statement statement = connection.createStatement()) {
            statement.executeUpdate("RENAME TABLE inspection_case TO inspection_case_offline");
            try {
                String body = create("alice", KEY, BODY)
                        .andExpect(status().isInternalServerError())
                        .andExpect(jsonPath("$.errorCode").value("INSPECTION_CASE_PERSISTENCE_ERROR"))
                        .andExpect(jsonPath("$.correlationId").value("corr-1"))
                        .andReturn().getResponse().getContentAsString();
                assertThat(body).doesNotContain("inspection_case", "SQL", "jdbc", container.getJdbcUrl(), "Exception");
                mockMvc.perform(get(ENDPOINT + "/" + UUID.randomUUID()).with(user("alice")))
                        .andExpect(status().isInternalServerError())
                        .andExpect(jsonPath("$.errorCode").value("INSPECTION_CASE_PERSISTENCE_ERROR"));
            } finally {
                statement.executeUpdate("RENAME TABLE inspection_case_offline TO inspection_case");
            }
        }
        assertThat(rowCount()).isZero();
    }

    private ResultActions create(String principal, String key, String body) throws Exception {
        return mockMvc.perform(post(ENDPOINT).with(user(principal)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).header("Idempotency-Key", key).content(body));
    }

    private static CreateInspectionCaseCommand command(String owner, String equipmentId) {
        return new CreateInspectionCaseCommand(owner, KEY, equipmentId, "corr-race");
    }

    private static InspectionCase row(String owner, String key, Instant at) {
        return new InspectionCase(UUID.randomUUID().toString(), owner, key, "CNC-MILL-01", "corr",
                InspectionCaseStatus.OPEN, at, at);
    }

    private List<InspectionCaseCreation> race(int threads, java.util.function.IntFunction<CreateInspectionCaseCommand> commands)
            throws Exception {
        return raceOutcomes(threads, commands).stream().map(outcome -> {
            assertThat(outcome).isInstanceOf(InspectionCaseCreation.class);
            return (InspectionCaseCreation) outcome;
        }).toList();
    }

    private List<Object> raceOutcomes(int threads, java.util.function.IntFunction<CreateInspectionCaseCommand> commands)
            throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Object>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                CreateInspectionCaseCommand command = commands.apply(i);
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    try {
                        return service.create(command);
                    } catch (InspectionCaseException failure) {
                        return failure;
                    }
                }));
            }
            assertThat(ready.await(30, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            List<Object> outcomes = new ArrayList<>();
            for (Future<Object> future : futures) {
                outcomes.add(future.get(60, TimeUnit.SECONDS));
            }
            return outcomes;
        } finally {
            pool.shutdownNow();
        }
    }

    private int rowCount() throws SQLException {
        try (Connection connection = rawConnection(); Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery("SELECT COUNT(*) FROM inspection_case")) {
            rs.next();
            return rs.getInt(1);
        }
    }

    private Connection rawConnection() throws SQLException {
        return DriverManager.getConnection(container.getJdbcUrl(), container.getUsername(), container.getPassword());
    }
}

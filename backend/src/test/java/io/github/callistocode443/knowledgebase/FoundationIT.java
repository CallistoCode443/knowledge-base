package io.github.callistocode443.knowledgebase;

import java.sql.DriverManager;
import java.time.Clock;
import java.time.ZoneOffset;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"springdoc.api-docs.enabled=true", "springdoc.swagger-ui.enabled=true"})
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
@ExtendWith(OutputCaptureExtension.class)
class FoundationIT {
    @Autowired
    private MockMvc mvc;

    @Test
    void usesIsolatedPostgresAndUtc(@Autowired JdbcTemplate jdbc, @Autowired Flyway flyway,
                                    @Autowired Clock clock) {
        assertThat(jdbc.queryForObject("SELECT current_database()", String.class)).isEqualTo("knowledge_base_test");
        flyway.validate();
        assertThat(clock.getZone()).isEqualTo(ZoneOffset.UTC);
    }

    @Test
    void exposesLocalApiDocsAndProbes() throws Exception {
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk()).andExpect(jsonPath("$.openapi").exists());
        mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/health/readiness")).andExpect(status().isOk());
    }

    @Test
    void omitsQueryFromErrorsAndLogs(CapturedOutput output) throws Exception {
        mvc.perform(get("/api/v1/missing?q=private-probe-123"))
                .andExpect(status().isNotFound())
                .andExpect(header().exists("X-Request-Id"))
                .andExpect(jsonPath("$.instance").value("/api/v1/missing"))
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        assertThat(output.getOut()).contains("status=404").doesNotContain("private-probe-123");
    }

    @Test
    void unavailableDatabaseOnlyBreaksReadiness(@Autowired JdbcTemplate jdbc,
                                               @Autowired PostgreSQLContainer postgres) throws Exception {
        var pool = (com.zaxxer.hikari.HikariDataSource) jdbc.getDataSource();
        String adminUrl = postgres.getJdbcUrl().replace("/knowledge_base_test", "/postgres");
        try (var connection = DriverManager.getConnection(adminUrl, postgres.getUsername(), postgres.getPassword());
             var statement = connection.createStatement()) {
            statement.execute("ALTER DATABASE knowledge_base_test ALLOW_CONNECTIONS false");
            try {
                pool.getHikariPoolMXBean().softEvictConnections();
                mvc.perform(get("/api/v1/health/readiness")).andExpect(status().isServiceUnavailable());
                mvc.perform(get("/api/v1/health/liveness")).andExpect(status().isOk());
            } finally {
                statement.execute("ALTER DATABASE knowledge_base_test ALLOW_CONNECTIONS true");
            }
        }
        mvc.perform(get("/api/v1/health/readiness")).andExpect(status().isOk());
    }
}

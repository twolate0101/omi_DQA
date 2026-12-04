package com.liyuanqing.dq;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
class DqBackendTraceTests {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private Environment env;

    @Autowired
    @Qualifier("metaJdbcTemplate")
    private JdbcTemplate metaJdbcTemplate;

    @Autowired
    @Qualifier("sourceJdbcTemplate")
    private JdbcTemplate sourceJdbcTemplate;

    @Autowired
    @Qualifier("targetJdbcTemplate")
    private JdbcTemplate targetJdbcTemplate;

    private MockMvc mockMvc;
    private JdbcTemplate testSourceWriter;
    private JdbcTemplate testTargetWriter;
    private final List<String> createdBatches = new ArrayList<>();

    @BeforeEach
    void setUp() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
        this.testSourceWriter = buildWriter("dq.datasource.source");
        this.testTargetWriter = buildWriter("dq.datasource.target");
    }

    @AfterEach
    void tearDown() {
        for (String batchId : createdBatches) {
            testTargetWriter.update("DELETE FROM sync_log WHERE batch_id = ?", batchId);
            testTargetWriter.update("DELETE FROM obs_target WHERE batch_id = ?", batchId);
            testSourceWriter.update("DELETE FROM collect_log WHERE batch_id = ?", batchId);
            testSourceWriter.update("DELETE FROM obs_source WHERE batch_id = ?", batchId);
            testSourceWriter.update("DELETE FROM raw_record WHERE batch_id = ?", batchId);
        }
        createdBatches.clear();
    }

    @Test
    void threeDataSourcesAreIsolatedAndSourceTargetAreReadOnly() {
        assertThat(metaJdbcTemplate.queryForObject("SELECT DATABASE()", String.class))
                .isEqualTo("dq_meta_db");
        assertThat(sourceJdbcTemplate.queryForObject("SELECT DATABASE()", String.class))
                .isEqualTo("dq_source_db");
        assertThat(targetJdbcTemplate.queryForObject("SELECT DATABASE()", String.class))
                .isEqualTo("dq_target_db");

        assertThatThrownBy(() -> sourceJdbcTemplate.update(
                "INSERT INTO raw_record (record_id, batch_id, source_protocol, raw_line) VALUES (?, ?, ?, ?)",
                UUID.randomUUID().toString(), UUID.randomUUID().toString(), "TEST", "should-fail"))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void traceRecordAssemblesFilteredAndTransformedEvidenceAcrossDatabases() throws Exception {
        String batchId = UUID.randomUUID().toString();
        createdBatches.add(batchId);
        String filteredRecordId = UUID.randomUUID().toString();
        String transformedRecordId = UUID.randomUUID().toString();
        String taskId = UUID.randomUUID().toString();
        LocalDateTime obsTime = LocalDateTime.of(2026, 12, 4, 10, 0, 0);

        // Scenario A: collected to source, filtered out during sync (missing in target)
        insertSourceFixture(batchId, filteredRecordId, "XIAN", obsTime, "C19", "B1C");
        testTargetWriter.update(
                "INSERT INTO sync_log (task_id, batch_id, record_id, status, error_code, detail) VALUES (?, ?, ?, ?, ?, ?)",
                taskId, batchId, filteredRecordId, "FILTERED", "FILTER_RULE_DROPPED",
                "Filtered out by sync rule (station=XIAN, signal=B1C)"
        );

        // Scenario B: collected to source, observation_time nullified during sync
        insertSourceFixture(batchId, transformedRecordId, "BJFS", obsTime, "C20", "B2a");
        testTargetWriter.update(
                """
                INSERT INTO obs_target (
                    record_id, batch_id, station_id, observation_time, satellite_id,
                    signal_code, pseudorange_m, cn0_dbhz, elevation_deg, timing_error_ns
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                transformedRecordId, batchId, "BJFS", null, "C20", "B2a",
                new BigDecimal("23123456.789"), new BigDecimal("45.20"),
                new BigDecimal("38.50"), new BigDecimal("4.850")
        );
        testTargetWriter.update(
                "INSERT INTO sync_log (task_id, batch_id, record_id, status, error_code, detail) VALUES (?, ?, ?, ?, ?, ?)",
                taskId, batchId, transformedRecordId, "TRANSFORMED", "TIME_TRANSFORM_NULLIFIED",
                "observation_time nullified during sync transformation"
        );

        // Verify Scenario A
        mockMvc.perform(get("/api/trace/batches/{batchId}/records/{recordId}", batchId, filteredRecordId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.diffSummary.existsInRaw").value(true))
                .andExpect(jsonPath("$.diffSummary.existsInSource").value(true))
                .andExpect(jsonPath("$.diffSummary.existsInTarget").value(false))
                .andExpect(jsonPath("$.collectLogs[0].status").value("SUCCESS"))
                .andExpect(jsonPath("$.syncLogs[0].status").value("FILTERED"));

        // Verify Scenario B
        mockMvc.perform(get("/api/trace/batches/{batchId}/records/{recordId}", batchId, transformedRecordId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.diffSummary.existsInRaw").value(true))
                .andExpect(jsonPath("$.diffSummary.existsInSource").value(true))
                .andExpect(jsonPath("$.diffSummary.existsInTarget").value(true))
                .andExpect(jsonPath("$.diffSummary.changedFields[0]").value("observation_time"))
                .andExpect(jsonPath("$.syncLogs[0].status").value("TRANSFORMED"));
    }

    @Test
    void openApiDocsEndpointExposesTraceApi() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/trace/batches/{batchId}/records/{recordId}']").exists());
    }

    private void insertSourceFixture(
            String batchId,
            String recordId,
            String stationId,
            LocalDateTime obsTime,
            String satelliteId,
            String signalCode
    ) {
        testSourceWriter.update(
                "INSERT INTO raw_record (record_id, batch_id, source_protocol, raw_line) VALUES (?, ?, ?, ?)",
                recordId, batchId, "HTTP_BATCH",
                stationId + ",2026-12-04T10:00:00," + satelliteId + "," + signalCode + ",23123456.789,45.20,38.50,4.850"
        );
        testSourceWriter.update(
                """
                INSERT INTO obs_source (
                    record_id, batch_id, station_id, observation_time, satellite_id,
                    signal_code, pseudorange_m, cn0_dbhz, elevation_deg, timing_error_ns
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                recordId, batchId, stationId, Timestamp.valueOf(obsTime), satelliteId, signalCode,
                new BigDecimal("23123456.789"), new BigDecimal("45.20"),
                new BigDecimal("38.50"), new BigDecimal("4.850")
        );
        testSourceWriter.update(
                "INSERT INTO collect_log (batch_id, record_id, station_id, source_protocol, status, detail) VALUES (?, ?, ?, ?, ?, ?)",
                batchId, recordId, stationId, "HTTP_BATCH", "SUCCESS", "Parsed and persisted into obs_source"
        );
    }

    private JdbcTemplate buildWriter(String prefix) {
        DriverManagerDataSource ds = new DriverManagerDataSource();
        ds.setDriverClassName(env.getRequiredProperty(prefix + ".driver-class-name"));
        ds.setUrl(env.getRequiredProperty(prefix + ".jdbc-url"));
        ds.setUsername(env.getRequiredProperty(prefix + ".username"));
        ds.setPassword(env.getRequiredProperty(prefix + ".password"));
        return new JdbcTemplate(ds);
    }
}

package com.liyuanqing.dq;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
class DqRuleEngineAndSchedulerTests {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private Environment env;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    @Qualifier("metaJdbcTemplate")
    private JdbcTemplate metaJdbcTemplate;

    private MockMvc mockMvc;
    private JdbcTemplate testSourceWriter;
    private JdbcTemplate testTargetWriter;

    private final List<String> createdBatches = new ArrayList<>();
    private final List<String> createdRuleCodes = new ArrayList<>();
    private final List<Long> createdTaskIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
        this.testSourceWriter = buildWriter("dq.datasource.source");
        this.testTargetWriter = buildWriter("dq.datasource.target");
    }

    @AfterEach
    void tearDown() throws Exception {
        for (Long taskId : createdTaskIds) {
            mockMvc.perform(delete("/api/dq/tasks/{taskId}", taskId));
        }
        createdTaskIds.clear();

        for (String ruleCode : createdRuleCodes) {
            metaJdbcTemplate.update("DELETE FROM dq_rule WHERE rule_code = ?", ruleCode);
        }
        createdRuleCodes.clear();

        for (String batchId : createdBatches) {
            List<String> runIds = metaJdbcTemplate.queryForList(
                    "SELECT run_id FROM dq_task_run WHERE batch_id = ?", String.class, batchId);
            for (String runId : runIds) {
                metaJdbcTemplate.update("DELETE FROM dq_anomaly_sample WHERE run_id = ?", runId);
                metaJdbcTemplate.update("DELETE FROM dq_rule_result WHERE run_id = ?", runId);
                metaJdbcTemplate.update("DELETE FROM dq_task_run WHERE run_id = ?", runId);
            }
            testTargetWriter.update("DELETE FROM sync_log WHERE batch_id = ?", batchId);
            testTargetWriter.update("DELETE FROM obs_target WHERE batch_id = ?", batchId);
            testSourceWriter.update("DELETE FROM collect_log WHERE batch_id = ?", batchId);
            testSourceWriter.update("DELETE FROM obs_source WHERE batch_id = ?", batchId);
            testSourceWriter.update("DELETE FROM raw_record WHERE batch_id = ?", batchId);
        }
        createdBatches.clear();
    }

    @Test
    void ruleCrudTakesEffectImmediatelyWithoutRestart() throws Exception {
        String batchId = newBatch();
        insertPair(batchId, UUID.randomUUID().toString(), "BJFS",
                LocalDateTime.of(2026, 12, 4, 10, 0, 0), "C19", "B1C",
                "23123456.789", "45.20", "38.50", "4.850", null, true);

        String ruleCode = "TEST_STATION_ENUM_" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        createdRuleCodes.add(ruleCode);

        // 1. Create rule allowing only XIAN -> BJFS fails
        String createBody = """
                {
                  "ruleCode": "%s",
                  "ruleName": "测试站点枚举",
                  "ruleType": "ENUM_VALUES",
                  "targetLayer": "SOURCE",
                  "params": { "field": "station_id", "allowedValues": ["XIAN"] },
                  "severity": "ERROR",
                  "enabled": true
                }
                """.formatted(ruleCode);

        mockMvc.perform(post("/api/dq/rules")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.ruleCode").value(ruleCode));

        mockMvc.perform(post("/api/dq/runs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "batchId": "%s", "ruleCodes": ["%s"] }
                                """.formatted(batchId, ruleCode)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.run.status").value("FAILED"))
                .andExpect(jsonPath("$.ruleResults[0].passed").value(false));

        // 2. Update rule to include BJFS -> passes immediately
        String updateBody = """
                {
                  "ruleName": "测试站点枚举(已更新)",
                  "ruleType": "ENUM_VALUES",
                  "targetLayer": "SOURCE",
                  "params": { "field": "station_id", "allowedValues": ["XIAN", "BJFS"] },
                  "severity": "ERROR",
                  "enabled": true
                }
                """;
        mockMvc.perform(put("/api/dq/rules/{ruleCode}", ruleCode)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateBody))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/dq/runs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "batchId": "%s", "ruleCodes": ["%s"] }
                                """.formatted(batchId, ruleCode)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.run.status").value("PASSED"));

        // 3. Disable rule -> 0 rules executed when requested
        mockMvc.perform(patch("/api/dq/rules/{ruleCode}/enabled", ruleCode)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "enabled": false }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false));

        mockMvc.perform(post("/api/dq/runs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "batchId": "%s", "ruleCodes": ["%s"] }
                                """.formatted(batchId, ruleCode)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.run.totalRules").value(0));
    }

    @Test
    void evaluatesAllSixBeidouAnomalyScenarios() throws Exception {
        LocalDateTime t0 = LocalDateTime.of(2026, 12, 4, 10, 0, 0);

        // S1: Raw protocol drift (9999.0 in raw_line) -> REGEX_FORMAT
        String s1Batch = newBatch();
        String s1Rec = UUID.randomUUID().toString();
        insertPair(s1Batch, s1Rec, "XIAN", t0, "C19", "B1C",
                "23123456.789", "45.20", "38.50", "4.850",
                "XIAN,2026-12-04T10:00:00,C19,B1C,23123456.789,45.20,38.50,9999.0", true);
        JsonNode s1Report = runRules(s1Batch, List.of("REGEX_FORMAT"));
        assertThat(s1Report.at("/ruleResults/0/passed").asBoolean()).isFalse();
        assertThat(s1Report.at("/anomalySamples/0/recordId").asText()).isEqualTo(s1Rec);
        assertThat(s1Report.at("/anomalySamples/0/layer").asText()).isEqualTo("RAW");

        // S2: Sync nullified observation_time -> NOT_NULL_CORE + SRC_TGT_DIFF
        String s2Batch = newBatch();
        String s2Rec = UUID.randomUUID().toString();
        insertSourceOnly(s2Batch, s2Rec, "XIAN", t0, "C19", "B1C",
                "23123456.789", "45.20", "38.50", "4.850", null);
        insertTargetOnly(s2Batch, s2Rec, "XIAN", null, "C19", "B1C",
                "23123456.789", "45.20", "38.50", "4.850");
        JsonNode s2Report = runRules(s2Batch, List.of("NOT_NULL_CORE", "SRC_TGT_DIFF"));
        assertThat(s2Report.at("/run/failedRules").asInt()).isEqualTo(2);
        assertThat(s2Report.at("/ruleResults/0/passed").asBoolean()).isFalse();
        assertThat(s2Report.at("/ruleResults/1/passed").asBoolean()).isFalse();

        // S3: Sync dropped record -> SRC_TGT_DIFF (MISSING_IN_TARGET)
        String s3Batch = newBatch();
        String s3Rec = UUID.randomUUID().toString();
        insertPair(s3Batch, s3Rec, "XIAN", t0, "C19", "B1C",
                "23123456.789", "45.20", "38.50", "4.850", null, false);
        JsonNode s3Report = runRules(s3Batch, List.of("SRC_TGT_DIFF"));
        assertThat(s3Report.at("/ruleResults/0/passed").asBoolean()).isFalse();
        assertThat(s3Report.at("/anomalySamples/0/recordId").asText()).isEqualTo(s3Rec);
        assertThat(s3Report.at("/anomalySamples/0/actualValue").asText()).isEqualTo("MISSING_IN_TARGET");

        // S4: Metric out-of-range (cn0=8.5, timing_error=65.2) + invalid signal enum
        String s4Batch = newBatch();
        String s4Rec = UUID.randomUUID().toString();
        insertPair(s4Batch, s4Rec, "XIAN", t0, "C19", "L1",
                "23123456.789", "8.50", "38.50", "65.200", null, true);
        JsonNode s4Report = runRules(s4Batch, List.of("RANGE_METRICS", "ENUM_SIGNAL"));
        assertThat(s4Report.at("/run/failedRules").asInt()).isEqualTo(2);
        assertThat(s4Report.at("/ruleResults/0/failedCount").asInt()).isEqualTo(1);
        assertThat(s4Report.at("/ruleResults/1/failedCount").asInt()).isEqualTo(1);

        // S5: Duplicate business key conflict -> UNIQUE_OBS_KEY
        String s5Batch = newBatch();
        insertPair(s5Batch, UUID.randomUUID().toString(), "XIAN", t0, "C19", "B1C",
                "23123456.789", "45.20", "38.50", "4.100", null, true);
        insertPair(s5Batch, UUID.randomUUID().toString(), "XIAN", t0, "C19", "B1C",
                "23123456.789", "45.20", "38.50", "12.800", null, true);
        JsonNode s5Report = runRules(s5Batch, List.of("UNIQUE_OBS_KEY"));
        assertThat(s5Report.at("/ruleResults/0/passed").asBoolean()).isFalse();
        assertThat(s5Report.at("/ruleResults/0/failedCount").asInt()).isEqualTo(2);

        // S6: Station completeness 7/10 = 70% < 90% -> COMPLETENESS_90
        String s6Batch = newBatch();
        for (int i = 0; i < 7; i++) {
            insertPair(s6Batch, UUID.randomUUID().toString(), "DUNH", t0.plusSeconds(i * 30L),
                    "C19", "B1C", "23123456.789", "45.20", "35.00", "4.000", null, true);
        }
        JsonNode s6Report = runRules(s6Batch, List.of("COMPLETENESS_90"));
        assertThat(s6Report.at("/ruleResults/0/passed").asBoolean()).isFalse();
        assertThat(s6Report.at("/ruleResults/0/metricValue").decimalValue())
                .isEqualByComparingTo(new BigDecimal("0.7000"));

        // S6-dup: 5 epochs each duplicated twice (10 rows total) must still evaluate to 50%, not 100%
        String s6DupBatch = newBatch();
        for (int i = 0; i < 5; i++) {
            LocalDateTime epoch = t0.plusSeconds(i * 30L);
            insertPair(s6DupBatch, UUID.randomUUID().toString(), "DUNH", epoch,
                    "C19", "B1C", "23123456.789", "45.20", "35.00", "4.000", null, true);
            insertPair(s6DupBatch, UUID.randomUUID().toString(), "DUNH", epoch,
                    "C20", "B2a", "23223456.789", "44.00", "36.00", "3.500", null, true);
        }
        JsonNode s6DupReport = runRules(s6DupBatch, List.of("COMPLETENESS_90"));
        assertThat(s6DupReport.at("/ruleResults/0/passed").asBoolean()).isFalse();
        assertThat(s6DupReport.at("/ruleResults/0/metricValue").decimalValue())
                .isEqualByComparingTo(new BigDecimal("0.5000"));

        // S6-over: 12 unique epochs > expected 10 -> capped at 1.0000 with capacity note in summary
        String s6OverBatch = newBatch();
        for (int i = 0; i < 12; i++) {
            insertPair(s6OverBatch, UUID.randomUUID().toString(), "DUNH", t0.plusSeconds(i * 30L),
                    "C19", "B1C", "23123456.789", "45.20", "35.00", "4.000", null, true);
        }
        JsonNode s6OverReport = runRules(s6OverBatch, List.of("COMPLETENESS_90"));
        assertThat(s6OverReport.at("/ruleResults/0/passed").asBoolean()).isTrue();
        assertThat(s6OverReport.at("/ruleResults/0/metricValue").decimalValue())
                .isEqualByComparingTo(new BigDecimal("1.0000"));
        assertThat(s6OverReport.at("/ruleResults/0/summary").asText())
                .contains("exceeded expected epoch capacity");
    }

    @Test
    void samplingModesAndCronSchedulingWorkAsExpected() throws Exception {
        String batchId = newBatch();
        LocalDateTime t0 = LocalDateTime.of(2026, 12, 4, 11, 0, 0);
        for (int i = 0; i < 10; i++) {
            insertPair(batchId, UUID.randomUUID().toString(), "XIAN", t0.plusSeconds(i * 30L),
                    "C19", "B1C", "23123456.789", "45.20", "38.50", "4.500", null, true);
        }

        // RATIO = 0.5 -> 5 sampled records, SRC_TGT_DIFF passes without false positives
        mockMvc.perform(post("/api/dq/runs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "batchId": "%s",
                                  "ruleCodes": ["NOT_NULL_CORE", "SRC_TGT_DIFF"],
                                  "sampleMode": "RATIO",
                                  "sampleValue": 0.5
                                }
                                """.formatted(batchId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.run.totalRecords").value(10))
                .andExpect(jsonPath("$.run.sampledRecords").value(5))
                .andExpect(jsonPath("$.run.status").value("PASSED"));

        // COUNT = 3 -> 3 sampled records
        mockMvc.perform(post("/api/dq/runs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "batchId": "%s",
                                  "ruleCodes": ["SRC_TGT_DIFF"],
                                  "sampleMode": "COUNT",
                                  "sampleValue": 3
                                }
                                """.formatted(batchId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.run.totalRecords").value(10))
                .andExpect(jsonPath("$.run.sampledRecords").value(3))
                .andExpect(jsonPath("$.run.status").value("PASSED"));

        // Cron scheduled task (runs every second)
        String taskName = "TEST_CRON_" + UUID.randomUUID().toString().substring(0, 6);
        MvcResult taskRes = mockMvc.perform(post("/api/dq/tasks")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "taskName": "%s",
                                  "description": "集成测试定时巡检任务",
                                  "ruleCodes": ["NOT_NULL_CORE", "SRC_TGT_DIFF"],
                                  "sampleMode": "COUNT",
                                  "sampleValue": 5,
                                  "cronExpression": "*/1 * * * * *",
                                  "enabled": true
                                }
                                """.formatted(taskName)))
                .andExpect(status().isCreated())
                .andReturn();

        long taskId = objectMapper.readTree(taskRes.getResponse().getContentAsString()).get("taskId").asLong();
        createdTaskIds.add(taskId);

        boolean triggered = false;
        long deadline = System.currentTimeMillis() + 3500;
        while (System.currentTimeMillis() < deadline) {
            MvcResult runsRes = mockMvc.perform(get("/api/dq/runs")
                            .param("taskId", String.valueOf(taskId)))
                    .andExpect(status().isOk())
                    .andReturn();
            JsonNode runs = objectMapper.readTree(runsRes.getResponse().getContentAsString());
            if (runs.isArray() && !runs.isEmpty()
                    && "SCHEDULED".equals(runs.get(0).get("triggerType").asText())) {
                triggered = true;
                break;
            }
            Thread.sleep(200);
        }

        // Disable immediately so no further scheduled runs occur during teardown
        mockMvc.perform(patch("/api/dq/tasks/{taskId}/enabled", taskId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "enabled": false }
                                """))
                .andExpect(status().isOk());

        assertThat(triggered).as("Cron scheduled task should trigger within 3.5 seconds").isTrue();
    }

    @Test
    void qualityScoreDimensionScoresAndTriStateStatusWorkAsExpected() throws Exception {
        LocalDateTime t0 = LocalDateTime.of(2026, 12, 5, 1, 0, 0);

        // Case 1: All 7 rules pass -> PASSED, qualityScore=100.00, all 4 dimensions=100.00
        String passBatch = newBatch();
        for (int i = 0; i < 10; i++) {
            insertPair(passBatch, UUID.randomUUID().toString(), "XIAN", t0.plusSeconds(i * 30L),
                    "C19", "B1C", "23123456.789", "45.20", "38.50", "4.500", null, true);
        }
        JsonNode passReport = runAllEnabledRules(passBatch);
        printScoreSummary("Case1-全绿(10/10全正常)", passReport);
        assertThat(passReport.at("/run/status").asText()).isEqualTo("PASSED");
        assertThat(passReport.at("/run/qualityScore").decimalValue())
                .isEqualByComparingTo(new BigDecimal("100.00"));
        assertThat(passReport.at("/run/dimensionScores/COMPLETENESS").decimalValue())
                .isEqualByComparingTo(new BigDecimal("100.00"));
        assertThat(passReport.at("/run/dimensionScores/CONSISTENCY").decimalValue())
                .isEqualByComparingTo(new BigDecimal("100.00"));

        // Case 2: Only WARN rule fails (1 of 10 has cn0=8.5) -> WARN, not FAILED
        String warnBatch = newBatch();
        for (int i = 0; i < 10; i++) {
            String cn0 = (i == 0) ? "8.50" : "45.20";
            insertPair(warnBatch, UUID.randomUUID().toString(), "XIAN", t0.plusSeconds(i * 30L),
                    "C19", "B1C", "23123456.789", cn0, "38.50", "4.500", null, true);
        }
        JsonNode warnReport = runAllEnabledRules(warnBatch);
        printScoreSummary("Case2-黄灯WARN(1/10载噪比越界)", warnReport);
        assertThat(warnReport.at("/run/status").asText()).isEqualTo("WARN");
        assertThat(warnReport.at("/run/qualityScore").decimalValue())
                .isGreaterThan(new BigDecimal("95.00"))
                .isLessThan(new BigDecimal("100.00"));
        assertThat(warnReport.at("/run/dimensionScores/VALIDITY").decimalValue())
                .isLessThan(new BigDecimal("100.00"));
        assertThat(warnReport.at("/run/dimensionScores/CONSISTENCY").decimalValue())
                .isEqualByComparingTo(new BigDecimal("100.00"));

        // Case 3: High overall score (>95) but ERROR rule SRC_TGT_DIFF fails (1/10 dropped) -> FAILED veto
        String failBatch = newBatch();
        for (int i = 0; i < 10; i++) {
            insertPair(failBatch, UUID.randomUUID().toString(), "XIAN", t0.plusSeconds(i * 30L),
                    "C19", "B1C", "23123456.789", "45.20", "38.50", "4.500", null, i != 0);
        }
        JsonNode failReport = runAllEnabledRules(failBatch);
        printScoreSummary("Case3-红灯FAILED一票否决(1/10同步丢失)", failReport);
        assertThat(failReport.at("/run/status").asText()).isEqualTo("FAILED");
        assertThat(failReport.at("/run/qualityScore").decimalValue())
                .isGreaterThan(new BigDecimal("95.00"));
        assertThat(failReport.at("/run/dimensionScores/CONSISTENCY").decimalValue())
                .isEqualByComparingTo(new BigDecimal("90.00"));
    }

    private JsonNode runAllEnabledRules(String batchId) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/dq/runs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "batchId": "%s" }
                                """.formatted(batchId)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString());
    }

    private void printScoreSummary(String label, JsonNode report) {
        System.out.printf("[SCORE] %s => status=%s, qualityScore=%s, dimensionScores=%s%n",
                label,
                report.at("/run/status").asText(),
                report.at("/run/qualityScore").asText(),
                report.at("/run/dimensionScores").toString());
    }

    private JsonNode runRules(String batchId, List<String> ruleCodes) throws Exception {
        String body = objectMapper.writeValueAsString(
                java.util.Map.of("batchId", batchId, "ruleCodes", ruleCodes)
        );
        MvcResult res = mockMvc.perform(post("/api/dq/runs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString());
    }

    private String newBatch() {
        String batchId = UUID.randomUUID().toString();
        createdBatches.add(batchId);
        return batchId;
    }

    private void insertPair(
            String batchId, String recordId, String stationId, LocalDateTime obsTime,
            String satId, String sigCode, String pseudo, String cn0, String elev, String timing,
            String customRawLine, boolean alsoTarget
    ) {
        insertSourceOnly(batchId, recordId, stationId, obsTime, satId, sigCode, pseudo, cn0, elev, timing, customRawLine);
        if (alsoTarget) {
            insertTargetOnly(batchId, recordId, stationId, obsTime, satId, sigCode, pseudo, cn0, elev, timing);
        }
    }

    private void insertSourceOnly(
            String batchId, String recordId, String stationId, LocalDateTime obsTime,
            String satId, String sigCode, String pseudo, String cn0, String elev, String timing,
            String customRawLine
    ) {
        String rawLine = customRawLine != null
                ? customRawLine
                : String.join(",", stationId, obsTime.toString(), satId, sigCode, pseudo, cn0, elev, timing);
        testSourceWriter.update(
                "INSERT INTO raw_record (record_id, batch_id, source_protocol, raw_line) VALUES (?, ?, ?, ?)",
                recordId, batchId, "HTTP_BATCH", rawLine
        );
        testSourceWriter.update(
                """
                INSERT INTO obs_source (
                    record_id, batch_id, station_id, observation_time, satellite_id,
                    signal_code, pseudorange_m, cn0_dbhz, elevation_deg, timing_error_ns
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                recordId, batchId, stationId,
                obsTime == null ? null : Timestamp.valueOf(obsTime),
                satId, sigCode,
                new BigDecimal(pseudo), new BigDecimal(cn0), new BigDecimal(elev), new BigDecimal(timing)
        );
    }

    private void insertTargetOnly(
            String batchId, String recordId, String stationId, LocalDateTime obsTime,
            String satId, String sigCode, String pseudo, String cn0, String elev, String timing
    ) {
        testTargetWriter.update(
                """
                INSERT INTO obs_target (
                    record_id, batch_id, station_id, observation_time, satellite_id,
                    signal_code, pseudorange_m, cn0_dbhz, elevation_deg, timing_error_ns
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                recordId, batchId, stationId,
                obsTime == null ? null : Timestamp.valueOf(obsTime),
                satId, sigCode,
                new BigDecimal(pseudo), new BigDecimal(cn0), new BigDecimal(elev), new BigDecimal(timing)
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

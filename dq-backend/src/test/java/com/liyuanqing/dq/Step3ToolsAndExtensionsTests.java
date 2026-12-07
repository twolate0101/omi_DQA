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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
class Step3ToolsAndExtensionsTests {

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
    private final List<String> createdTraceIds = new ArrayList<>();
    private final List<String> createdDsCodes = new ArrayList<>();
    private final List<String> createdCaseCodes = new ArrayList<>();

    @BeforeEach
    void setUp() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
        this.testSourceWriter = buildWriter("dq.datasource.source");
        this.testTargetWriter = buildWriter("dq.datasource.target");
    }

    @AfterEach
    void tearDown() {
        for (String traceId : createdTraceIds) {
            metaJdbcTemplate.update("DELETE FROM dq_trace_record WHERE trace_id = ?", traceId);
        }
        createdTraceIds.clear();

        for (String dsCode : createdDsCodes) {
            metaJdbcTemplate.update("DELETE FROM dq_datasource WHERE ds_code = ?", dsCode);
        }
        createdDsCodes.clear();

        for (String caseCode : createdCaseCodes) {
            metaJdbcTemplate.update("DELETE FROM dq_case_library WHERE case_code = ?", caseCode);
        }
        createdCaseCodes.clear();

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
    void agentToolChainClosesFullEvidenceAndTraceLoopWithTruncationGuard() throws Exception {
        String batchId = UUID.randomUUID().toString();
        createdBatches.add(batchId);
        String taskId = UUID.randomUUID().toString();
        LocalDateTime t0 = LocalDateTime.of(2026, 12, 6, 10, 0, 0);

        String okRec = UUID.randomUUID().toString();
        String s2Rec = UUID.randomUUID().toString();
        String s3Rec = UUID.randomUUID().toString();

        // 1. Normal record
        insertSourceWithLog(batchId, okRec, "XIAN", t0, "C19", "B1C", "SUCCESS");
        insertTargetWithLog(taskId, batchId, okRec, "XIAN", t0, "C19", "B1C", "SUCCESS", null, "Synced");

        // 2. S2: observation_time nullified in target
        insertSourceWithLog(batchId, s2Rec, "XIAN", t0.plusSeconds(30), "C20", "B2a", "SUCCESS");
        insertTargetWithLog(taskId, batchId, s2Rec, "XIAN", null, "C20", "B2a",
                "TRANSFORMED", "TIME_TRANSFORM_NULLIFIED", "observation_time nullified during sync");

        // 3. S3: filtered out in sync (missing in target)
        insertSourceWithLog(batchId, s3Rec, "BJFS", t0.plusSeconds(60), "C21", "B1I", "SUCCESS");
        testTargetWriter.update(
                "INSERT INTO sync_log (task_id, batch_id, record_id, status, error_code, detail) VALUES (?, ?, ?, ?, ?, ?)",
                taskId, batchId, s3Rec, "FILTERED", "FILTER_RULE_DROPPED", "Filtered by station=BJFS"
        );

        // Step A: Trigger quality check via /api/tools/run-quality-check
        MvcResult runRes = mockMvc.perform(post("/api/tools/run-quality-check")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "batchId": "%s", "ruleCodes": ["NOT_NULL_CORE", "SRC_TGT_DIFF"] }
                                """.formatted(batchId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.run.status").value("FAILED"))
                .andReturn();
        JsonNode runNode = objectMapper.readTree(runRes.getResponse().getContentAsString());
        String runId = runNode.at("/run/runId").asText();
        System.out.printf("[STEP3-TOOL] run-quality-check => runId=%s, status=%s, score=%s, failedRules=%d, totalAnomalies=%d%n",
                runId, runNode.at("/run/status").asText(), runNode.at("/run/qualityScore").asText(),
                runNode.at("/failedRules").size(), runNode.at("/totalAnomalies").asInt());

        // Step B: Query anomalies with limit=1 to verify truncation guard
        MvcResult anomRes = mockMvc.perform(get("/api/tools/runs/{runId}/anomalies", runId)
                        .param("limit", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.returnedSamples").value(1))
                .andExpect(jsonPath("$.truncated").value(true))
                .andReturn();
        JsonNode anomNode = objectMapper.readTree(anomRes.getResponse().getContentAsString());
        assertThat(anomNode.get("totalSamples").asInt()).isGreaterThan(1);
        System.out.printf("[STEP3-TOOL] anomalies(limit=1) => total=%d, returned=%d, truncated=%s%n",
                anomNode.get("totalSamples").asInt(), anomNode.get("returnedSamples").asInt(),
                anomNode.get("truncated").asBoolean());

        // Step C: Query collect logs (all SUCCESS)
        mockMvc.perform(get("/api/tools/batches/{batchId}/collect-logs", batchId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCount").value(3))
                .andExpect(jsonPath("$.hasFailureOrTimeout").value(false))
                .andExpect(jsonPath("$.statusCounts.SUCCESS").value(3));

        // Step D: Query sync logs (has TRANSFORMED + FILTERED)
        mockMvc.perform(get("/api/tools/batches/{batchId}/sync-logs", batchId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCount").value(3))
                .andExpect(jsonPath("$.hasFailureOrFiltered").value(true))
                .andExpect(jsonPath("$.statusCounts.FILTERED").value(1))
                .andExpect(jsonPath("$.statusCounts.TRANSFORMED").value(1));

        // Step E: Snapshot diff (batch mode & single record mode)
        mockMvc.perform(get("/api/tools/batches/{batchId}/snapshot-diff", batchId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sourceCount").value(3))
                .andExpect(jsonPath("$.targetCount").value(2))
                .andExpect(jsonPath("$.missingInTargetCount").value(1))
                .andExpect(jsonPath("$.fieldMismatchCount").value(1));

        mockMvc.perform(get("/api/tools/batches/{batchId}/snapshot-diff", batchId)
                        .param("recordId", s2Rec))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.singleDiffSummary.changedFields[0]").value("observation_time"));

        // Step F: Search historical cases (ruleCode=SRC_TGT_DIFF, keyword=置空 -> CASE_S2 ranked first)
        MvcResult caseRes = mockMvc.perform(get("/api/tools/cases/search")
                        .param("ruleCode", "SRC_TGT_DIFF")
                        .param("keyword", "置空"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].qualityCase.caseCode").value("CASE_S2"))
                .andReturn();
        JsonNode cases = objectMapper.readTree(caseRes.getResponse().getContentAsString());
        assertThat(cases.get(0).get("matchScore").asInt()).isGreaterThan(cases.get(1).get("matchScore").asInt());
        System.out.printf("[STEP3-CASE] search(SRC_TGT_DIFF, 置空) => top1=%s (score=%d), totalMatched=%d%n",
                cases.get(0).at("/qualityCase/caseCode").asText(),
                cases.get(0).get("matchScore").asInt(),
                cases.size());

        // Step G: Save trace record to /api/dq/traces and read back
        MvcResult traceRes = mockMvc.perform(post("/api/dq/traces")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "runId": "%s",
                                  "batchId": "%s",
                                  "recordId": "%s",
                                  "anomalySummary": "目标端 observation_time 被置空，且 BJFS 记录被同步过滤丢弃",
                                  "rootCauseNode": "SYNC",
                                  "conclusion": "同步链路同时存在时间置空转换与站点过滤规则误杀",
                                  "evidenceRefs": ["collect_log:SUCCESS=3", "sync_log:TRANSFORMED=1,FILTERED=1"],
                                  "matchedCaseCodes": ["CASE_S2", "CASE_S3"],
                                  "governanceAdvice": "关闭同步置空与站点过滤故障开关后重同步该批次",
                                  "createdBy": "AGENT"
                                }
                                """.formatted(runId, batchId, s2Rec)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.matchedCaseCodes[0]").value("CASE_S2"))
                .andReturn();
        String traceId = objectMapper.readTree(traceRes.getResponse().getContentAsString()).get("traceId").asText();
        createdTraceIds.add(traceId);

        mockMvc.perform(get("/api/dq/traces").param("batchId", batchId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].traceId").value(traceId))
                .andExpect(jsonPath("$[0].createdBy").value("AGENT"));
    }

    @Test
    void emptyEvidenceAndZeroMatchCaseSearchReturnObjectiveSignals() throws Exception {
        String nonexistentBatch = "nonexistent-" + UUID.randomUUID();

        mockMvc.perform(get("/api/tools/batches/{batchId}/collect-logs", nonexistentBatch))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCount").value(0))
                .andExpect(jsonPath("$.hasFailureOrTimeout").value(false));

        mockMvc.perform(get("/api/tools/batches/{batchId}/sync-logs", nonexistentBatch))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCount").value(0))
                .andExpect(jsonPath("$.hasFailureOrFiltered").value(false));

        mockMvc.perform(get("/api/tools/batches/{batchId}/snapshot-diff", nonexistentBatch))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hasRaw").value(false))
                .andExpect(jsonPath("$.hasSource").value(false))
                .andExpect(jsonPath("$.hasTarget").value(false));

        mockMvc.perform(get("/api/tools/cases/search")
                        .param("keyword", "不存在的火星信号故障XYZ999"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void datasourceManagementAndRealtimeCheckWorkAsExpected() throws Exception {
        // 1. Built-in MySQL datasources ping CONNECTED
        mockMvc.perform(post("/api/dq/datasources/BEIDOU_MYSQL_SOURCE/test"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reachable").value(true))
                .andExpect(jsonPath("$.status").value("CONNECTED"));

        mockMvc.perform(post("/api/dq/datasources/BEIDOU_MYSQL_TARGET/test"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reachable").value(true))
                .andExpect(jsonPath("$.status").value("CONNECTED"));

        // 2. Reserved TSDB datasource returns RESERVED_NOT_CONFIGURED clearly
        String tsdbCode = "TEST_TDENGINE_" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        createdDsCodes.add(tsdbCode);
        mockMvc.perform(post("/api/dq/datasources")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "dsCode": "%s",
                                  "dsName": "预留时序目标库",
                                  "dsRole": "TARGET",
                                  "dsType": "TDENGINE",
                                  "endpoint": "jdbc:TAOS-RS://localhost:6041/beidou_ts",
                                  "config": {"retentionDays": 30},
                                  "enabled": true
                                }
                                """.formatted(tsdbCode)))
                .andExpect(status().isCreated());

        MvcResult pingRes = mockMvc.perform(post("/api/dq/datasources/{dsCode}/test", tsdbCode))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reachable").value(false))
                .andExpect(jsonPath("$.status").value("RESERVED_NOT_CONFIGURED"))
                .andReturn();
        System.out.printf("[STEP3-DS] ping(%s) => %s%n", tsdbCode, pingRes.getResponse().getContentAsString());

        // 3. Realtime single-record check: normal -> PASSED, 9999.0 -> FAILED, cn0=8.5 -> WARN
        mockMvc.perform(post("/api/dq/realtime/check")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "rawLine": "XIAN,2026-12-06T10:00:00,C19,B1C,23123456.789,45.20,38.50,4.850",
                                  "stationId": "XIAN",
                                  "observationTime": "2026-12-06T10:00:00",
                                  "satelliteId": "C19",
                                  "signalCode": "B1C",
                                  "pseudorangeM": 23123456.789,
                                  "cn0Dbhz": 45.20,
                                  "elevationDeg": 38.50,
                                  "timingErrorNs": 4.850
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PASSED"))
                .andExpect(jsonPath("$.violations.length()").value(0));

        MvcResult rtFail = mockMvc.perform(post("/api/dq/realtime/check")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "rawLine": "XIAN,2026-12-06T10:00:00,C19,B1C,23123456.789,45.20,38.50,9999.0",
                                  "stationId": "XIAN",
                                  "observationTime": "2026-12-06T10:00:00",
                                  "satelliteId": "C19",
                                  "signalCode": "B1C",
                                  "pseudorangeM": 23123456.789,
                                  "cn0Dbhz": 45.20,
                                  "elevationDeg": 38.50,
                                  "timingErrorNs": 4.850
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.violations[0].ruleCode").value("REGEX_FORMAT"))
                .andReturn();

        MvcResult rtWarn = mockMvc.perform(post("/api/dq/realtime/check")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "stationId": "XIAN",
                                  "observationTime": "2026-12-06T10:00:00",
                                  "satelliteId": "C19",
                                  "signalCode": "B1C",
                                  "pseudorangeM": 23123456.789,
                                  "cn0Dbhz": 8.50,
                                  "elevationDeg": 38.50,
                                  "timingErrorNs": 4.850
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("WARN"))
                .andExpect(jsonPath("$.violations[0].ruleCode").value("RANGE_METRICS"))
                .andReturn();

        System.out.printf("[STEP3-RT] 9999.0 => %s | cn0=8.5 => %s%n",
                objectMapper.readTree(rtFail.getResponse().getContentAsString()).get("status").asText(),
                objectMapper.readTree(rtWarn.getResponse().getContentAsString()).get("status").asText());

        // Cleanup datasource via API
        mockMvc.perform(delete("/api/dq/datasources/{dsCode}", tsdbCode))
                .andExpect(status().isNoContent());
        createdDsCodes.remove(tsdbCode);
    }

    @Test
    void datasourceValidationAndPingRejectsInvalidDisabledOrUnboundEndpoints() throws Exception {
        // 1a. Invalid role rejected with 400
        mockMvc.perform(post("/api/dq/datasources")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "dsCode": "TEST_BAD_ROLE",
                                  "dsName": "非法角色",
                                  "dsRole": "INVALID_ROLE",
                                  "dsType": "MYSQL",
                                  "endpoint": "jdbc:mysql://localhost:3307/dq_source_db",
                                  "enabled": true
                                }
                                """))
                .andExpect(status().isBadRequest());

        // 1b. Disabled MySQL datasource -> reachable=false, status=DISABLED
        String disabledCode = "TEST_DIS_" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        createdDsCodes.add(disabledCode);
        mockMvc.perform(post("/api/dq/datasources")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "dsCode": "%s",
                                  "dsName": "已停用数据源",
                                  "dsRole": "SOURCE",
                                  "dsType": "MYSQL",
                                  "endpoint": "jdbc:mysql://localhost:3307/dq_source_db",
                                  "enabled": false
                                }
                                """.formatted(disabledCode)))
                .andExpect(status().isCreated());

        MvcResult disRes = mockMvc.perform(post("/api/dq/datasources/{dsCode}/test", disabledCode))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reachable").value(false))
                .andExpect(jsonPath("$.status").value("DISABLED"))
                .andReturn();

        // 1c. External unbound MySQL endpoint -> reachable=false, status=EXTERNAL_ENDPOINT_UNBOUND (never false positive!)
        String extCode = "TEST_EXT_" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        createdDsCodes.add(extCode);
        mockMvc.perform(post("/api/dq/datasources")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "dsCode": "%s",
                                  "dsName": "外部假MySQL",
                                  "dsRole": "SOURCE",
                                  "dsType": "MYSQL",
                                  "endpoint": "jdbc:mysql://nonexistent-host:9999/fake_db",
                                  "enabled": true
                                }
                                """.formatted(extCode)))
                .andExpect(status().isCreated());

        MvcResult extRes = mockMvc.perform(post("/api/dq/datasources/{dsCode}/test", extCode))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reachable").value(false))
                .andExpect(jsonPath("$.status").value("EXTERNAL_ENDPOINT_UNBOUND"))
                .andReturn();

        System.out.printf("[FIX-1] disabled=%s | external=%s%n",
                objectMapper.readTree(disRes.getResponse().getContentAsString()).get("status").asText(),
                objectMapper.readTree(extRes.getResponse().getContentAsString()).get("status").asText());
    }

    @Test
    void realtimeCheckRejectsUnsupportedOrUnknownRulesAndDeduplicatesRuleCodes() throws Exception {
        // 2a. Unsupported batch rule (COMPLETENESS_90) or unknown rule -> 400 BAD_REQUEST (never silent PASSED)
        mockMvc.perform(post("/api/dq/realtime/check")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "stationId": "BAD",
                                  "signalCode": "L1",
                                  "cn0Dbhz": 5.0,
                                  "ruleCodes": ["COMPLETENESS_90", "NON_EXISTENT_RULE"]
                                }
                                """))
                .andExpect(status().isBadRequest());

        // 2b. Mixed-case duplicate ruleCodes deduplicated -> checkedRules=1, failedRules=1, violations=1
        MvcResult dupRes = mockMvc.perform(post("/api/dq/realtime/check")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "stationId": "XIAN",
                                  "observationTime": "2026-12-07T10:00:00",
                                  "satelliteId": "C19",
                                  "signalCode": "B1C",
                                  "pseudorangeM": 23123456.789,
                                  "cn0Dbhz": 8.50,
                                  "elevationDeg": 38.50,
                                  "timingErrorNs": 4.850,
                                  "ruleCodes": ["RANGE_METRICS", "range_metrics", "RANGE_METRICS"]
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("WARN"))
                .andExpect(jsonPath("$.checkedRules").value(1))
                .andExpect(jsonPath("$.failedRules").value(1))
                .andExpect(jsonPath("$.violations.length()").value(1))
                .andReturn();
        System.out.printf("[FIX-2] dedup RANGE_METRICS => %s%n", dupRes.getResponse().getContentAsString());
    }

    @Test
    void caseSearchSuppressesNegatedTermsAndDeduplicatesRepeatedKeywords() throws Exception {
        // 3a. Negation suppression: COMPLETENESS_90 + "超时 断连" -> CASE_S6A strictly beats CASE_S6B
        MvcResult s6Res = mockMvc.perform(get("/api/tools/cases/search")
                        .param("ruleCode", "COMPLETENESS_90")
                        .param("keyword", "超时 断连"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].qualityCase.caseCode").value("CASE_S6A"))
                .andReturn();
        JsonNode s6Arr = objectMapper.readTree(s6Res.getResponse().getContentAsString());
        assertThat(s6Arr.size()).isGreaterThanOrEqualTo(2);
        int s6aScore = s6Arr.get(0).get("matchScore").asInt();
        int s6bScore = s6Arr.get(1).get("matchScore").asInt();
        assertThat(s6aScore).isGreaterThan(s6bScore);

        // 3b. Repeated token stuffing: REGEX_FORMAT + "正常 正常 正常" -> CASE_S1 still ranks #1
        MvcResult dupKwRes = mockMvc.perform(get("/api/tools/cases/search")
                        .param("ruleCode", "REGEX_FORMAT")
                        .param("keyword", "正常 正常 正常"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].qualityCase.caseCode").value("CASE_S1"))
                .andReturn();
        JsonNode dupKwArr = objectMapper.readTree(dupKwRes.getResponse().getContentAsString());
        System.out.printf("[FIX-3] S6A=%d vs S6B=%d | REGEX+正常x3 top1=%s(score=%d)%n",
                s6aScore, s6bScore,
                dupKwArr.get(0).at("/qualityCase/caseCode").asText(),
                dupKwArr.get(0).get("matchScore").asInt());
    }

    @Test
    void traceValidationRejectsOversizedIdsAndInvalidRootCauseNodeAndSupportsCrud() throws Exception {
        // 4a. 48-char batchId -> 400 BAD_REQUEST (not 500 SQL error)
        mockMvc.perform(post("/api/dq/traces")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "batchId": "123456789012345678901234567890123456789012345678",
                                  "anomalySummary": "超长批次ID测试",
                                  "rootCauseNode": "SYNC",
                                  "conclusion": "应返回400",
                                  "governanceAdvice": "检查ID长度"
                                }
                                """))
                .andExpect(status().isBadRequest());

        // 4b. Invalid rootCauseNode -> 400 BAD_REQUEST
        mockMvc.perform(post("/api/dq/traces")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "batchId": "%s",
                                  "anomalySummary": "非法节点枚举测试",
                                  "rootCauseNode": "MARS_NODE",
                                  "conclusion": "应返回400",
                                  "governanceAdvice": "检查枚举"
                                }
                                """.formatted(UUID.randomUUID())))
                .andExpect(status().isBadRequest());

        // 5. CaseController & TraceRecordController CRUD coverage
        String caseCode = "TEST_CASE_" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        createdCaseCodes.add(caseCode);
        mockMvc.perform(post("/api/dq/cases")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "caseCode": "%s",
                                  "title": "测试案例",
                                  "ruleCodes": ["RANGE_METRICS"],
                                  "symptomPattern": "测试症状",
                                  "rootCauseNode": "SOURCE",
                                  "rootCauseDetail": "测试根因",
                                  "governanceAdvice": "测试建议",
                                  "keywords": "测试关键词"
                                }
                                """.formatted(caseCode)))
                .andExpect(status().isCreated());

        mockMvc.perform(put("/api/dq/cases/{caseCode}", caseCode)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "测试案例(已更新)",
                                  "ruleCodes": ["RANGE_METRICS"],
                                  "symptomPattern": "更新症状",
                                  "rootCauseNode": "UNKNOWN",
                                  "rootCauseDetail": "更新根因",
                                  "governanceAdvice": "更新建议",
                                  "keywords": "更新关键词"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rootCauseNode").value("UNKNOWN"));

        mockMvc.perform(delete("/api/dq/cases/{caseCode}", caseCode))
                .andExpect(status().isNoContent());
        createdCaseCodes.remove(caseCode);
    }

    private void insertSourceWithLog(
            String batchId, String recordId, String stationId, LocalDateTime obsTime,
            String satId, String sigCode, String logStatus
    ) {
        testSourceWriter.update(
                "INSERT INTO raw_record (record_id, batch_id, source_protocol, raw_line) VALUES (?, ?, ?, ?)",
                recordId, batchId, "HTTP_BATCH",
                stationId + "," + obsTime + "," + satId + "," + sigCode + ",23123456.789,45.20,38.50,4.500"
        );
        testSourceWriter.update(
                """
                INSERT INTO obs_source (
                    record_id, batch_id, station_id, observation_time, satellite_id,
                    signal_code, pseudorange_m, cn0_dbhz, elevation_deg, timing_error_ns
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                recordId, batchId, stationId, Timestamp.valueOf(obsTime), satId, sigCode,
                new BigDecimal("23123456.789"), new BigDecimal("45.20"),
                new BigDecimal("38.50"), new BigDecimal("4.500")
        );
        testSourceWriter.update(
                "INSERT INTO collect_log (batch_id, record_id, station_id, source_protocol, status, detail) VALUES (?, ?, ?, ?, ?, ?)",
                batchId, recordId, stationId, "HTTP_BATCH", logStatus, "Collected successfully"
        );
    }

    private void insertTargetWithLog(
            String taskId, String batchId, String recordId, String stationId, LocalDateTime obsTime,
            String satId, String sigCode, String logStatus, String errorCode, String detail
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
                new BigDecimal("23123456.789"), new BigDecimal("45.20"),
                new BigDecimal("38.50"), new BigDecimal("4.500")
        );
        testTargetWriter.update(
                "INSERT INTO sync_log (task_id, batch_id, record_id, status, error_code, detail) VALUES (?, ?, ?, ?, ?, ?)",
                taskId, batchId, recordId, logStatus, errorCode, detail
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

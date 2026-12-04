package com.liyuanqing.simulator;

import com.liyuanqing.simulator.service.FaultConfigService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
class PipelineSimulatorFlowTests {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    @Qualifier("sourceJdbcTemplate")
    private JdbcTemplate sourceJdbcTemplate;

    @Autowired
    @Qualifier("targetJdbcTemplate")
    private JdbcTemplate targetJdbcTemplate;

    @Autowired
    private FaultConfigService faultConfigService;

    private MockMvc mockMvc;
    private final List<String> createdBatches = new ArrayList<>();

    @BeforeEach
    void setUp() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
        faultConfigService.reset();
    }

    @AfterEach
    void tearDown() {
        faultConfigService.reset();
        for (String batchId : createdBatches) {
            targetJdbcTemplate.update("DELETE FROM sync_log WHERE batch_id = ?", batchId);
            targetJdbcTemplate.update("DELETE FROM obs_target WHERE batch_id = ?", batchId);
            sourceJdbcTemplate.update("DELETE FROM collect_log WHERE batch_id = ?", batchId);
            sourceJdbcTemplate.update("DELETE FROM obs_source WHERE batch_id = ?", batchId);
            sourceJdbcTemplate.update("DELETE FROM raw_record WHERE batch_id = ?", batchId);
        }
        createdBatches.clear();
    }

    @Test
    void collectPreservesRawAndLogWhenOneLineIsCorrupted() throws Exception {
        String batchId = UUID.randomUUID().toString();
        createdBatches.add(batchId);

        String body = """
                {
                  "batchId": "%s",
                  "sourceProtocol": "FTP_SIM",
                  "rawLines": [
                    "XIAN,2026-12-04T10:00:00,C19,B1C,23123456.789,45.20,38.50,4.850",
                    "XIAN,2026-12-04T10:00:30,C19,B1C,BAD_NUM,45.20,38.50,4.850"
                  ]
                }
                """.formatted(batchId);

        mockMvc.perform(post("/api/sim/collect")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.batchId").value(batchId))
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.succeeded").value(1))
                .andExpect(jsonPath("$.failed").value(1));

        Integer rawCount = sourceJdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM raw_record WHERE batch_id = ?", Integer.class, batchId);
        Integer sourceCount = sourceJdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM obs_source WHERE batch_id = ?", Integer.class, batchId);
        Integer okLogCount = sourceJdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM collect_log WHERE batch_id = ? AND status = 'SUCCESS'", Integer.class, batchId);
        Integer failLogCount = sourceJdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM collect_log WHERE batch_id = ? AND status = 'FAILED'", Integer.class, batchId);

        assertThat(rawCount).isEqualTo(2);
        assertThat(sourceCount).isEqualTo(1);
        assertThat(okLogCount).isEqualTo(1);
        assertThat(failLogCount).isEqualTo(1);
    }

    @Test
    void syncRespectsFilterDropAndNullifyFaultSwitches() throws Exception {
        String batchId = UUID.randomUUID().toString();
        createdBatches.add(batchId);

        String collectBody = """
                {
                  "batchId": "%s",
                  "rawLines": [
                    "XIAN,2026-12-04T10:00:00,C19,B1C,23123456.789,45.20,38.50,4.850",
                    "BJFS,2026-12-04T10:00:00,C20,B2a,23223456.100,44.10,40.00,3.200"
                  ]
                }
                """.formatted(batchId);

        mockMvc.perform(post("/api/sim/collect")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(collectBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.succeeded").value(2));

        String faultsBody = """
                {
                  "collect": {
                    "failParse": false,
                    "failSourceWrite": false,
                    "targetStationIds": []
                  },
                  "sync": {
                    "targetConnectionFailure": false,
                    "filterDropStationIds": ["XIAN"],
                    "filterDropSignalCodes": [],
                    "nullifyObservationTime": true,
                    "syncDelayMs": 0
                  }
                }
                """;

        mockMvc.perform(put("/api/sim/faults")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(faultsBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sync.nullifyObservationTime").value(true));

        mockMvc.perform(get("/api/sim/faults"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sync.filterDropStationIds[0]").value("XIAN"));

        mockMvc.perform(post("/api/sim/sync/{batchId}", batchId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalRead").value(2))
                .andExpect(jsonPath("$.filtered").value(1))
                .andExpect(jsonPath("$.transformed").value(1))
                .andExpect(jsonPath("$.synced").value(0));

        Integer targetCount = targetJdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM obs_target WHERE batch_id = ?", Integer.class, batchId);
        Integer nullTimeTargetCount = targetJdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM obs_target WHERE batch_id = ? AND observation_time IS NULL",
                Integer.class, batchId);
        Integer filteredLogs = targetJdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sync_log WHERE batch_id = ? AND status = 'FILTERED'",
                Integer.class, batchId);
        Integer transformedLogs = targetJdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sync_log WHERE batch_id = ? AND status = 'TRANSFORMED'",
                Integer.class, batchId);

        assertThat(targetCount).isEqualTo(1);
        assertThat(nullTimeTargetCount).isEqualTo(1);
        assertThat(filteredLogs).isEqualTo(1);
        assertThat(transformedLogs).isEqualTo(1);
    }

    @Test
    void openApiDocsEndpointExposesSimulatorApis() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/sim/collect']").exists())
                .andExpect(jsonPath("$.paths['/api/sim/sync/{batchId}']").exists())
                .andExpect(jsonPath("$.paths['/api/sim/faults']").exists());
    }
}

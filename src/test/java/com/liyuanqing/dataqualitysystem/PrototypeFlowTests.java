package com.liyuanqing.dataqualitysystem;

import java.util.HashSet;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@Transactional
class PrototypeFlowTests {
    @Autowired PrototypeController controller;
    @Autowired ObjectMapper mapper;

    @Test
    void demoLinksAllThreeFindingsToRecordEvidence() throws Exception {
        MockMvc api = MockMvcBuilders.standaloneSetup(controller).build();
        var response = api.perform(post("/api/batches/demo")).andExpect(status().isCreated()).andReturn();
        JsonNode batch = mapper.readTree(response.getResponse().getContentAsByteArray());
        String path = "/api/batches/" + batch.get("batch_id").asString();
        api.perform(get(path)).andExpect(status().isOk());
        assertEquals(4, batch.get("records").size());
        assertEquals(4, batch.get("findings").size());
        var affected = new HashSet<String>();
        assertEquals(4, batch.get("rules").size());
        for (var rule : batch.get("rules")) assertEquals(1, rule.get("failed").asInt());
        for (var finding : batch.get("findings")) {
            affected.add(finding.get("record_id").asString());
            var detail = api.perform(get(path + "/records/" + finding.get("record_id").asString()))
                    .andExpect(status().isOk()).andReturn();
            JsonNode trace = mapper.readTree(detail.getResponse().getContentAsByteArray());
            assertEquals(2, trace.get("logs").size());
            assertFalse(trace.get("analysis").isEmpty());
            assertEquals(1, trace.get("source").size());
            switch (finding.get("rule_code").asString()) {
                case "TARGET_PRESENT" -> {
                    assertTrue(trace.get("target").isEmpty());
                    for (var check : trace.get("checks")) assertNotEquals("FIELDS_MATCH", check.get("rule_code").asString());
                }
                case "FIELDS_MATCH" -> {
                    assertTrue(trace.at("/field_differences/observation_time/target").isNull());
                    assertFalse(trace.get("field_differences").get("observation_time").get("source").isNull());
                }
                case "RAW_MARKER" -> assertTrue(trace.at("/raw/raw_line").asString().endsWith("|9999.0"));
                case "TIME_PRESENT" -> assertTrue(trace.at("/target/0/observation_time").isNull());
                default -> fail("Unexpected rule");
            }
        }
        assertEquals(3, affected.size());
        assertRule(batch, "FIELDS_MATCH", 3, 1);
    }

    @Test
    void invalidInputKeepsRawEvidenceAndCanonicalMarkerPasses() throws Exception {
        MockMvc api = MockMvcBuilders.standaloneSetup(controller).build();
        var response = api.perform(post("/api/batches").contentType("application/json").content("""
                [{"raw":"malformed"},{"raw":"ST01|2026-11-27T16:00:00|C01|9999"}]
                """)).andExpect(status().isCreated()).andReturn();
        JsonNode batch = mapper.readTree(response.getResponse().getContentAsByteArray());
        assertEquals("FAILED", batch.at("/records/0/collection_status").asString());
        assertTrue(batch.get("findings").isEmpty());
        assertEquals(1, batch.at("/collection/failed").asInt());
        assertEquals(1, batch.at("/collection/succeeded").asInt());
        for (var rule : batch.get("rules")) assertEquals(1, rule.get("checked").asInt());
        var id = batch.at("/records/0/record_id").asString();
        api.perform(get("/api/batches/unknown/records/" + id)).andExpect(status().isNotFound());
        api.perform(post("/api/batches").contentType("application/json").content("[]"))
                .andExpect(status().isBadRequest());
    }

    private void assertRule(JsonNode batch, String code, int checked, int failed) {
        for (var rule : batch.get("rules")) {
            if (code.equals(rule.get("rule_code").asString())) {
                assertEquals(checked, rule.get("checked").asInt());
                assertEquals(failed, rule.get("failed").asInt());
                return;
            }
        }
        fail("Missing rule " + code);
    }

    private JsonNode submitBatch(String json) throws Exception {
        var api = MockMvcBuilders.standaloneSetup(controller).build();
        var result = api.perform(post("/api/batches").contentType("application/json").content(json))
                .andExpect(status().isCreated()).andReturn();
        return mapper.readTree(result.getResponse().getContentAsByteArray());
    }

    private JsonNode getJson(String path) throws Exception {
        var result = MockMvcBuilders.standaloneSetup(controller).build().perform(get(path))
                .andExpect(status().isOk()).andReturn();
        return mapper.readTree(result.getResponse().getContentAsByteArray());
    }

    @Test
    void allInvalidIsCompletedWithFailuresAndNoChecks() throws Exception {
        var created = submitBatch("""
                [{"raw":"malformed"},{"raw":"ST01|bad-time|C01|4"}]
                """);
        String path = "/api/batches/" + created.get("batch_id").asString();
        var report = getJson(path);
        assertEquals("COMPLETED", report.get("status").asString());
        assertEquals(2, report.at("/collection/total").asInt());
        assertEquals(0, report.at("/collection/succeeded").asInt());
        assertEquals(2, report.at("/collection/failed").asInt());
        assertEquals(2, report.at("/collection/failures").size());
        assertTrue(report.get("rules").isEmpty());
        assertTrue(report.get("findings").isEmpty());
        for (var failure : report.at("/collection/failures")) {
            var trace = getJson(path + "/records/" + failure.get("record_id").asString());
            assertFalse(trace.at("/raw/raw_line").asString().isBlank());
            assertEquals("FAILED", trace.at("/logs/0/outcome").asString());
            assertEquals(trace.at("/logs/0/detail").asString(), failure.get("collection_detail").asString());
            assertTrue(trace.get("source").isEmpty());
            assertTrue(trace.get("target").isEmpty());
            assertTrue(trace.get("checks").isEmpty());
        }
    }

    @Test
    void changedValueAndEqualNullTimesAreDistinguished() throws Exception {
        var batch = submitBatch("""
                [{"raw":"ST01||C01|123.5"},{"raw":"ST01||C01|123.500000"},
                 {"raw":"ST01|2026-11-27T16:00:00|C01|123.5","syncMode":"CHANGE_VALUE"}]
                """);
        assertRule(batch, "TIME_PRESENT", 3, 2);
        assertRule(batch, "FIELDS_MATCH", 3, 1);
        var trace = getJson("/api/batches/" + batch.get("batch_id").asString()
                + "/records/" + batch.at("/records/2/record_id").asString());
        assertEquals(1, trace.get("field_differences").size());
        assertEquals(123.5, trace.at("/field_differences/observation_value/source").asDouble());
        assertEquals(0, trace.at("/field_differences/observation_value/target").asDouble());
        assertEquals(1, trace.get("target").size());
    }
}

package com.liyuanqing.dq.repository;

import com.liyuanqing.dq.config.JsonHelper;
import com.liyuanqing.dq.model.Step3Models.QualityCase;
import com.liyuanqing.dq.model.Step3Models.QualityCaseUpsertRequest;
import com.liyuanqing.dq.model.Step3Models.TraceRecord;
import com.liyuanqing.dq.model.Step3Models.TraceRecordCreateRequest;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class CaseAndTraceRepository {

    private final JdbcTemplate metaJdbcTemplate;
    private final JsonHelper jsonHelper;

    public CaseAndTraceRepository(
            @Qualifier("metaJdbcTemplate") JdbcTemplate metaJdbcTemplate,
            JsonHelper jsonHelper
    ) {
        this.metaJdbcTemplate = metaJdbcTemplate;
        this.jsonHelper = jsonHelper;
    }

    // ==================== dq_case_library ====================

    public List<QualityCase> findAllCases() {
        return metaJdbcTemplate.query("SELECT * FROM dq_case_library ORDER BY case_id ASC", caseRowMapper());
    }

    public Optional<QualityCase> findCaseByCode(String caseCode) {
        List<QualityCase> rows = metaJdbcTemplate.query(
                "SELECT * FROM dq_case_library WHERE case_code = ?",
                caseRowMapper(),
                caseCode
        );
        return rows.stream().findFirst();
    }

    public QualityCase createCase(QualityCaseUpsertRequest req) {
        String ruleCodesJson = jsonHelper.toJson(req.ruleCodes() == null ? List.of() : req.ruleCodes());
        metaJdbcTemplate.update(
                """
                INSERT INTO dq_case_library (
                    case_code, title, rule_codes_json, symptom_pattern,
                    root_cause_node, root_cause_detail, governance_advice, keywords
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                req.caseCode().trim(),
                req.title().trim(),
                ruleCodesJson,
                req.symptomPattern().trim(),
                req.rootCauseNode().trim().toUpperCase(),
                req.rootCauseDetail().trim(),
                req.governanceAdvice().trim(),
                req.keywords() == null ? "" : req.keywords().trim()
        );
        return findCaseByCode(req.caseCode().trim()).orElseThrow();
    }

    public Optional<QualityCase> updateCase(String caseCode, QualityCaseUpsertRequest req) {
        String ruleCodesJson = jsonHelper.toJson(req.ruleCodes() == null ? List.of() : req.ruleCodes());
        int updated = metaJdbcTemplate.update(
                """
                UPDATE dq_case_library
                SET title = ?, rule_codes_json = ?, symptom_pattern = ?,
                    root_cause_node = ?, root_cause_detail = ?, governance_advice = ?, keywords = ?
                WHERE case_code = ?
                """,
                req.title().trim(),
                ruleCodesJson,
                req.symptomPattern().trim(),
                req.rootCauseNode().trim().toUpperCase(),
                req.rootCauseDetail().trim(),
                req.governanceAdvice().trim(),
                req.keywords() == null ? "" : req.keywords().trim(),
                caseCode
        );
        return updated == 0 ? Optional.empty() : findCaseByCode(caseCode);
    }

    public boolean deleteCase(String caseCode) {
        return metaJdbcTemplate.update("DELETE FROM dq_case_library WHERE case_code = ?", caseCode) > 0;
    }

    // ==================== dq_trace_record ====================

    public TraceRecord createTraceRecord(TraceRecordCreateRequest req) {
        String traceId = UUID.randomUUID().toString();
        String evidenceJson = jsonHelper.toJson(req.evidenceRefs() == null ? List.of() : req.evidenceRefs());
        String matchedCasesJson = jsonHelper.toJson(req.matchedCaseCodes() == null ? List.of() : req.matchedCaseCodes());
        String createdBy = (req.createdBy() == null || req.createdBy().isBlank())
                ? "MANUAL"
                : req.createdBy().trim().toUpperCase();

        metaJdbcTemplate.update(
                """
                INSERT INTO dq_trace_record (
                    trace_id, run_id, batch_id, record_id, anomaly_summary,
                    root_cause_node, conclusion, evidence_refs_json,
                    matched_case_codes_json, governance_advice, created_by
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                traceId,
                emptyToNull(req.runId()),
                req.batchId().trim(),
                emptyToNull(req.recordId()),
                truncate(req.anomalySummary(), 500),
                req.rootCauseNode().trim().toUpperCase(),
                truncate(req.conclusion(), 1000),
                evidenceJson,
                matchedCasesJson,
                truncate(req.governanceAdvice(), 1000),
                createdBy
        );
        return findTraceById(traceId).orElseThrow();
    }

    public Optional<TraceRecord> findTraceById(String traceId) {
        List<TraceRecord> rows = metaJdbcTemplate.query(
                "SELECT * FROM dq_trace_record WHERE trace_id = ?",
                traceRowMapper(),
                traceId
        );
        return rows.stream().findFirst();
    }

    public List<TraceRecord> findTraces(String batchId, String runId, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 100));
        if (batchId != null && !batchId.isBlank() && runId != null && !runId.isBlank()) {
            return metaJdbcTemplate.query(
                    "SELECT * FROM dq_trace_record WHERE batch_id = ? AND run_id = ? ORDER BY created_at DESC LIMIT ?",
                    traceRowMapper(), batchId, runId, safeLimit
            );
        }
        if (batchId != null && !batchId.isBlank()) {
            return metaJdbcTemplate.query(
                    "SELECT * FROM dq_trace_record WHERE batch_id = ? ORDER BY created_at DESC LIMIT ?",
                    traceRowMapper(), batchId, safeLimit
            );
        }
        if (runId != null && !runId.isBlank()) {
            return metaJdbcTemplate.query(
                    "SELECT * FROM dq_trace_record WHERE run_id = ? ORDER BY created_at DESC LIMIT ?",
                    traceRowMapper(), runId, safeLimit
            );
        }
        return metaJdbcTemplate.query(
                "SELECT * FROM dq_trace_record ORDER BY created_at DESC LIMIT ?",
                traceRowMapper(), safeLimit
        );
    }

    public boolean deleteTrace(String traceId) {
        return metaJdbcTemplate.update("DELETE FROM dq_trace_record WHERE trace_id = ?", traceId) > 0;
    }

    private RowMapper<QualityCase> caseRowMapper() {
        return (rs, rowNum) -> new QualityCase(
                rs.getLong("case_id"),
                rs.getString("case_code"),
                rs.getString("title"),
                jsonHelper.readStringList(rs.getString("rule_codes_json")),
                rs.getString("symptom_pattern"),
                rs.getString("root_cause_node"),
                rs.getString("root_cause_detail"),
                rs.getString("governance_advice"),
                rs.getString("keywords"),
                toLocalDateTime(rs.getTimestamp("created_at")),
                toLocalDateTime(rs.getTimestamp("updated_at"))
        );
    }

    private RowMapper<TraceRecord> traceRowMapper() {
        return (rs, rowNum) -> new TraceRecord(
                rs.getString("trace_id"),
                rs.getString("run_id"),
                rs.getString("batch_id"),
                rs.getString("record_id"),
                rs.getString("anomaly_summary"),
                rs.getString("root_cause_node"),
                rs.getString("conclusion"),
                jsonHelper.readStringList(rs.getString("evidence_refs_json")),
                jsonHelper.readStringList(rs.getString("matched_case_codes_json")),
                rs.getString("governance_advice"),
                rs.getString("created_by"),
                toLocalDateTime(rs.getTimestamp("created_at"))
        );
    }

    private static LocalDateTime toLocalDateTime(Timestamp ts) {
        return ts == null ? null : ts.toLocalDateTime();
    }

    private static String emptyToNull(String s) {
        return (s == null || s.isBlank()) ? null : s.trim();
    }

    private static String truncate(String s, int maxLen) {
        if (s == null) {
            return "";
        }
        return s.length() <= maxLen ? s : s.substring(0, maxLen);
    }
}

package com.liyuanqing.dq.repository;

import com.liyuanqing.dq.config.JsonHelper;
import com.liyuanqing.dq.model.DqModels.DqAnomalySample;
import com.liyuanqing.dq.model.DqModels.DqRule;
import com.liyuanqing.dq.model.DqModels.DqRuleResult;
import com.liyuanqing.dq.model.DqModels.DqTask;
import com.liyuanqing.dq.model.DqModels.DqTaskRun;
import com.liyuanqing.dq.model.DqModels.RuleUpsertRequest;
import com.liyuanqing.dq.model.DqModels.TaskUpsertRequest;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

@Repository
public class DqMetaRepository {

    private final JdbcTemplate metaJdbcTemplate;
    private final JsonHelper jsonHelper;

    public DqMetaRepository(
            @Qualifier("metaJdbcTemplate") JdbcTemplate metaJdbcTemplate,
            JsonHelper jsonHelper
    ) {
        this.metaJdbcTemplate = metaJdbcTemplate;
        this.jsonHelper = jsonHelper;
    }

    // ==================== dq_rule ====================

    public List<DqRule> findAllRules() {
        return metaJdbcTemplate.query(
                "SELECT * FROM dq_rule ORDER BY rule_id ASC",
                ruleRowMapper()
        );
    }

    public List<DqRule> findEnabledRules() {
        return metaJdbcTemplate.query(
                "SELECT * FROM dq_rule WHERE enabled = TRUE ORDER BY rule_id ASC",
                ruleRowMapper()
        );
    }

    public Optional<DqRule> findRuleByCode(String ruleCode) {
        List<DqRule> rows = metaJdbcTemplate.query(
                "SELECT * FROM dq_rule WHERE rule_code = ?",
                ruleRowMapper(),
                ruleCode
        );
        return rows.stream().findFirst();
    }

    public DqRule createRule(RuleUpsertRequest req) {
        String paramsJson = jsonHelper.toJson(req.params() == null ? Map.of() : req.params());
        String dimension = (req.dimension() == null || req.dimension().isBlank()) ? "VALIDITY" : req.dimension().trim().toUpperCase();
        BigDecimal weight = (req.weight() == null || req.weight().compareTo(BigDecimal.ZERO) <= 0)
                ? BigDecimal.ONE : req.weight();
        String severity = (req.severity() == null || req.severity().isBlank()) ? "ERROR" : req.severity().trim().toUpperCase();
        boolean enabled = req.enabled() == null || req.enabled();

        metaJdbcTemplate.update(
                """
                INSERT INTO dq_rule (
                    rule_code, rule_name, rule_type, target_layer, dimension, weight, params_json, severity, enabled, description
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                req.ruleCode().trim(),
                req.ruleName().trim(),
                req.ruleType().trim(),
                req.targetLayer().trim(),
                dimension,
                weight,
                paramsJson,
                severity,
                enabled,
                req.description()
        );
        return findRuleByCode(req.ruleCode().trim()).orElseThrow();
    }

    public Optional<DqRule> updateRule(String ruleCode, RuleUpsertRequest req) {
        String paramsJson = jsonHelper.toJson(req.params() == null ? Map.of() : req.params());
        String dimension = (req.dimension() == null || req.dimension().isBlank()) ? "VALIDITY" : req.dimension().trim().toUpperCase();
        BigDecimal weight = (req.weight() == null || req.weight().compareTo(BigDecimal.ZERO) <= 0)
                ? BigDecimal.ONE : req.weight();
        String severity = (req.severity() == null || req.severity().isBlank()) ? "ERROR" : req.severity().trim().toUpperCase();
        boolean enabled = req.enabled() == null || req.enabled();

        int updated = metaJdbcTemplate.update(
                """
                UPDATE dq_rule
                SET rule_name = ?, rule_type = ?, target_layer = ?, dimension = ?, weight = ?,
                    params_json = ?, severity = ?, enabled = ?, description = ?
                WHERE rule_code = ?
                """,
                req.ruleName().trim(),
                req.ruleType().trim(),
                req.targetLayer().trim(),
                dimension,
                weight,
                paramsJson,
                severity,
                enabled,
                req.description(),
                ruleCode
        );
        return updated == 0 ? Optional.empty() : findRuleByCode(ruleCode);
    }

    public Optional<DqRule> setRuleEnabled(String ruleCode, boolean enabled) {
        int updated = metaJdbcTemplate.update(
                "UPDATE dq_rule SET enabled = ? WHERE rule_code = ?",
                enabled, ruleCode
        );
        return updated == 0 ? Optional.empty() : findRuleByCode(ruleCode);
    }

    public boolean deleteRule(String ruleCode) {
        return metaJdbcTemplate.update("DELETE FROM dq_rule WHERE rule_code = ?", ruleCode) > 0;
    }

    // ==================== dq_task ====================

    public List<DqTask> findAllTasks() {
        return metaJdbcTemplate.query(
                "SELECT * FROM dq_task ORDER BY task_id ASC",
                taskRowMapper()
        );
    }

    public List<DqTask> findEnabledScheduledTasks() {
        return metaJdbcTemplate.query(
                "SELECT * FROM dq_task WHERE enabled = TRUE AND cron_expression IS NOT NULL AND cron_expression <> '' ORDER BY task_id ASC",
                taskRowMapper()
        );
    }

    public Optional<DqTask> findTaskById(long taskId) {
        List<DqTask> rows = metaJdbcTemplate.query(
                "SELECT * FROM dq_task WHERE task_id = ?",
                taskRowMapper(),
                taskId
        );
        return rows.stream().findFirst();
    }

    public DqTask createTask(TaskUpsertRequest req) {
        String ruleCodesJson = jsonHelper.toJson(req.ruleCodes() == null ? List.of() : req.ruleCodes());
        String sampleMode = (req.sampleMode() == null || req.sampleMode().isBlank()) ? "FULL" : req.sampleMode().trim().toUpperCase();
        String cron = (req.cronExpression() == null || req.cronExpression().isBlank()) ? null : req.cronExpression().trim();
        boolean enabled = req.enabled() == null || req.enabled();

        KeyHolder keyHolder = new GeneratedKeyHolder();
        metaJdbcTemplate.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    """
                    INSERT INTO dq_task (
                        task_name, description, rule_codes_json, sample_mode, sample_value, cron_expression, enabled
                    ) VALUES (?, ?, ?, ?, ?, ?, ?)
                    """,
                    Statement.RETURN_GENERATED_KEYS
            );
            ps.setString(1, req.taskName().trim());
            ps.setString(2, req.description());
            ps.setString(3, ruleCodesJson);
            ps.setString(4, sampleMode);
            ps.setBigDecimal(5, req.sampleValue());
            ps.setString(6, cron);
            ps.setBoolean(7, enabled);
            return ps;
        }, keyHolder);

        long taskId = Objects.requireNonNull(keyHolder.getKey()).longValue();
        return findTaskById(taskId).orElseThrow();
    }

    public Optional<DqTask> updateTask(long taskId, TaskUpsertRequest req) {
        String ruleCodesJson = jsonHelper.toJson(req.ruleCodes() == null ? List.of() : req.ruleCodes());
        String sampleMode = (req.sampleMode() == null || req.sampleMode().isBlank()) ? "FULL" : req.sampleMode().trim().toUpperCase();
        String cron = (req.cronExpression() == null || req.cronExpression().isBlank()) ? null : req.cronExpression().trim();
        boolean enabled = req.enabled() == null || req.enabled();

        int updated = metaJdbcTemplate.update(
                """
                UPDATE dq_task
                SET task_name = ?, description = ?, rule_codes_json = ?, sample_mode = ?,
                    sample_value = ?, cron_expression = ?, enabled = ?
                WHERE task_id = ?
                """,
                req.taskName().trim(),
                req.description(),
                ruleCodesJson,
                sampleMode,
                req.sampleValue(),
                cron,
                enabled,
                taskId
        );
        return updated == 0 ? Optional.empty() : findTaskById(taskId);
    }

    public Optional<DqTask> setTaskEnabled(long taskId, boolean enabled) {
        int updated = metaJdbcTemplate.update(
                "UPDATE dq_task SET enabled = ? WHERE task_id = ?",
                enabled, taskId
        );
        return updated == 0 ? Optional.empty() : findTaskById(taskId);
    }

    public boolean deleteTask(long taskId) {
        return metaJdbcTemplate.update("DELETE FROM dq_task WHERE task_id = ?", taskId) > 0;
    }

    // ==================== dq_task_run / results / samples ====================

    public void insertTaskRun(DqTaskRun run) {
        String dimensionScoresJson = jsonHelper.toJson(
                run.dimensionScores() == null ? Map.of() : run.dimensionScores()
        );
        metaJdbcTemplate.update(
                """
                INSERT INTO dq_task_run (
                    run_id, task_id, batch_id, trigger_type, sample_mode, sample_value,
                    total_records, sampled_records, status, total_rules, passed_rules, failed_rules,
                    quality_score, dimension_scores_json, started_at, finished_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                run.runId(),
                run.taskId(),
                run.batchId(),
                run.triggerType(),
                run.sampleMode(),
                run.sampleValue(),
                run.totalRecords(),
                run.sampledRecords(),
                run.status(),
                run.totalRules(),
                run.passedRules(),
                run.failedRules(),
                run.qualityScore(),
                dimensionScoresJson,
                toTimestamp(run.startedAt()),
                toTimestamp(run.finishedAt())
        );
    }

    public void insertRuleResult(
            String runId,
            String ruleCode,
            String ruleType,
            boolean passed,
            int checkedCount,
            int failedCount,
            BigDecimal metricValue,
            String summary
    ) {
        metaJdbcTemplate.update(
                """
                INSERT INTO dq_rule_result (
                    run_id, rule_code, rule_type, passed, checked_count, failed_count, metric_value, summary
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                runId, ruleCode, ruleType, passed, checkedCount, failedCount, metricValue, truncate(summary, 500)
        );
    }

    public void insertAnomalySample(
            String runId,
            String ruleCode,
            String batchId,
            String recordId,
            String layer,
            String fieldName,
            String actualValue,
            String reason
    ) {
        metaJdbcTemplate.update(
                """
                INSERT INTO dq_anomaly_sample (
                    run_id, rule_code, batch_id, record_id, layer, field_name, actual_value, reason
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                runId,
                ruleCode,
                batchId,
                recordId,
                layer,
                fieldName,
                truncate(actualValue, 500),
                truncate(reason, 500)
        );
    }

    public List<DqTaskRun> findRuns(String batchId, Long taskId, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 200));
        if (batchId != null && !batchId.isBlank() && taskId != null) {
            return metaJdbcTemplate.query(
                    "SELECT * FROM dq_task_run WHERE batch_id = ? AND task_id = ? ORDER BY started_at DESC LIMIT ?",
                    runRowMapper(), batchId, taskId, safeLimit
            );
        }
        if (batchId != null && !batchId.isBlank()) {
            return metaJdbcTemplate.query(
                    "SELECT * FROM dq_task_run WHERE batch_id = ? ORDER BY started_at DESC LIMIT ?",
                    runRowMapper(), batchId, safeLimit
            );
        }
        if (taskId != null) {
            return metaJdbcTemplate.query(
                    "SELECT * FROM dq_task_run WHERE task_id = ? ORDER BY started_at DESC LIMIT ?",
                    runRowMapper(), taskId, safeLimit
            );
        }
        return metaJdbcTemplate.query(
                "SELECT * FROM dq_task_run ORDER BY started_at DESC LIMIT ?",
                runRowMapper(), safeLimit
        );
    }

    public Optional<DqTaskRun> findRunById(String runId) {
        List<DqTaskRun> rows = metaJdbcTemplate.query(
                "SELECT * FROM dq_task_run WHERE run_id = ?",
                runRowMapper(),
                runId
        );
        return rows.stream().findFirst();
    }

    public List<DqRuleResult> findRuleResultsByRunId(String runId) {
        return metaJdbcTemplate.query(
                "SELECT * FROM dq_rule_result WHERE run_id = ? ORDER BY result_id ASC",
                (rs, rowNum) -> new DqRuleResult(
                        rs.getLong("result_id"),
                        rs.getString("run_id"),
                        rs.getString("rule_code"),
                        rs.getString("rule_type"),
                        rs.getBoolean("passed"),
                        rs.getInt("checked_count"),
                        rs.getInt("failed_count"),
                        rs.getBigDecimal("metric_value"),
                        rs.getString("summary")
                ),
                runId
        );
    }

    public List<DqAnomalySample> findAnomalySamplesByRunId(String runId) {
        return metaJdbcTemplate.query(
                "SELECT * FROM dq_anomaly_sample WHERE run_id = ? ORDER BY sample_id ASC",
                (rs, rowNum) -> new DqAnomalySample(
                        rs.getLong("sample_id"),
                        rs.getString("run_id"),
                        rs.getString("rule_code"),
                        rs.getString("batch_id"),
                        rs.getString("record_id"),
                        rs.getString("layer"),
                        rs.getString("field_name"),
                        rs.getString("actual_value"),
                        rs.getString("reason")
                ),
                runId
        );
    }

    private RowMapper<DqRule> ruleRowMapper() {
        return (rs, rowNum) -> new DqRule(
                rs.getLong("rule_id"),
                rs.getString("rule_code"),
                rs.getString("rule_name"),
                rs.getString("rule_type"),
                rs.getString("target_layer"),
                rs.getString("dimension"),
                rs.getBigDecimal("weight"),
                jsonHelper.readMap(rs.getString("params_json")),
                rs.getString("severity"),
                rs.getBoolean("enabled"),
                rs.getString("description"),
                toLocalDateTime(rs.getTimestamp("created_at")),
                toLocalDateTime(rs.getTimestamp("updated_at"))
        );
    }

    private RowMapper<DqTask> taskRowMapper() {
        return (rs, rowNum) -> new DqTask(
                rs.getLong("task_id"),
                rs.getString("task_name"),
                rs.getString("description"),
                jsonHelper.readStringList(rs.getString("rule_codes_json")),
                rs.getString("sample_mode"),
                rs.getBigDecimal("sample_value"),
                rs.getString("cron_expression"),
                rs.getBoolean("enabled"),
                toLocalDateTime(rs.getTimestamp("created_at")),
                toLocalDateTime(rs.getTimestamp("updated_at"))
        );
    }

    private RowMapper<DqTaskRun> runRowMapper() {
        return (rs, rowNum) -> {
            long rawTaskId = rs.getLong("task_id");
            Long taskId = rs.wasNull() ? null : rawTaskId;
            return new DqTaskRun(
                    rs.getString("run_id"),
                    taskId,
                    rs.getString("batch_id"),
                    rs.getString("trigger_type"),
                    rs.getString("sample_mode"),
                    rs.getBigDecimal("sample_value"),
                    rs.getInt("total_records"),
                    rs.getInt("sampled_records"),
                    rs.getString("status"),
                    rs.getInt("total_rules"),
                    rs.getInt("passed_rules"),
                    rs.getInt("failed_rules"),
                    rs.getBigDecimal("quality_score"),
                    jsonHelper.readDecimalMap(rs.getString("dimension_scores_json")),
                    toLocalDateTime(rs.getTimestamp("started_at")),
                    toLocalDateTime(rs.getTimestamp("finished_at"))
            );
        };
    }

    private static LocalDateTime toLocalDateTime(Timestamp ts) {
        return ts == null ? null : ts.toLocalDateTime();
    }

    private static Timestamp toTimestamp(LocalDateTime dt) {
        return dt == null ? null : Timestamp.valueOf(dt);
    }

    private static String truncate(String s, int maxLen) {
        if (s == null) {
            return null;
        }
        return s.length() <= maxLen ? s : s.substring(0, maxLen);
    }
}

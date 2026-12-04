package com.liyuanqing.dq.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

public final class DqModels {

    private DqModels() {
    }

    public record DqRule(
            long ruleId,
            String ruleCode,
            String ruleName,
            String ruleType,
            String targetLayer,
            String dimension,
            BigDecimal weight,
            Map<String, Object> params,
            String severity,
            boolean enabled,
            String description,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }

    public record RuleUpsertRequest(
            String ruleCode,
            String ruleName,
            String ruleType,
            String targetLayer,
            String dimension,
            BigDecimal weight,
            Map<String, Object> params,
            String severity,
            Boolean enabled,
            String description
    ) {
    }

    public record EnabledToggleRequest(boolean enabled) {
    }

    public record DqTask(
            long taskId,
            String taskName,
            String description,
            List<String> ruleCodes,
            String sampleMode,
            BigDecimal sampleValue,
            String cronExpression,
            boolean enabled,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }

    public record TaskUpsertRequest(
            String taskName,
            String description,
            List<String> ruleCodes,
            String sampleMode,
            BigDecimal sampleValue,
            String cronExpression,
            Boolean enabled
    ) {
    }

    public record ManualTaskRunRequest(String batchId) {
    }

    public record AdhocRunRequest(
            String batchId,
            List<String> ruleCodes,
            String sampleMode,
            BigDecimal sampleValue
    ) {
    }

    public record DqTaskRun(
            String runId,
            Long taskId,
            String batchId,
            String triggerType,
            String sampleMode,
            BigDecimal sampleValue,
            int totalRecords,
            int sampledRecords,
            String status,
            int totalRules,
            int passedRules,
            int failedRules,
            BigDecimal qualityScore,
            Map<String, BigDecimal> dimensionScores,
            LocalDateTime startedAt,
            LocalDateTime finishedAt
    ) {
    }

    public record DqRuleResult(
            long resultId,
            String runId,
            String ruleCode,
            String ruleType,
            boolean passed,
            int checkedCount,
            int failedCount,
            BigDecimal metricValue,
            String summary
    ) {
    }

    public record DqAnomalySample(
            long sampleId,
            String runId,
            String ruleCode,
            String batchId,
            String recordId,
            String layer,
            String fieldName,
            String actualValue,
            String reason
    ) {
    }

    public record RunReportResponse(
            DqTaskRun run,
            List<DqRuleResult> ruleResults,
            List<DqAnomalySample> anomalySamples
    ) {
    }
}

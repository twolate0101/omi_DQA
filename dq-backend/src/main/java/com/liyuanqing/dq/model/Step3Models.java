package com.liyuanqing.dq.model;

import com.liyuanqing.dq.model.DqModels.DqAnomalySample;
import com.liyuanqing.dq.model.DqModels.DqRuleResult;
import com.liyuanqing.dq.model.DqModels.DqTaskRun;
import com.liyuanqing.dq.model.TraceModels.CollectLogView;
import com.liyuanqing.dq.model.TraceModels.DiffSummary;
import com.liyuanqing.dq.model.TraceModels.ObservationView;
import com.liyuanqing.dq.model.TraceModels.RawRecordView;
import com.liyuanqing.dq.model.TraceModels.SyncLogView;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

public final class Step3Models {

    private Step3Models() {
    }

    // ==================== 历史质量案例库 ====================

    public record QualityCase(
            long caseId,
            String caseCode,
            String title,
            List<String> ruleCodes,
            String symptomPattern,
            String rootCauseNode,
            String rootCauseDetail,
            String governanceAdvice,
            String keywords,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }

    public record QualityCaseUpsertRequest(
            String caseCode,
            String title,
            List<String> ruleCodes,
            String symptomPattern,
            String rootCauseNode,
            String rootCauseDetail,
            String governanceAdvice,
            String keywords
    ) {
    }

    public record CaseSearchMatch(
            QualityCase qualityCase,
            int matchScore,
            List<String> matchedReasons
    ) {
    }

    // ==================== 问题溯源记录 ====================

    public record TraceRecord(
            String traceId,
            String runId,
            String batchId,
            String recordId,
            String anomalySummary,
            String rootCauseNode,
            String conclusion,
            List<String> evidenceRefs,
            List<String> matchedCaseCodes,
            String governanceAdvice,
            String createdBy,
            LocalDateTime createdAt
    ) {
    }

    public record TraceRecordCreateRequest(
            String runId,
            String batchId,
            String recordId,
            String anomalySummary,
            String rootCauseNode,
            String conclusion,
            List<String> evidenceRefs,
            List<String> matchedCaseCodes,
            String governanceAdvice,
            String createdBy
    ) {
    }

    // ==================== 数据源配置管理 ====================

    public record DatasourceConfig(
            long dsId,
            String dsCode,
            String dsName,
            String dsRole,
            String dsType,
            String endpoint,
            Map<String, Object> config,
            boolean enabled,
            String description,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }

    public record DatasourceUpsertRequest(
            String dsCode,
            String dsName,
            String dsRole,
            String dsType,
            String endpoint,
            Map<String, Object> config,
            Boolean enabled,
            String description
    ) {
    }

    public record DatasourcePingResponse(
            String dsCode,
            String dsType,
            String dsRole,
            boolean reachable,
            String status,
            String message
    ) {
    }

    // ==================== 实时检测入口（预留 MQ 消费位） ====================

    public record RealtimeCheckRequest(
            String batchId,
            String recordId,
            String rawLine,
            String stationId,
            LocalDateTime observationTime,
            String satelliteId,
            String signalCode,
            BigDecimal pseudorangeM,
            BigDecimal cn0Dbhz,
            BigDecimal elevationDeg,
            BigDecimal timingErrorNs,
            List<String> ruleCodes
    ) {
    }

    public record RealtimeViolation(
            String ruleCode,
            String severity,
            String fieldName,
            String actualValue,
            String reason
    ) {
    }

    public record RealtimeCheckResponse(
            String recordId,
            String status,
            int checkedRules,
            int failedRules,
            long elapsedMs,
            List<RealtimeViolation> violations
    ) {
    }

    // ==================== Agent 标准化 REST 工具集响应 ====================

    public record ToolRunCheckRequest(
            String batchId,
            List<String> ruleCodes,
            String sampleMode,
            BigDecimal sampleValue
    ) {
    }

    public record ToolRunCheckResponse(
            DqTaskRun run,
            List<DqRuleResult> failedRules,
            int totalAnomalies
    ) {
    }

    public record ToolAnomaliesResponse(
            DqTaskRun run,
            List<DqRuleResult> failedRules,
            int totalSamples,
            int returnedSamples,
            boolean truncated,
            List<DqAnomalySample> samples
    ) {
    }

    public record ToolCollectLogsResponse(
            String batchId,
            String recordIdFilter,
            String statusFilter,
            int totalCount,
            int returnedCount,
            boolean truncated,
            Map<String, Integer> statusCounts,
            boolean hasFailureOrTimeout,
            List<CollectLogView> logs
    ) {
    }

    public record ToolSyncLogsResponse(
            String batchId,
            String recordIdFilter,
            String statusFilter,
            int totalCount,
            int returnedCount,
            boolean truncated,
            Map<String, Integer> statusCounts,
            boolean hasFailureOrFiltered,
            List<SyncLogView> logs
    ) {
    }

    public record SnapshotDiffItem(
            String recordId,
            String diffType,
            List<String> changedFields,
            ObservationView sourceRecord,
            ObservationView targetRecord
    ) {
    }

    public record ToolSnapshotDiffResponse(
            String batchId,
            String recordIdFilter,
            boolean hasRaw,
            boolean hasSource,
            boolean hasTarget,
            int sourceCount,
            int targetCount,
            int missingInTargetCount,
            int extraInTargetCount,
            int fieldMismatchCount,
            boolean truncated,
            RawRecordView singleRawRecord,
            DiffSummary singleDiffSummary,
            List<SnapshotDiffItem> diffs
    ) {
    }
}

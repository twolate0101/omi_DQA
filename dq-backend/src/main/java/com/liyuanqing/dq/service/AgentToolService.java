package com.liyuanqing.dq.service;

import com.liyuanqing.dq.adapter.ObservationDataAdapter;
import com.liyuanqing.dq.engine.ObservationFieldAccessor;
import com.liyuanqing.dq.model.DqModels.AdhocRunRequest;
import com.liyuanqing.dq.model.DqModels.DqAnomalySample;
import com.liyuanqing.dq.model.DqModels.DqRuleResult;
import com.liyuanqing.dq.model.DqModels.RunReportResponse;
import com.liyuanqing.dq.model.Step3Models.CaseSearchMatch;
import com.liyuanqing.dq.model.Step3Models.SnapshotDiffItem;
import com.liyuanqing.dq.model.Step3Models.ToolAnomaliesResponse;
import com.liyuanqing.dq.model.Step3Models.ToolCollectLogsResponse;
import com.liyuanqing.dq.model.Step3Models.ToolRunCheckRequest;
import com.liyuanqing.dq.model.Step3Models.ToolRunCheckResponse;
import com.liyuanqing.dq.model.Step3Models.ToolSnapshotDiffResponse;
import com.liyuanqing.dq.model.Step3Models.ToolSyncLogsResponse;
import com.liyuanqing.dq.model.TraceModels.CollectLogView;
import com.liyuanqing.dq.model.TraceModels.DiffSummary;
import com.liyuanqing.dq.model.TraceModels.ObservationView;
import com.liyuanqing.dq.model.TraceModels.RawRecordView;
import com.liyuanqing.dq.model.TraceModels.SyncLogView;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class AgentToolService {

    private static final int MAX_TOOL_LIMIT = 100;
    private static final List<String> COMPARE_FIELDS = List.of(
            "station_id", "observation_time", "satellite_id", "signal_code",
            "pseudorange_m", "cn0_dbhz", "elevation_deg", "timing_error_ns"
    );

    private final DqExecutionService executionService;
    private final ObservationDataAdapter adapter;
    private final CaseLibraryService caseLibraryService;

    public AgentToolService(
            DqExecutionService executionService,
            ObservationDataAdapter adapter,
            CaseLibraryService caseLibraryService
    ) {
        this.executionService = executionService;
        this.adapter = adapter;
        this.caseLibraryService = caseLibraryService;
    }

    public ToolRunCheckResponse runQualityCheck(ToolRunCheckRequest req) {
        RunReportResponse report = executionService.runAdhoc(
                new AdhocRunRequest(req.batchId(), req.ruleCodes(), req.sampleMode(), req.sampleValue())
        );
        List<DqRuleResult> failedRules = report.ruleResults().stream()
                .filter(r -> !r.passed())
                .toList();
        return new ToolRunCheckResponse(report.run(), failedRules, report.anomalySamples().size());
    }

    public ToolAnomaliesResponse getRunAnomalies(String runId, String ruleCode, int limit) {
        int safeLimit = clampLimit(limit);
        RunReportResponse report = executionService.getRunReport(runId);

        List<DqRuleResult> failedRules = report.ruleResults().stream()
                .filter(r -> !r.passed())
                .filter(r -> ruleCode == null || ruleCode.isBlank() || r.ruleCode().equalsIgnoreCase(ruleCode.trim()))
                .toList();

        List<DqAnomalySample> filteredSamples = report.anomalySamples().stream()
                .filter(s -> ruleCode == null || ruleCode.isBlank() || s.ruleCode().equalsIgnoreCase(ruleCode.trim()))
                .toList();

        int total = filteredSamples.size();
        boolean truncated = total > safeLimit;
        List<DqAnomalySample> limited = truncated ? filteredSamples.subList(0, safeLimit) : filteredSamples;

        return new ToolAnomaliesResponse(
                report.run(),
                failedRules,
                total,
                limited.size(),
                truncated,
                limited
        );
    }

    public ToolCollectLogsResponse getCollectLogs(String batchId, String recordId, String status, int limit) {
        int safeLimit = clampLimit(limit);
        List<CollectLogView> rawLogs = (recordId != null && !recordId.isBlank())
                ? adapter.findCollectLogs(batchId, recordId.trim())
                : adapter.findCollectLogsByBatch(batchId);

        Map<String, Integer> statusCounts = new LinkedHashMap<>();
        boolean hasFailureOrTimeout = false;
        for (CollectLogView log : rawLogs) {
            String st = log.status() == null ? "UNKNOWN" : log.status().toUpperCase();
            statusCounts.merge(st, 1, Integer::sum);
            if ("FAILED".equals(st) || "TIMEOUT".equals(st)) {
                hasFailureOrTimeout = true;
            }
        }

        List<CollectLogView> filtered = rawLogs.stream()
                .filter(l -> status == null || status.isBlank() || status.trim().equalsIgnoreCase(l.status()))
                .toList();

        int total = filtered.size();
        boolean truncated = total > safeLimit;
        List<CollectLogView> limited = truncated ? filtered.subList(0, safeLimit) : filtered;

        return new ToolCollectLogsResponse(
                batchId,
                emptyToNull(recordId),
                emptyToNull(status),
                total,
                limited.size(),
                truncated,
                statusCounts,
                hasFailureOrTimeout,
                limited
        );
    }

    public ToolSyncLogsResponse getSyncLogs(String batchId, String recordId, String status, int limit) {
        int safeLimit = clampLimit(limit);
        List<SyncLogView> rawLogs = (recordId != null && !recordId.isBlank())
                ? adapter.findSyncLogs(batchId, recordId.trim())
                : adapter.findSyncLogsByBatch(batchId);

        Map<String, Integer> statusCounts = new LinkedHashMap<>();
        boolean hasFailureOrFiltered = false;
        for (SyncLogView log : rawLogs) {
            String st = log.status() == null ? "UNKNOWN" : log.status().toUpperCase();
            statusCounts.merge(st, 1, Integer::sum);
            if ("FAILED".equals(st) || "FILTERED".equals(st) || "TRANSFORMED".equals(st)) {
                hasFailureOrFiltered = true;
            }
        }

        List<SyncLogView> filtered = rawLogs.stream()
                .filter(l -> status == null || status.isBlank() || status.trim().equalsIgnoreCase(l.status()))
                .toList();

        int total = filtered.size();
        boolean truncated = total > safeLimit;
        List<SyncLogView> limited = truncated ? filtered.subList(0, safeLimit) : filtered;

        return new ToolSyncLogsResponse(
                batchId,
                emptyToNull(recordId),
                emptyToNull(status),
                total,
                limited.size(),
                truncated,
                statusCounts,
                hasFailureOrFiltered,
                limited
        );
    }

    public ToolSnapshotDiffResponse getSnapshotDiff(String batchId, String recordId, int limit) {
        int safeLimit = clampLimit(limit);
        if (recordId != null && !recordId.isBlank()) {
            return singleRecordSnapshotDiff(batchId, recordId.trim());
        }
        return batchSnapshotDiff(batchId, safeLimit);
    }

    public List<CaseSearchMatch> searchCases(String ruleCode, String keyword, int limit) {
        return caseLibraryService.search(ruleCode, keyword, limit);
    }

    private ToolSnapshotDiffResponse singleRecordSnapshotDiff(String batchId, String recordId) {
        RawRecordView raw = adapter.findRawRecord(batchId, recordId).orElse(null);
        ObservationView src = adapter.findSourceRecord(batchId, recordId).orElse(null);
        ObservationView tgt = adapter.findTargetRecord(batchId, recordId).orElse(null);

        List<String> changedFields = (src != null && tgt != null) ? diffFields(src, tgt) : List.of();
        DiffSummary summary = new DiffSummary(raw != null, src != null, tgt != null, changedFields);

        List<SnapshotDiffItem> diffs = new ArrayList<>();
        int missing = 0;
        int extra = 0;
        int mismatch = 0;

        if (src != null && tgt == null) {
            missing = 1;
            diffs.add(new SnapshotDiffItem(recordId, "MISSING_IN_TARGET", List.of(), src, null));
        } else if (src == null && tgt != null) {
            extra = 1;
            diffs.add(new SnapshotDiffItem(recordId, "EXTRA_IN_TARGET", List.of(), null, tgt));
        } else if (src != null && !changedFields.isEmpty()) {
            mismatch = 1;
            diffs.add(new SnapshotDiffItem(recordId, "FIELD_MISMATCH", changedFields, src, tgt));
        }

        return new ToolSnapshotDiffResponse(
                batchId,
                recordId,
                raw != null,
                src != null,
                tgt != null,
                src != null ? 1 : 0,
                tgt != null ? 1 : 0,
                missing,
                extra,
                mismatch,
                false,
                raw,
                summary,
                diffs
        );
    }

    private ToolSnapshotDiffResponse batchSnapshotDiff(String batchId, int safeLimit) {
        List<RawRecordView> raws = adapter.findRawRecordsByBatch(batchId);
        List<ObservationView> sources = adapter.findSourceRecordsByBatch(batchId);
        List<ObservationView> targets = adapter.findTargetRecordsByBatch(batchId);

        Map<String, ObservationView> srcMap = new LinkedHashMap<>();
        sources.forEach(s -> srcMap.put(s.recordId(), s));
        Map<String, ObservationView> tgtMap = new LinkedHashMap<>();
        targets.forEach(t -> tgtMap.put(t.recordId(), t));

        List<SnapshotDiffItem> allDiffs = new ArrayList<>();
        int missing = 0;
        int extra = 0;
        int mismatch = 0;

        for (Map.Entry<String, ObservationView> entry : srcMap.entrySet()) {
            String rid = entry.getKey();
            ObservationView src = entry.getValue();
            ObservationView tgt = tgtMap.get(rid);
            if (tgt == null) {
                missing++;
                allDiffs.add(new SnapshotDiffItem(rid, "MISSING_IN_TARGET", List.of(), src, null));
            } else {
                List<String> changed = diffFields(src, tgt);
                if (!changed.isEmpty()) {
                    mismatch++;
                    allDiffs.add(new SnapshotDiffItem(rid, "FIELD_MISMATCH", changed, src, tgt));
                }
            }
        }
        for (Map.Entry<String, ObservationView> entry : tgtMap.entrySet()) {
            if (!srcMap.containsKey(entry.getKey())) {
                extra++;
                allDiffs.add(new SnapshotDiffItem(entry.getKey(), "EXTRA_IN_TARGET", List.of(), null, entry.getValue()));
            }
        }

        boolean truncated = allDiffs.size() > safeLimit;
        List<SnapshotDiffItem> limited = truncated ? allDiffs.subList(0, safeLimit) : allDiffs;

        return new ToolSnapshotDiffResponse(
                batchId,
                null,
                !raws.isEmpty(),
                !sources.isEmpty(),
                !targets.isEmpty(),
                sources.size(),
                targets.size(),
                missing,
                extra,
                mismatch,
                truncated,
                null,
                null,
                limited
        );
    }

    private List<String> diffFields(ObservationView src, ObservationView tgt) {
        List<String> changed = new ArrayList<>();
        for (String field : COMPARE_FIELDS) {
            if (!ObservationFieldAccessor.fieldEquals(src, tgt, field)) {
                changed.add(field);
            }
        }
        return changed;
    }

    private int clampLimit(int limit) {
        if (limit <= 0) {
            return 20;
        }
        return Math.min(limit, MAX_TOOL_LIMIT);
    }

    private String emptyToNull(String s) {
        return (s == null || s.isBlank()) ? null : s.trim();
    }
}

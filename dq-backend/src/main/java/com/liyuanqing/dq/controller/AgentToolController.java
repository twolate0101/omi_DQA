package com.liyuanqing.dq.controller;

import com.liyuanqing.dq.model.Step3Models.CaseSearchMatch;
import com.liyuanqing.dq.model.Step3Models.ToolAnomaliesResponse;
import com.liyuanqing.dq.model.Step3Models.ToolCollectLogsResponse;
import com.liyuanqing.dq.model.Step3Models.ToolRunCheckRequest;
import com.liyuanqing.dq.model.Step3Models.ToolRunCheckResponse;
import com.liyuanqing.dq.model.Step3Models.ToolSnapshotDiffResponse;
import com.liyuanqing.dq.model.Step3Models.ToolSyncLogsResponse;
import com.liyuanqing.dq.service.AgentToolService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/api/tools")
public class AgentToolController {

    private final AgentToolService toolService;

    public AgentToolController(AgentToolService toolService) {
        this.toolService = toolService;
    }

    @PostMapping("/run-quality-check")
    public ToolRunCheckResponse runQualityCheck(@RequestBody ToolRunCheckRequest request) {
        if (request == null || request.batchId() == null || request.batchId().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "batchId is required");
        }
        return toolService.runQualityCheck(request);
    }

    @GetMapping("/runs/{runId}/anomalies")
    public ToolAnomaliesResponse getRunAnomalies(
            @PathVariable String runId,
            @RequestParam(required = false) String ruleCode,
            @RequestParam(defaultValue = "20") int limit
    ) {
        return toolService.getRunAnomalies(runId, ruleCode, limit);
    }

    @GetMapping("/batches/{batchId}/collect-logs")
    public ToolCollectLogsResponse getCollectLogs(
            @PathVariable String batchId,
            @RequestParam(required = false) String recordId,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "20") int limit
    ) {
        return toolService.getCollectLogs(batchId, recordId, status, limit);
    }

    @GetMapping("/batches/{batchId}/sync-logs")
    public ToolSyncLogsResponse getSyncLogs(
            @PathVariable String batchId,
            @RequestParam(required = false) String recordId,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "20") int limit
    ) {
        return toolService.getSyncLogs(batchId, recordId, status, limit);
    }

    @GetMapping("/batches/{batchId}/snapshot-diff")
    public ToolSnapshotDiffResponse getSnapshotDiff(
            @PathVariable String batchId,
            @RequestParam(required = false) String recordId,
            @RequestParam(defaultValue = "20") int limit
    ) {
        return toolService.getSnapshotDiff(batchId, recordId, limit);
    }

    @GetMapping("/cases/search")
    public List<CaseSearchMatch> searchCases(
            @RequestParam(required = false) String ruleCode,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "5") int limit
    ) {
        return toolService.searchCases(ruleCode, keyword, limit);
    }
}

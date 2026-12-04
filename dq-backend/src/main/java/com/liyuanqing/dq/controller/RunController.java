package com.liyuanqing.dq.controller;

import com.liyuanqing.dq.model.DqModels.AdhocRunRequest;
import com.liyuanqing.dq.model.DqModels.DqTaskRun;
import com.liyuanqing.dq.model.DqModels.RunReportResponse;
import com.liyuanqing.dq.repository.DqMetaRepository;
import com.liyuanqing.dq.service.DqExecutionService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/dq/runs")
public class RunController {

    private final DqExecutionService executionService;
    private final DqMetaRepository metaRepository;

    public RunController(DqExecutionService executionService, DqMetaRepository metaRepository) {
        this.executionService = executionService;
        this.metaRepository = metaRepository;
    }

    @PostMapping
    public RunReportResponse runAdhoc(@RequestBody AdhocRunRequest request) {
        return executionService.runAdhoc(request);
    }

    @GetMapping
    public List<DqTaskRun> listRuns(
            @RequestParam(required = false) String batchId,
            @RequestParam(required = false) Long taskId,
            @RequestParam(defaultValue = "20") int limit
    ) {
        return metaRepository.findRuns(batchId, taskId, limit);
    }

    @GetMapping("/{runId}")
    public RunReportResponse getRunReport(@PathVariable String runId) {
        return executionService.getRunReport(runId);
    }
}

package com.liyuanqing.dq.controller;

import com.liyuanqing.dq.model.TraceModels.RecordTraceResponse;
import com.liyuanqing.dq.service.TraceService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/trace")
public class TraceController {

    private final TraceService traceService;

    public TraceController(TraceService traceService) {
        this.traceService = traceService;
    }

    @GetMapping("/batches/{batchId}/records/{recordId}")
    public RecordTraceResponse traceRecord(
            @PathVariable String batchId,
            @PathVariable String recordId
    ) {
        return traceService.traceRecord(batchId, recordId);
    }
}

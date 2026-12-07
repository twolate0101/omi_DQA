package com.liyuanqing.dq.controller;

import com.liyuanqing.dq.model.Step3Models.TraceRecord;
import com.liyuanqing.dq.model.Step3Models.TraceRecordCreateRequest;
import com.liyuanqing.dq.repository.CaseAndTraceRepository;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Set;

@RestController
@RequestMapping("/api/dq/traces")
public class TraceRecordController {

    private static final int MAX_ID_LENGTH = 36;
    private static final int MAX_CREATED_BY_LENGTH = 32;
    private static final Set<String> ALLOWED_ROOT_CAUSE_NODES = Set.of(
            "SOURCE", "COLLECT", "SYNC", "NORMAL_FLUCTUATION", "UNKNOWN"
    );

    private final CaseAndTraceRepository repository;

    public TraceRecordController(CaseAndTraceRepository repository) {
        this.repository = repository;
    }

    @GetMapping
    public List<TraceRecord> listTraces(
            @RequestParam(required = false) String batchId,
            @RequestParam(required = false) String runId,
            @RequestParam(defaultValue = "20") int limit
    ) {
        return repository.findTraces(batchId, runId, limit);
    }

    @GetMapping("/{traceId}")
    public TraceRecord getTrace(@PathVariable String traceId) {
        return repository.findTraceById(traceId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Trace record not found: " + traceId));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public TraceRecord createTrace(@RequestBody TraceRecordCreateRequest req) {
        if (req == null || req.batchId() == null || req.batchId().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "batchId is required");
        }
        validateMaxLength("batchId", req.batchId(), MAX_ID_LENGTH);
        validateMaxLength("runId", req.runId(), MAX_ID_LENGTH);
        validateMaxLength("recordId", req.recordId(), MAX_ID_LENGTH);
        validateMaxLength("createdBy", req.createdBy(), MAX_CREATED_BY_LENGTH);

        if (req.anomalySummary() == null || req.anomalySummary().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "anomalySummary is required");
        }
        if (req.rootCauseNode() == null
                || !ALLOWED_ROOT_CAUSE_NODES.contains(req.rootCauseNode().trim().toUpperCase())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Invalid rootCauseNode: '" + req.rootCauseNode()
                            + "'. Allowed: " + ALLOWED_ROOT_CAUSE_NODES);
        }
        if (req.conclusion() == null || req.conclusion().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "conclusion is required");
        }
        return repository.createTraceRecord(req);
    }

    private void validateMaxLength(String field, String value, int maxLen) {
        if (value != null && !value.isBlank() && value.trim().length() > maxLen) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    field + " length exceeds maximum " + maxLen + " characters (got " + value.trim().length() + ")");
        }
    }

    @DeleteMapping("/{traceId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteTrace(@PathVariable String traceId) {
        if (!repository.deleteTrace(traceId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Trace record not found: " + traceId);
        }
    }
}

package com.liyuanqing.dq.controller;

import com.liyuanqing.dq.model.Step3Models.CaseSearchMatch;
import com.liyuanqing.dq.model.Step3Models.QualityCase;
import com.liyuanqing.dq.model.Step3Models.QualityCaseUpsertRequest;
import com.liyuanqing.dq.repository.CaseAndTraceRepository;
import com.liyuanqing.dq.service.CaseLibraryService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Set;

@RestController
@RequestMapping("/api/dq/cases")
public class CaseController {

    private static final Set<String> ALLOWED_ROOT_CAUSE_NODES = Set.of(
            "SOURCE", "COLLECT", "SYNC", "NORMAL_FLUCTUATION", "UNKNOWN"
    );

    private final CaseAndTraceRepository repository;
    private final CaseLibraryService caseLibraryService;

    public CaseController(CaseAndTraceRepository repository, CaseLibraryService caseLibraryService) {
        this.repository = repository;
        this.caseLibraryService = caseLibraryService;
    }

    @GetMapping
    public List<QualityCase> listCases() {
        return repository.findAllCases();
    }

    @GetMapping("/search")
    public List<CaseSearchMatch> searchCases(
            @RequestParam(required = false) String ruleCode,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "5") int limit
    ) {
        return caseLibraryService.search(ruleCode, keyword, limit);
    }

    @GetMapping("/{caseCode}")
    public QualityCase getCase(@PathVariable String caseCode) {
        return repository.findCaseByCode(caseCode)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Case not found: " + caseCode));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public QualityCase createCase(@RequestBody QualityCaseUpsertRequest req) {
        validate(req, true);
        if (repository.findCaseByCode(req.caseCode().trim()).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Case code already exists: " + req.caseCode());
        }
        return repository.createCase(req);
    }

    @PutMapping("/{caseCode}")
    public QualityCase updateCase(@PathVariable String caseCode, @RequestBody QualityCaseUpsertRequest req) {
        validate(req, false);
        return repository.updateCase(caseCode, req)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Case not found: " + caseCode));
    }

    @DeleteMapping("/{caseCode}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteCase(@PathVariable String caseCode) {
        if (!repository.deleteCase(caseCode)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Case not found: " + caseCode);
        }
    }

    private void validate(QualityCaseUpsertRequest req, boolean requireCode) {
        if (req == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Request body is required");
        }
        if (requireCode && (req.caseCode() == null || req.caseCode().isBlank())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "caseCode is required");
        }
        if (req.title() == null || req.title().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "title is required");
        }
        if (req.symptomPattern() == null || req.symptomPattern().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "symptomPattern is required");
        }
        if (req.rootCauseNode() == null
                || !ALLOWED_ROOT_CAUSE_NODES.contains(req.rootCauseNode().trim().toUpperCase())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Invalid rootCauseNode: '" + req.rootCauseNode()
                            + "'. Allowed: " + ALLOWED_ROOT_CAUSE_NODES);
        }
        if (req.rootCauseDetail() == null || req.rootCauseDetail().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "rootCauseDetail is required");
        }
        if (req.governanceAdvice() == null || req.governanceAdvice().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "governanceAdvice is required");
        }
    }
}

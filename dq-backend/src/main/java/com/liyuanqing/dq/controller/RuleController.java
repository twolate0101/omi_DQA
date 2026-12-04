package com.liyuanqing.dq.controller;

import com.liyuanqing.dq.model.DqModels.DqRule;
import com.liyuanqing.dq.model.DqModels.EnabledToggleRequest;
import com.liyuanqing.dq.model.DqModels.RuleUpsertRequest;
import com.liyuanqing.dq.repository.DqMetaRepository;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/api/dq/rules")
public class RuleController {

    private final DqMetaRepository metaRepository;

    public RuleController(DqMetaRepository metaRepository) {
        this.metaRepository = metaRepository;
    }

    @GetMapping
    public List<DqRule> listRules() {
        return metaRepository.findAllRules();
    }

    @GetMapping("/{ruleCode}")
    public DqRule getRule(@PathVariable String ruleCode) {
        return metaRepository.findRuleByCode(ruleCode)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Rule not found: " + ruleCode));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public DqRule createRule(@RequestBody RuleUpsertRequest request) {
        validateRequest(request, true);
        if (metaRepository.findRuleByCode(request.ruleCode().trim()).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Rule code already exists: " + request.ruleCode());
        }
        return metaRepository.createRule(request);
    }

    @PutMapping("/{ruleCode}")
    public DqRule updateRule(@PathVariable String ruleCode, @RequestBody RuleUpsertRequest request) {
        validateRequest(request, false);
        return metaRepository.updateRule(ruleCode, request)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Rule not found: " + ruleCode));
    }

    @PatchMapping("/{ruleCode}/enabled")
    public DqRule toggleEnabled(@PathVariable String ruleCode, @RequestBody EnabledToggleRequest request) {
        return metaRepository.setRuleEnabled(ruleCode, request.enabled())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Rule not found: " + ruleCode));
    }

    @DeleteMapping("/{ruleCode}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteRule(@PathVariable String ruleCode) {
        if (!metaRepository.deleteRule(ruleCode)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Rule not found: " + ruleCode);
        }
    }

    private void validateRequest(RuleUpsertRequest req, boolean requireCode) {
        if (req == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Request body is required");
        }
        if (requireCode && (req.ruleCode() == null || req.ruleCode().isBlank())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "ruleCode is required");
        }
        if (req.ruleName() == null || req.ruleName().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "ruleName is required");
        }
        if (req.ruleType() == null || req.ruleType().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "ruleType is required");
        }
        if (req.targetLayer() == null || req.targetLayer().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "targetLayer is required");
        }
    }
}

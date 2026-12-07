package com.liyuanqing.dq.service;

import com.liyuanqing.dq.adapter.ObservationDataAdapter;
import com.liyuanqing.dq.engine.RuleEvaluator;
import com.liyuanqing.dq.engine.RuleEvaluator.AnomalyDraft;
import com.liyuanqing.dq.engine.RuleEvaluator.BatchEvalContext;
import com.liyuanqing.dq.engine.RuleEvaluator.RuleEvalOutcome;
import com.liyuanqing.dq.model.DqModels.AdhocRunRequest;
import com.liyuanqing.dq.model.DqModels.DqRule;
import com.liyuanqing.dq.model.DqModels.DqTask;
import com.liyuanqing.dq.model.DqModels.DqTaskRun;
import com.liyuanqing.dq.model.DqModels.RunReportResponse;
import com.liyuanqing.dq.model.TraceModels.ObservationView;
import com.liyuanqing.dq.model.TraceModels.RawRecordView;
import com.liyuanqing.dq.repository.DqMetaRepository;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class DqExecutionService {

    private final ObservationDataAdapter adapter;
    private final DqMetaRepository metaRepository;
    private final TransactionTemplate metaTransactionTemplate;
    private final Map<String, RuleEvaluator> evaluatorMap;

    public DqExecutionService(
            ObservationDataAdapter adapter,
            DqMetaRepository metaRepository,
            @Qualifier("metaTransactionTemplate") TransactionTemplate metaTransactionTemplate,
            List<RuleEvaluator> evaluators
    ) {
        this.adapter = adapter;
        this.metaRepository = metaRepository;
        this.metaTransactionTemplate = metaTransactionTemplate;
        this.evaluatorMap = new LinkedHashMap<>();
        for (RuleEvaluator evaluator : evaluators) {
            this.evaluatorMap.put(evaluator.supportedType().toUpperCase(), evaluator);
        }
    }

    public RunReportResponse runTask(long taskId, String batchId, String triggerType) {
        DqTask task = metaRepository.findTaskById(taskId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found: " + taskId));
        return execute(task.taskId(), batchId, triggerType, task.ruleCodes(), task.sampleMode(), task.sampleValue());
    }

    public RunReportResponse runAdhoc(AdhocRunRequest req) {
        if (req == null || req.batchId() == null || req.batchId().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "batchId is required");
        }
        String sampleMode = (req.sampleMode() == null || req.sampleMode().isBlank())
                ? "FULL"
                : req.sampleMode().trim().toUpperCase();
        return execute(null, req.batchId().trim(), "MANUAL", req.ruleCodes(), sampleMode, req.sampleValue());
    }

    public RunReportResponse getRunReport(String runId) {
        DqTaskRun run = metaRepository.findRunById(runId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Run not found: " + runId));
        return new RunReportResponse(
                run,
                metaRepository.findRuleResultsByRunId(runId),
                metaRepository.findAnomalySamplesByRunId(runId)
        );
    }

    private RunReportResponse execute(
            Long taskId,
            String batchId,
            String triggerType,
            List<String> requestedRuleCodes,
            String sampleMode,
            BigDecimal sampleValue
    ) {
        if (batchId == null || batchId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "batchId is required");
        }
        String runId = UUID.randomUUID().toString();
        LocalDateTime startedAt = LocalDateTime.now();

        List<DqRule> rules = resolveRules(requestedRuleCodes);

        List<RawRecordView> allRaw = adapter.findRawRecordsByBatch(batchId);
        List<ObservationView> allSource = adapter.findSourceRecordsByBatch(batchId);
        List<ObservationView> allTarget = adapter.findTargetRecordsByBatch(batchId);

        LinkedHashSet<String> allRecordIds = new LinkedHashSet<>();
        allRaw.forEach(r -> allRecordIds.add(r.recordId()));
        allSource.forEach(r -> allRecordIds.add(r.recordId()));
        allTarget.forEach(r -> allRecordIds.add(r.recordId()));

        int totalRecords = allRecordIds.size();
        Set<String> sampledIds = sampleRecordIds(allRecordIds, sampleMode, sampleValue);
        int sampledRecords = sampledIds.size();

        List<RawRecordView> sampledRaw = allRaw.stream()
                .filter(r -> sampledIds.contains(r.recordId()))
                .toList();
        List<ObservationView> sampledSource = allSource.stream()
                .filter(r -> sampledIds.contains(r.recordId()))
                .toList();
        List<ObservationView> sampledTarget = allTarget.stream()
                .filter(r -> sampledIds.contains(r.recordId()))
                .toList();

        BatchEvalContext context = new BatchEvalContext(batchId, sampledRaw, sampledSource, sampledTarget);

        List<EvaluatedRule> evaluatedRules = new ArrayList<>(rules.size());
        int passedRules = 0;
        int failedRules = 0;
        boolean hasErrorFailure = false;
        boolean hasWarnFailure = false;

        Map<String, BigDecimal> dimWeightedSum = new LinkedHashMap<>();
        Map<String, BigDecimal> dimWeightTotal = new LinkedHashMap<>();
        BigDecimal totalWeightedSum = BigDecimal.ZERO;
        BigDecimal totalWeight = BigDecimal.ZERO;

        for (DqRule rule : rules) {
            RuleEvaluator evaluator = evaluatorMap.get(rule.ruleType().toUpperCase());
            RuleEvalOutcome outcome;
            if (evaluator == null) {
                outcome = new RuleEvalOutcome(
                        false, 0, 1, BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP),
                        "Unsupported rule type: " + rule.ruleType(),
                        List.of(new AnomalyDraft(null, rule.targetLayer(), null, rule.ruleType(),
                                "No RuleEvaluator registered for type " + rule.ruleType()))
                );
            } else {
                outcome = evaluator.evaluate(rule, context);
            }

            if (outcome.passed()) {
                passedRules++;
            } else {
                failedRules++;
                if ("ERROR".equalsIgnoreCase(rule.severity())) {
                    hasErrorFailure = true;
                } else {
                    hasWarnFailure = true;
                }
            }

            BigDecimal ruleWeight = (rule.weight() == null || rule.weight().compareTo(BigDecimal.ZERO) <= 0)
                    ? BigDecimal.ONE : rule.weight();
            BigDecimal ruleRate = outcome.metricValue() != null
                    ? outcome.metricValue()
                    : (outcome.passed() ? BigDecimal.ONE : BigDecimal.ZERO);
            BigDecimal ruleScore = ruleRate.multiply(BigDecimal.valueOf(100));
            String dim = (rule.dimension() == null || rule.dimension().isBlank())
                    ? "VALIDITY" : rule.dimension().toUpperCase();

            dimWeightedSum.merge(dim, ruleScore.multiply(ruleWeight), BigDecimal::add);
            dimWeightTotal.merge(dim, ruleWeight, BigDecimal::add);
            totalWeightedSum = totalWeightedSum.add(ruleScore.multiply(ruleWeight));
            totalWeight = totalWeight.add(ruleWeight);

            evaluatedRules.add(new EvaluatedRule(rule, outcome));
        }

        Map<String, BigDecimal> dimensionScores = new LinkedHashMap<>();
        for (Map.Entry<String, BigDecimal> entry : dimWeightedSum.entrySet()) {
            BigDecimal w = dimWeightTotal.get(entry.getKey());
            BigDecimal dimScore = entry.getValue().divide(w, 2, RoundingMode.HALF_UP);
            dimensionScores.put(entry.getKey(), dimScore);
        }

        BigDecimal qualityScore = totalWeight.compareTo(BigDecimal.ZERO) <= 0
                ? new BigDecimal("100.00")
                : totalWeightedSum.divide(totalWeight, 2, RoundingMode.HALF_UP);

        LocalDateTime finishedAt = LocalDateTime.now();
        String finalStatus = hasErrorFailure ? "FAILED" : (hasWarnFailure ? "WARN" : "PASSED");

        DqTaskRun taskRun = new DqTaskRun(
                runId,
                taskId,
                batchId,
                triggerType,
                sampleMode,
                sampleValue,
                totalRecords,
                sampledRecords,
                finalStatus,
                rules.size(),
                passedRules,
                failedRules,
                qualityScore,
                dimensionScores,
                startedAt,
                finishedAt
        );

        metaTransactionTemplate.executeWithoutResult(tx -> {
            metaRepository.insertTaskRun(taskRun);
            for (EvaluatedRule er : evaluatedRules) {
                DqRule rule = er.rule();
                RuleEvalOutcome outcome = er.outcome();
                metaRepository.insertRuleResult(
                        runId,
                        rule.ruleCode(),
                        rule.ruleType(),
                        outcome.passed(),
                        outcome.checkedCount(),
                        outcome.failedCount(),
                        outcome.metricValue(),
                        outcome.summary()
                );
                for (AnomalyDraft anomaly : outcome.anomalies()) {
                    metaRepository.insertAnomalySample(
                            runId,
                            rule.ruleCode(),
                            batchId,
                            anomaly.recordId(),
                            anomaly.layer(),
                            anomaly.fieldName(),
                            anomaly.actualValue(),
                            anomaly.reason()
                    );
                }
            }
        });

        return getRunReport(runId);
    }

    private List<DqRule> resolveRules(List<String> requestedRuleCodes) {
        if (requestedRuleCodes == null || requestedRuleCodes.isEmpty()) {
            return metaRepository.findEnabledRules();
        }
        Set<String> uniqueCodes = new LinkedHashSet<>();
        for (String raw : requestedRuleCodes) {
            if (raw != null && !raw.isBlank()) {
                uniqueCodes.add(raw.trim().toUpperCase(Locale.ROOT));
            }
        }
        Map<String, DqRule> resolved = new LinkedHashMap<>();
        for (String code : uniqueCodes) {
            metaRepository.findRuleByCode(code)
                    .filter(DqRule::enabled)
                    .ifPresent(r -> resolved.putIfAbsent(r.ruleCode().toUpperCase(Locale.ROOT), r));
        }
        return List.copyOf(resolved.values());
    }

    private Set<String> sampleRecordIds(LinkedHashSet<String> allIds, String sampleMode, BigDecimal sampleValue) {
        int total = allIds.size();
        if (total == 0 || sampleMode == null || "FULL".equalsIgnoreCase(sampleMode)) {
            return allIds;
        }
        int targetCount;
        if ("RATIO".equalsIgnoreCase(sampleMode)) {
            double ratio = sampleValue == null ? 1.0 : sampleValue.doubleValue();
            if (ratio <= 0.0) {
                return Set.of();
            }
            if (ratio >= 1.0) {
                return allIds;
            }
            targetCount = Math.max(1, (int) Math.ceil(total * ratio));
        } else if ("COUNT".equalsIgnoreCase(sampleMode)) {
            int count = sampleValue == null ? total : sampleValue.intValue();
            if (count <= 0) {
                return Set.of();
            }
            targetCount = Math.min(total, count);
        } else {
            return allIds;
        }

        LinkedHashSet<String> sampled = new LinkedHashSet<>(targetCount);
        int i = 0;
        for (String id : allIds) {
            if (i++ >= targetCount) {
                break;
            }
            sampled.add(id);
        }
        return sampled;
    }

    private record EvaluatedRule(DqRule rule, RuleEvalOutcome outcome) {
    }
}

package com.liyuanqing.dq.service;

import com.liyuanqing.dq.engine.RuleEvaluator;
import com.liyuanqing.dq.engine.RuleEvaluator.AnomalyDraft;
import com.liyuanqing.dq.engine.RuleEvaluator.BatchEvalContext;
import com.liyuanqing.dq.engine.RuleEvaluator.RuleEvalOutcome;
import com.liyuanqing.dq.model.DqModels.DqRule;
import com.liyuanqing.dq.model.Step3Models.RealtimeCheckRequest;
import com.liyuanqing.dq.model.Step3Models.RealtimeCheckResponse;
import com.liyuanqing.dq.model.Step3Models.RealtimeViolation;
import com.liyuanqing.dq.model.TraceModels.ObservationView;
import com.liyuanqing.dq.model.TraceModels.RawRecordView;
import com.liyuanqing.dq.repository.DqMetaRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * In-memory single-record quality check entry point.
 * Future MQ consumers (RabbitMQ/Kafka) can invoke {@link #checkRecord(RealtimeCheckRequest)} directly.
 */
@Service
public class RealtimeCheckService {

    private static final Set<String> REALTIME_RULE_TYPES = Set.of(
            "NOT_NULL", "REGEX_FORMAT", "ENUM_VALUES", "RANGE_METRICS"
    );

    private final DqMetaRepository metaRepository;
    private final Map<String, RuleEvaluator> evaluatorMap = new LinkedHashMap<>();

    public RealtimeCheckService(DqMetaRepository metaRepository, List<RuleEvaluator> evaluators) {
        this.metaRepository = metaRepository;
        for (RuleEvaluator evaluator : evaluators) {
            this.evaluatorMap.put(evaluator.supportedType().toUpperCase(), evaluator);
        }
    }

    public RealtimeCheckResponse checkRecord(RealtimeCheckRequest req) {
        long startNanos = System.nanoTime();
        String batchId = (req.batchId() == null || req.batchId().isBlank()) ? "REALTIME" : req.batchId().trim();
        String recordId = (req.recordId() == null || req.recordId().isBlank())
                ? UUID.randomUUID().toString()
                : req.recordId().trim();
        LocalDateTime now = LocalDateTime.now();

        List<RawRecordView> rawList = (req.rawLine() != null && !req.rawLine().isBlank())
                ? List.of(new RawRecordView(recordId, batchId, "REALTIME_STREAM", req.rawLine(), now))
                : List.of();
        ObservationView obs = new ObservationView(
                recordId,
                batchId,
                req.stationId(),
                req.observationTime(),
                req.satelliteId(),
                req.signalCode(),
                req.pseudorangeM(),
                req.cn0Dbhz(),
                req.elevationDeg(),
                req.timingErrorNs(),
                now
        );
        BatchEvalContext ctx = new BatchEvalContext(batchId, rawList, List.of(obs), List.of(obs));

        List<DqRule> rules = resolveRealtimeRules(req.ruleCodes());
        List<RealtimeViolation> violations = new ArrayList<>();
        int failedRules = 0;
        boolean hasErrorFailure = false;
        boolean hasWarnFailure = false;

        for (DqRule rule : rules) {
            RuleEvaluator evaluator = evaluatorMap.get(rule.ruleType().toUpperCase());
            if (evaluator == null) {
                continue;
            }
            RuleEvalOutcome outcome = evaluator.evaluate(rule, ctx);
            if (!outcome.passed()) {
                failedRules++;
                if ("ERROR".equalsIgnoreCase(rule.severity())) {
                    hasErrorFailure = true;
                } else {
                    hasWarnFailure = true;
                }
                for (AnomalyDraft anomaly : outcome.anomalies()) {
                    violations.add(new RealtimeViolation(
                            rule.ruleCode(),
                            rule.severity(),
                            anomaly.fieldName(),
                            anomaly.actualValue(),
                            anomaly.reason()
                    ));
                }
            }
        }

        String status = hasErrorFailure ? "FAILED" : (hasWarnFailure ? "WARN" : "PASSED");
        long elapsedMs = Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);
        return new RealtimeCheckResponse(recordId, status, rules.size(), failedRules, elapsedMs, violations);
    }

    private List<DqRule> resolveRealtimeRules(List<String> requestedCodes) {
        if (requestedCodes == null || requestedCodes.isEmpty()) {
            List<DqRule> defaults = metaRepository.findEnabledRules().stream()
                    .filter(r -> REALTIME_RULE_TYPES.contains(r.ruleType().toUpperCase()))
                    .toList();
            if (defaults.isEmpty()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "No enabled record-level rules configured for realtime check");
            }
            return defaults;
        }

        Set<String> uniqueCodes = new LinkedHashSet<>();
        for (String raw : requestedCodes) {
            if (raw != null && !raw.isBlank()) {
                uniqueCodes.add(raw.trim().toUpperCase(Locale.ROOT));
            }
        }
        if (uniqueCodes.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "ruleCodes contains no valid rule code");
        }

        Map<String, DqRule> resolvedByCode = new LinkedHashMap<>();
        List<String> unknown = new ArrayList<>();
        List<String> disabled = new ArrayList<>();
        List<String> unsupported = new ArrayList<>();

        for (String code : uniqueCodes) {
            Optional<DqRule> opt = metaRepository.findRuleByCode(code);
            if (opt.isEmpty()) {
                unknown.add(code);
                continue;
            }
            DqRule rule = opt.get();
            if (!rule.enabled()) {
                disabled.add(code);
                continue;
            }
            if (!REALTIME_RULE_TYPES.contains(rule.ruleType().toUpperCase(Locale.ROOT))) {
                unsupported.add(code + "(" + rule.ruleType() + ")");
                continue;
            }
            resolvedByCode.putIfAbsent(rule.ruleCode().toUpperCase(Locale.ROOT), rule);
        }

        if (!unknown.isEmpty() || !disabled.isEmpty() || !unsupported.isEmpty()) {
            List<String> parts = new ArrayList<>();
            if (!unknown.isEmpty()) {
                parts.add("unknown=" + unknown);
            }
            if (!disabled.isEmpty()) {
                parts.add("disabled=" + disabled);
            }
            if (!unsupported.isEmpty()) {
                parts.add("unsupported_for_realtime=" + unsupported);
            }
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Invalid ruleCodes for realtime check (" + String.join("; ", parts)
                            + "). Realtime check supports only enabled record-level types: " + REALTIME_RULE_TYPES);
        }
        return List.copyOf(resolvedByCode.values());
    }
}

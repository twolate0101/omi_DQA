package com.liyuanqing.dq.engine;

import com.liyuanqing.dq.model.DqModels.DqRule;
import com.liyuanqing.dq.model.TraceModels.ObservationView;
import com.liyuanqing.dq.model.TraceModels.RawRecordView;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

@Component
public class RegexFormatRuleEvaluator implements RuleEvaluator {

    @Override
    public String supportedType() {
        return "REGEX_FORMAT";
    }

    @Override
    public RuleEvalOutcome evaluate(DqRule rule, BatchEvalContext context) {
        Map<String, Object> fieldPatternMap = ParamUtils.mapVal(rule.params(), "fieldPatterns");
        Map<String, Pattern> compiledFieldPatterns = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : fieldPatternMap.entrySet()) {
            if (entry.getValue() != null) {
                compiledFieldPatterns.put(entry.getKey(), Pattern.compile(entry.getValue().toString()));
            }
        }

        List<Pattern> rawForbiddenPatterns = ParamUtils.stringList(rule.params(), "rawForbiddenPatterns")
                .stream()
                .map(Pattern::compile)
                .toList();

        String layer = rule.targetLayer().toUpperCase();
        List<ObservationView> records = context.recordsForLayer(layer);
        List<AnomalyDraft> anomalies = new ArrayList<>();
        Set<String> failedRecordIds = new HashSet<>();

        for (ObservationView rec : records) {
            for (Map.Entry<String, Pattern> entry : compiledFieldPatterns.entrySet()) {
                String field = entry.getKey();
                String value = ObservationFieldAccessor.getString(rec, field);
                if (value != null && !value.isBlank() && !entry.getValue().matcher(value).matches()) {
                    failedRecordIds.add(rec.recordId());
                    anomalies.add(new AnomalyDraft(
                            rec.recordId(),
                            layer,
                            field,
                            value,
                            "Field '" + field + "' value '" + value + "' does not match pattern " + entry.getValue().pattern()
                    ));
                }
            }
        }

        if (!rawForbiddenPatterns.isEmpty()) {
            for (RawRecordView raw : context.rawRecords()) {
                String line = raw.rawLine() == null ? "" : raw.rawLine();
                for (Pattern forbidden : rawForbiddenPatterns) {
                    if (forbidden.matcher(line).find()) {
                        failedRecordIds.add(raw.recordId());
                        anomalies.add(new AnomalyDraft(
                                raw.recordId(),
                                "RAW",
                                "raw_line",
                                line,
                                "Raw line matched forbidden protocol pattern: " + forbidden.pattern()
                        ));
                    }
                }
            }
        }

        int checkedCount = Math.max(records.size(), context.rawRecords().size());
        int failedCount = failedRecordIds.size();
        boolean passed = failedCount == 0;
        String summary = passed
                ? "All " + checkedCount + " records passed regex & raw format check"
                : failedCount + " records failed regex or raw protocol format check";
        return new RuleEvalOutcome(passed, checkedCount, failedCount,
                ParamUtils.passRate(checkedCount, failedCount), summary, anomalies);
    }
}

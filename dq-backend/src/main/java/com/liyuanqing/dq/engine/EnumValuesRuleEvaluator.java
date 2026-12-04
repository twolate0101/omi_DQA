package com.liyuanqing.dq.engine;

import com.liyuanqing.dq.model.DqModels.DqRule;
import com.liyuanqing.dq.model.TraceModels.ObservationView;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Component
public class EnumValuesRuleEvaluator implements RuleEvaluator {

    @Override
    public String supportedType() {
        return "ENUM_VALUES";
    }

    @Override
    public RuleEvalOutcome evaluate(DqRule rule, BatchEvalContext context) {
        String field = ParamUtils.stringVal(rule.params(), "field", "signal_code");
        Set<String> allowed = new HashSet<>(ParamUtils.stringList(rule.params(), "allowedValues"));
        String layer = rule.targetLayer().toUpperCase();
        List<ObservationView> records = context.recordsForLayer(layer);

        List<AnomalyDraft> anomalies = new ArrayList<>();
        int failedCount = 0;

        for (ObservationView rec : records) {
            String value = ObservationFieldAccessor.getString(rec, field);
            if (value != null && !value.isBlank() && !allowed.contains(value)) {
                failedCount++;
                anomalies.add(new AnomalyDraft(
                        rec.recordId(),
                        layer,
                        field,
                        value,
                        "Value '" + value + "' is not in allowed enum set " + allowed
                ));
            }
        }

        boolean passed = failedCount == 0;
        String summary = passed
                ? "All " + records.size() + " records passed enum check on " + field
                : failedCount + " records have invalid enum values for " + field;
        return new RuleEvalOutcome(passed, records.size(), failedCount,
                ParamUtils.passRate(records.size(), failedCount), summary, anomalies);
    }
}

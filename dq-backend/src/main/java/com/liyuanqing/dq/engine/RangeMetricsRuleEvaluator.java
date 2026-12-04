package com.liyuanqing.dq.engine;

import com.liyuanqing.dq.model.DqModels.DqRule;
import com.liyuanqing.dq.model.TraceModels.ObservationView;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
public class RangeMetricsRuleEvaluator implements RuleEvaluator {

    @Override
    public String supportedType() {
        return "RANGE_METRICS";
    }

    @Override
    public RuleEvalOutcome evaluate(DqRule rule, BatchEvalContext context) {
        Map<String, Object> ranges = ParamUtils.mapVal(rule.params(), "ranges");
        String layer = rule.targetLayer().toUpperCase();
        List<ObservationView> records = context.recordsForLayer(layer);

        List<AnomalyDraft> anomalies = new ArrayList<>();
        Set<String> failedRecordIds = new HashSet<>();

        for (ObservationView rec : records) {
            for (Map.Entry<String, Object> entry : ranges.entrySet()) {
                String field = entry.getKey();
                if (!(entry.getValue() instanceof Map<?, ?> rawBounds)) {
                    continue;
                }
                BigDecimal value = ObservationFieldAccessor.getDecimal(rec, field);
                if (value == null) {
                    continue;
                }
                BigDecimal min = toDecimal(rawBounds.get("min"));
                BigDecimal max = toDecimal(rawBounds.get("max"));

                boolean outOfRange = (min != null && value.compareTo(min) < 0)
                        || (max != null && value.compareTo(max) > 0);
                if (outOfRange) {
                    failedRecordIds.add(rec.recordId());
                    anomalies.add(new AnomalyDraft(
                            rec.recordId(),
                            layer,
                            field,
                            value.toPlainString(),
                            "Field '" + field + "' value " + value.toPlainString()
                                    + " is outside [" + min + ", " + max + "]"
                    ));
                }
            }
        }

        int failedCount = failedRecordIds.size();
        boolean passed = failedCount == 0;
        String summary = passed
                ? "All " + records.size() + " records passed metric range check on " + layer
                : failedCount + " records have out-of-range metric values on " + layer;
        return new RuleEvalOutcome(passed, records.size(), failedCount,
                ParamUtils.passRate(records.size(), failedCount), summary, anomalies);
    }

    private BigDecimal toDecimal(Object obj) {
        if (obj == null) {
            return null;
        }
        if (obj instanceof BigDecimal bd) {
            return bd;
        }
        return new BigDecimal(obj.toString());
    }
}

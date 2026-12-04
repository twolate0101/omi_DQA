package com.liyuanqing.dq.engine;

import com.liyuanqing.dq.model.DqModels.DqRule;
import com.liyuanqing.dq.model.TraceModels.ObservationView;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

@Component
public class NotNullRuleEvaluator implements RuleEvaluator {

    @Override
    public String supportedType() {
        return "NOT_NULL";
    }

    @Override
    public RuleEvalOutcome evaluate(DqRule rule, BatchEvalContext context) {
        List<String> fields = ParamUtils.stringList(rule.params(), "fields");
        String layer = rule.targetLayer().toUpperCase();
        List<ObservationView> records = context.recordsForLayer(layer);

        List<AnomalyDraft> anomalies = new ArrayList<>();
        int failedRecords = 0;

        for (ObservationView rec : records) {
            boolean recordFailed = false;
            for (String field : fields) {
                Object val = ObservationFieldAccessor.getValue(rec, field);
                if (ObservationFieldAccessor.isBlankValue(val)) {
                    recordFailed = true;
                    anomalies.add(new AnomalyDraft(
                            rec.recordId(),
                            layer,
                            field,
                            null,
                            "Required field '" + field + "' is null or blank"
                    ));
                }
            }
            if (recordFailed) {
                failedRecords++;
            }
        }

        BigDecimal passRate = ParamUtils.passRate(records.size(), failedRecords);

        boolean passed = failedRecords == 0;
        String summary = passed
                ? "All " + records.size() + " records passed NOT_NULL check on " + layer
                : failedRecords + " of " + records.size() + " records on " + layer + " have null required fields";
        return new RuleEvalOutcome(passed, records.size(), failedRecords, passRate, summary, anomalies);
    }
}

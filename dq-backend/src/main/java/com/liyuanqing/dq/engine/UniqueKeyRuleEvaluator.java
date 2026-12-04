package com.liyuanqing.dq.engine;

import com.liyuanqing.dq.model.DqModels.DqRule;
import com.liyuanqing.dq.model.TraceModels.ObservationView;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Component
public class UniqueKeyRuleEvaluator implements RuleEvaluator {

    @Override
    public String supportedType() {
        return "UNIQUE_KEY";
    }

    @Override
    public RuleEvalOutcome evaluate(DqRule rule, BatchEvalContext context) {
        List<String> keyFields = ParamUtils.stringList(rule.params(), "keyFields");
        String layer = rule.targetLayer().toUpperCase();
        List<ObservationView> records = context.recordsForLayer(layer);

        Map<String, List<ObservationView>> grouped = new LinkedHashMap<>();
        for (ObservationView rec : records) {
            String compositeKey = keyFields.stream()
                    .map(f -> String.valueOf(ObservationFieldAccessor.getValue(rec, f)))
                    .collect(Collectors.joining("|"));
            grouped.computeIfAbsent(compositeKey, k -> new ArrayList<>()).add(rec);
        }

        List<AnomalyDraft> anomalies = new ArrayList<>();
        int duplicateRecords = 0;
        int duplicateGroups = 0;

        for (Map.Entry<String, List<ObservationView>> entry : grouped.entrySet()) {
            List<ObservationView> group = entry.getValue();
            if (group.size() > 1) {
                duplicateGroups++;
                for (ObservationView rec : group) {
                    duplicateRecords++;
                    anomalies.add(new AnomalyDraft(
                            rec.recordId(),
                            layer,
                            String.join(",", keyFields),
                            entry.getKey(),
                            "Duplicate business key (" + group.size() + " records share key " + entry.getKey() + ")"
                    ));
                }
            }
        }

        boolean passed = duplicateRecords == 0;
        String summary = passed
                ? "All " + records.size() + " records on " + layer + " have unique business keys"
                : duplicateRecords + " conflicting records across " + duplicateGroups + " duplicate key groups on " + layer;
        return new RuleEvalOutcome(passed, records.size(), duplicateRecords,
                ParamUtils.passRate(records.size(), duplicateRecords), summary, anomalies);
    }
}

package com.liyuanqing.dq.engine;

import com.liyuanqing.dq.model.DqModels.DqRule;
import com.liyuanqing.dq.model.TraceModels.ObservationView;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class SourceTargetDiffRuleEvaluator implements RuleEvaluator {

    private static final List<String> DEFAULT_COMPARE_FIELDS = List.of(
            "station_id", "observation_time", "satellite_id", "signal_code",
            "pseudorange_m", "cn0_dbhz", "elevation_deg", "timing_error_ns"
    );

    @Override
    public String supportedType() {
        return "SRC_TGT_DIFF";
    }

    @Override
    public RuleEvalOutcome evaluate(DqRule rule, BatchEvalContext context) {
        List<String> configured = ParamUtils.stringList(rule.params(), "compareFields");
        List<String> compareFields = configured.isEmpty() ? DEFAULT_COMPARE_FIELDS : configured;

        Map<String, ObservationView> sourceMap = new LinkedHashMap<>();
        for (ObservationView rec : context.sourceRecords()) {
            sourceMap.put(rec.recordId(), rec);
        }
        Map<String, ObservationView> targetMap = new LinkedHashMap<>();
        for (ObservationView rec : context.targetRecords()) {
            targetMap.put(rec.recordId(), rec);
        }

        List<AnomalyDraft> anomalies = new ArrayList<>();
        int failedCount = 0;

        for (Map.Entry<String, ObservationView> entry : sourceMap.entrySet()) {
            String recordId = entry.getKey();
            ObservationView src = entry.getValue();
            ObservationView tgt = targetMap.get(recordId);

            if (tgt == null) {
                failedCount++;
                anomalies.add(new AnomalyDraft(
                        recordId,
                        "SOURCE_VS_TARGET",
                        null,
                        "MISSING_IN_TARGET",
                        "Record exists in obs_source (station=" + src.stationId() + ") but missing in obs_target"
                ));
                continue;
            }

            List<String> changedFields = new ArrayList<>();
            for (String field : compareFields) {
                if (!ObservationFieldAccessor.fieldEquals(src, tgt, field)) {
                    changedFields.add(field);
                }
            }
            if (!changedFields.isEmpty()) {
                failedCount++;
                for (String field : changedFields) {
                    anomalies.add(new AnomalyDraft(
                            recordId,
                            "SOURCE_VS_TARGET",
                            field,
                            "src=" + ObservationFieldAccessor.getValue(src, field)
                                    + ", tgt=" + ObservationFieldAccessor.getValue(tgt, field),
                            "Field '" + field + "' differs between obs_source and obs_target"
                    ));
                }
            }
        }

        for (String targetRecordId : targetMap.keySet()) {
            if (!sourceMap.containsKey(targetRecordId)) {
                failedCount++;
                anomalies.add(new AnomalyDraft(
                        targetRecordId,
                        "SOURCE_VS_TARGET",
                        null,
                        "EXTRA_IN_TARGET",
                        "Record exists in obs_target but missing in obs_source"
                ));
            }
        }

        int checkedCount = Math.max(sourceMap.size(), targetMap.size());
        boolean passed = failedCount == 0;
        String summary = passed
                ? "All " + checkedCount + " records match between obs_source and obs_target"
                : failedCount + " inconsistent records between obs_source and obs_target";
        return new RuleEvalOutcome(passed, checkedCount, failedCount,
                ParamUtils.passRate(checkedCount, failedCount), summary, anomalies);
    }
}

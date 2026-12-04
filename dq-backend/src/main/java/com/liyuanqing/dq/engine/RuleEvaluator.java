package com.liyuanqing.dq.engine;

import com.liyuanqing.dq.model.DqModels.DqRule;
import com.liyuanqing.dq.model.TraceModels.ObservationView;
import com.liyuanqing.dq.model.TraceModels.RawRecordView;

import java.math.BigDecimal;
import java.util.List;

public interface RuleEvaluator {

    String supportedType();

    RuleEvalOutcome evaluate(DqRule rule, BatchEvalContext context);

    record BatchEvalContext(
            String batchId,
            List<RawRecordView> rawRecords,
            List<ObservationView> sourceRecords,
            List<ObservationView> targetRecords
    ) {
        public List<ObservationView> recordsForLayer(String targetLayer) {
            if ("TARGET".equalsIgnoreCase(targetLayer)) {
                return targetRecords;
            }
            return sourceRecords;
        }
    }

    record AnomalyDraft(
            String recordId,
            String layer,
            String fieldName,
            String actualValue,
            String reason
    ) {
    }

    record RuleEvalOutcome(
            boolean passed,
            int checkedCount,
            int failedCount,
            BigDecimal metricValue,
            String summary,
            List<AnomalyDraft> anomalies
    ) {
    }
}

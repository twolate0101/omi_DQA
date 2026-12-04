package com.liyuanqing.dq.engine;

import com.liyuanqing.dq.model.DqModels.DqRule;
import com.liyuanqing.dq.model.TraceModels.ObservationView;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
public class CompletenessRuleEvaluator implements RuleEvaluator {

    private static final BigDecimal ONE = BigDecimal.ONE.setScale(4, RoundingMode.HALF_UP);

    @Override
    public String supportedType() {
        return "COMPLETENESS";
    }

    @Override
    public RuleEvalOutcome evaluate(DqRule rule, BatchEvalContext context) {
        BigDecimal minElevation = ParamUtils.decimalVal(rule.params(), "minElevationDeg", new BigDecimal("10"));
        BigDecimal minRate = ParamUtils.decimalVal(rule.params(), "minRate", new BigDecimal("0.90"));
        BigDecimal expectedEpochs = resolveExpectedEpochs(rule.params());

        String layer = rule.targetLayer().toUpperCase();
        List<ObservationView> records = context.recordsForLayer(layer);

        Map<String, Set<LocalDateTime>> validEpochsByStation = new LinkedHashMap<>();
        for (ObservationView rec : records) {
            if (rec.stationId() == null || rec.stationId().isBlank()) {
                continue;
            }
            validEpochsByStation.putIfAbsent(rec.stationId(), new LinkedHashSet<>());
            if (rec.observationTime() != null
                    && rec.elevationDeg() != null
                    && rec.elevationDeg().compareTo(minElevation) >= 0) {
                validEpochsByStation.get(rec.stationId()).add(rec.observationTime());
            }
        }

        if (validEpochsByStation.isEmpty()) {
            return new RuleEvalOutcome(
                    false,
                    0,
                    1,
                    BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP),
                    "No valid station records found in batch for completeness check",
                    List.of(new AnomalyDraft(null, layer, "station_id", "0", "Batch has 0 station records"))
            );
        }

        List<AnomalyDraft> anomalies = new ArrayList<>();
        int failedStations = 0;
        int overCapacityStations = 0;
        BigDecimal worstRate = null;

        for (Map.Entry<String, Set<LocalDateTime>> entry : validEpochsByStation.entrySet()) {
            String stationId = entry.getKey();
            int uniqueEpochs = entry.getValue().size();

            BigDecimal rawRate = expectedEpochs.compareTo(BigDecimal.ZERO) <= 0
                    ? ONE
                    : BigDecimal.valueOf(uniqueEpochs).divide(expectedEpochs, 4, RoundingMode.HALF_UP);

            BigDecimal cappedRate = rawRate;
            if (rawRate.compareTo(ONE) > 0) {
                cappedRate = ONE;
                overCapacityStations++;
            }

            if (worstRate == null || cappedRate.compareTo(worstRate) < 0) {
                worstRate = cappedRate;
            }

            if (cappedRate.compareTo(minRate) < 0) {
                failedStations++;
                anomalies.add(new AnomalyDraft(
                        null,
                        layer,
                        "station_id=" + stationId,
                        uniqueEpochs + "/" + expectedEpochs.stripTrailingZeros().toPlainString()
                                + " epochs (" + cappedRate.multiply(BigDecimal.valueOf(100))
                                .setScale(2, RoundingMode.HALF_UP) + "%)",
                        "Station " + stationId + " epoch completeness " + cappedRate + " is below threshold " + minRate
                ));
            }
        }

        boolean passed = failedStations == 0;
        String baseSummary = passed
                ? "All " + validEpochsByStation.size() + " stations met epoch completeness >= "
                + minRate + " (min=" + worstRate + ")"
                : failedStations + " of " + validEpochsByStation.size() + " stations below epoch completeness "
                + minRate + " (min=" + worstRate + ")";
        String summary = overCapacityStations > 0
                ? baseSummary + " [note: " + overCapacityStations
                + " station(s) exceeded expected epoch capacity " + expectedEpochs.stripTrailingZeros().toPlainString()
                + ", rate capped at 1.0000]"
                : baseSummary;

        return new RuleEvalOutcome(passed, validEpochsByStation.size(), failedStations, worstRate, summary, anomalies);
    }

    private BigDecimal resolveExpectedEpochs(Map<String, Object> params) {
        BigDecimal windowSeconds = ParamUtils.decimalVal(params, "windowSeconds", null);
        BigDecimal sampleIntervalSeconds = ParamUtils.decimalVal(params, "sampleIntervalSeconds", null);
        if (windowSeconds != null
                && sampleIntervalSeconds != null
                && windowSeconds.compareTo(BigDecimal.ZERO) > 0
                && sampleIntervalSeconds.compareTo(BigDecimal.ZERO) > 0) {
            return windowSeconds.divide(sampleIntervalSeconds, 0, RoundingMode.DOWN);
        }
        return ParamUtils.decimalVal(params, "expectedCountPerStation", new BigDecimal("10"));
    }
}

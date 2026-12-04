package com.liyuanqing.dq.engine;

import com.liyuanqing.dq.engine.RuleEvaluator.BatchEvalContext;
import com.liyuanqing.dq.engine.RuleEvaluator.RuleEvalOutcome;
import com.liyuanqing.dq.model.DqModels.DqRule;
import com.liyuanqing.dq.model.TraceModels.ObservationView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class CompletenessRuleEvaluatorTest {

    private final CompletenessRuleEvaluator evaluator = new CompletenessRuleEvaluator();
    private final LocalDateTime baseTime = LocalDateTime.of(2026, 12, 5, 0, 0, 0);

    @Test
    @DisplayName("边界1: 高度角 10.00 计入, 9.99 与 null 剔除")
    void elevationBoundaryIncludesTenAndExcludesBelowTenOrNull() {
        List<ObservationView> records = new ArrayList<>();
        // 9 个高度角 = 10.00 (刚好达标)
        for (int i = 0; i < 9; i++) {
            records.add(obs("XIAN", baseTime.plusSeconds(i * 30L), "10.00"));
        }
        // 1 个高度角 = 9.99 (低于截止角, 不计入)
        records.add(obs("XIAN", baseTime.plusSeconds(9 * 30L), "9.99"));
        // 1 个高度角 = null (不计入)
        records.add(obs("XIAN", baseTime.plusSeconds(10 * 30L), null));

        RuleEvalOutcome outcome = evaluator.evaluate(defaultRule(), ctx(records));
        logOutcome("边界1-高度角临界(9个10.00 + 1个9.99 + 1个null)", outcome);

        assertThat(outcome.passed()).isTrue();
        assertThat(outcome.metricValue()).isEqualByComparingTo(new BigDecimal("0.9000"));
        assertThat(outcome.anomalies()).isEmpty();
    }

    @Test
    @DisplayName("边界2: 阈值临界点 9/10=0.9000 通过, 8/10=0.8000 不通过")
    void thresholdBoundaryExactNinetyPercentPassesAndEightyFails() {
        List<ObservationView> exact90 = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            exact90.add(obs("XIAN", baseTime.plusSeconds(i * 30L), "35.00"));
        }
        RuleEvalOutcome passOutcome = evaluator.evaluate(defaultRule(), ctx(exact90));
        logOutcome("边界2a-刚好90%(9/10)", passOutcome);
        assertThat(passOutcome.passed()).isTrue();
        assertThat(passOutcome.metricValue()).isEqualByComparingTo(new BigDecimal("0.9000"));

        List<ObservationView> below90 = exact90.subList(0, 8);
        RuleEvalOutcome failOutcome = evaluator.evaluate(defaultRule(), ctx(below90));
        logOutcome("边界2b-低于90%(8/10)", failOutcome);
        assertThat(failOutcome.passed()).isFalse();
        assertThat(failOutcome.metricValue()).isEqualByComparingTo(new BigDecimal("0.8000"));
    }

    @Test
    @DisplayName("边界3: observation_time 为 null 的记录即使高度角合格也不计入")
    void nullObservationTimeIsExcludedEvenWhenElevationIsValid() {
        List<ObservationView> records = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            records.add(obs("XIAN", baseTime.plusSeconds(i * 30L), "40.00"));
        }
        // 2 条高仰角但 observation_time 为 null
        records.add(obs("XIAN", null, "45.00"));
        records.add(obs("XIAN", null, "50.00"));

        RuleEvalOutcome outcome = evaluator.evaluate(defaultRule(), ctx(records));
        logOutcome("边界3-时间为空(8有效 + 2条null时间)", outcome);

        assertThat(outcome.passed()).isFalse();
        assertThat(outcome.metricValue()).isEqualByComparingTo(new BigDecimal("0.8000"));
    }

    @Test
    @DisplayName("边界4: 多站混合批次仅对不达标站点告警并取最差完整率")
    void multiStationBatchReportsOnlyFailingStationAndWorstRate() {
        List<ObservationView> records = new ArrayList<>();
        // XIAN: 10/10 = 100%
        for (int i = 0; i < 10; i++) {
            records.add(obs("XIAN", baseTime.plusSeconds(i * 30L), "35.00"));
        }
        // DUNH: 6/10 = 60%
        for (int i = 0; i < 6; i++) {
            records.add(obs("DUNH", baseTime.plusSeconds(i * 30L), "35.00"));
        }

        RuleEvalOutcome outcome = evaluator.evaluate(defaultRule(), ctx(records));
        logOutcome("边界4-多站混合(XIAN=10/10, DUNH=6/10)", outcome);

        assertThat(outcome.passed()).isFalse();
        assertThat(outcome.checkedCount()).isEqualTo(2);
        assertThat(outcome.failedCount()).isEqualTo(1);
        assertThat(outcome.metricValue()).isEqualByComparingTo(new BigDecimal("0.6000"));
        assertThat(outcome.anomalies()).hasSize(1);
        assertThat(outcome.anomalies().get(0).fieldName()).isEqualTo("station_id=DUNH");
    }

    @Test
    @DisplayName("边界5: 空批次与全低高度角站均返回 0.0000 且不抛异常")
    void emptyBatchAndAllLowElevationStationReturnZeroSafely() {
        RuleEvalOutcome emptyOutcome = evaluator.evaluate(defaultRule(), ctx(List.of()));
        logOutcome("边界5a-空批次(0条记录)", emptyOutcome);
        assertThat(emptyOutcome.passed()).isFalse();
        assertThat(emptyOutcome.checkedCount()).isEqualTo(0);
        assertThat(emptyOutcome.metricValue()).isEqualByComparingTo(new BigDecimal("0.0000"));

        List<ObservationView> allLow = List.of(
                obs("KURL", baseTime, "5.00"),
                obs("KURL", baseTime.plusSeconds(30), "9.50")
        );
        RuleEvalOutcome lowOutcome = evaluator.evaluate(defaultRule(), ctx(allLow));
        logOutcome("边界5b-全低高度角(2条均<10°)", lowOutcome);
        assertThat(lowOutcome.passed()).isFalse();
        assertThat(lowOutcome.checkedCount()).isEqualTo(1);
        assertThat(lowOutcome.failedCount()).isEqualTo(1);
        assertThat(lowOutcome.metricValue()).isEqualByComparingTo(new BigDecimal("0.0000"));
    }

    @Test
    @DisplayName("边界6: 未配窗口时回退 expectedCountPerStation, 采样间隔为 0 时防除零")
    void fallbackToExpectedCountAndGuardZeroSampleInterval() {
        List<ObservationView> records = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            records.add(obs("XIAN", baseTime.plusSeconds(i * 30L), "30.00"));
        }

        // 6a: 未配 windowSeconds, 回退 expectedCountPerStation = 4 -> 4/4 = 1.0000
        DqRule fallbackRule = ruleWithParams(Map.of(
                "minElevationDeg", 10,
                "expectedCountPerStation", 4,
                "minRate", 0.90
        ));
        RuleEvalOutcome fallbackOutcome = evaluator.evaluate(fallbackRule, ctx(records));
        logOutcome("边界6a-回退expectedCountPerStation=4(实收4)", fallbackOutcome);
        assertThat(fallbackOutcome.passed()).isTrue();
        assertThat(fallbackOutcome.metricValue()).isEqualByComparingTo(new BigDecimal("1.0000"));

        // 6b: sampleIntervalSeconds = 0 -> 防除零, 安全回退 expectedCountPerStation = 5 -> 4/5 = 0.8000
        DqRule zeroIntervalRule = ruleWithParams(Map.of(
                "minElevationDeg", 10,
                "windowSeconds", 300,
                "sampleIntervalSeconds", 0,
                "expectedCountPerStation", 5,
                "minRate", 0.90
        ));
        RuleEvalOutcome zeroIntervalOutcome = evaluator.evaluate(zeroIntervalRule, ctx(records));
        logOutcome("边界6b-sampleInterval=0防除零(回退分母5, 实收4)", zeroIntervalOutcome);
        assertThat(zeroIntervalOutcome.passed()).isFalse();
        assertThat(zeroIntervalOutcome.metricValue()).isEqualByComparingTo(new BigDecimal("0.8000"));
    }

    private DqRule defaultRule() {
        return ruleWithParams(Map.of(
                "minElevationDeg", 10,
                "windowSeconds", 300,
                "sampleIntervalSeconds", 30,
                "minRate", 0.90
        ));
    }

    private DqRule ruleWithParams(Map<String, Object> params) {
        return new DqRule(
                1L, "COMPLETENESS_90", "完整率测试", "COMPLETENESS", "SOURCE",
                "COMPLETENESS", BigDecimal.ONE,
                params, "WARN", true, "test", baseTime, baseTime
        );
    }

    private BatchEvalContext ctx(List<ObservationView> sourceRecords) {
        return new BatchEvalContext("test-batch", List.of(), sourceRecords, List.of());
    }

    private ObservationView obs(String stationId, LocalDateTime obsTime, String elevationDeg) {
        return new ObservationView(
                UUID.randomUUID().toString(),
                "test-batch",
                stationId,
                obsTime,
                "C19",
                "B1C",
                new BigDecimal("23123456.789"),
                new BigDecimal("45.20"),
                elevationDeg == null ? null : new BigDecimal(elevationDeg),
                new BigDecimal("4.500"),
                baseTime
        );
    }

    private void logOutcome(String label, RuleEvalOutcome outcome) {
        System.out.printf("[BOUNDARY] %s => passed=%s, checked=%d, failed=%d, metric=%s, anomalies=%d, summary=%s%n",
                label,
                outcome.passed(),
                outcome.checkedCount(),
                outcome.failedCount(),
                outcome.metricValue(),
                outcome.anomalies().size(),
                outcome.summary());
    }
}

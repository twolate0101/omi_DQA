package com.liyuanqing.dq.engine;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

final class ParamUtils {

    private ParamUtils() {
    }

    static BigDecimal passRate(int checkedCount, int failedCount) {
        if (checkedCount <= 0) {
            return BigDecimal.ONE.setScale(4, RoundingMode.HALF_UP);
        }
        int passed = Math.max(0, checkedCount - failedCount);
        return BigDecimal.valueOf(passed)
                .divide(BigDecimal.valueOf(checkedCount), 4, RoundingMode.HALF_UP);
    }

    static List<String> stringList(Map<String, Object> params, String key) {
        if (params == null) {
            return List.of();
        }
        Object raw = params.get(key);
        if (raw instanceof List<?> list) {
            List<String> result = new ArrayList<>(list.size());
            for (Object item : list) {
                if (item != null) {
                    result.add(item.toString());
                }
            }
            return result;
        }
        return List.of();
    }

    static String stringVal(Map<String, Object> params, String key, String defaultValue) {
        if (params == null || params.get(key) == null) {
            return defaultValue;
        }
        return params.get(key).toString();
    }

    static BigDecimal decimalVal(Map<String, Object> params, String key, BigDecimal defaultValue) {
        if (params == null || params.get(key) == null) {
            return defaultValue;
        }
        Object raw = params.get(key);
        if (raw instanceof BigDecimal bd) {
            return bd;
        }
        if (raw instanceof Number n) {
            return new BigDecimal(n.toString());
        }
        return new BigDecimal(raw.toString());
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> mapVal(Map<String, Object> params, String key) {
        if (params == null) {
            return Map.of();
        }
        Object raw = params.get(key);
        if (raw instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        return Map.of();
    }
}

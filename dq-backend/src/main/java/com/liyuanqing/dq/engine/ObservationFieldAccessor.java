package com.liyuanqing.dq.engine;

import com.liyuanqing.dq.model.TraceModels.ObservationView;

import java.math.BigDecimal;
import java.util.Objects;

public final class ObservationFieldAccessor {

    private ObservationFieldAccessor() {
    }

    public static Object getValue(ObservationView obs, String fieldName) {
        if (obs == null || fieldName == null) {
            return null;
        }
        return switch (fieldName) {
            case "station_id" -> obs.stationId();
            case "observation_time" -> obs.observationTime();
            case "satellite_id" -> obs.satelliteId();
            case "signal_code" -> obs.signalCode();
            case "pseudorange_m" -> obs.pseudorangeM();
            case "cn0_dbhz" -> obs.cn0Dbhz();
            case "elevation_deg" -> obs.elevationDeg();
            case "timing_error_ns" -> obs.timingErrorNs();
            default -> null;
        };
    }

    public static String getString(ObservationView obs, String fieldName) {
        Object val = getValue(obs, fieldName);
        return val == null ? null : val.toString();
    }

    public static BigDecimal getDecimal(ObservationView obs, String fieldName) {
        Object val = getValue(obs, fieldName);
        if (val instanceof BigDecimal bd) {
            return bd;
        }
        return null;
    }

    public static boolean fieldEquals(ObservationView a, ObservationView b, String fieldName) {
        Object va = getValue(a, fieldName);
        Object vb = getValue(b, fieldName);
        if (va instanceof BigDecimal ba && vb instanceof BigDecimal bb) {
            return ba.compareTo(bb) == 0;
        }
        return Objects.equals(va, vb);
    }

    public static boolean isBlankValue(Object val) {
        if (val == null) {
            return true;
        }
        return val instanceof String s && s.isBlank();
    }
}

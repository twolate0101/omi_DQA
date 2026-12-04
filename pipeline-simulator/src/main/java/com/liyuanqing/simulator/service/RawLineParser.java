package com.liyuanqing.simulator.service;

import com.liyuanqing.simulator.model.SimulatorModels.ObservationRecord;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

@Component
public class RawLineParser {

    private static final DateTimeFormatter SPACE_DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final int EXPECTED_COLUMNS = 8;

    public ObservationRecord parse(String recordId, String batchId, String rawLine) {
        if (rawLine == null || rawLine.isBlank()) {
            throw new RawLineParseException("Raw line is empty");
        }
        String[] parts = rawLine.split(",", -1);
        if (parts.length != EXPECTED_COLUMNS) {
            throw new RawLineParseException("Expected 8 comma-separated columns, got " + parts.length);
        }

        String stationId = trimToNull(parts[0]);
        LocalDateTime observationTime = parseDateTime(parts[1]);
        String satelliteId = trimToNull(parts[2]);
        String signalCode = trimToNull(parts[3]);
        BigDecimal pseudorangeM = parseDecimal(parts[4], "pseudorange_m");
        BigDecimal cn0Dbhz = parseDecimal(parts[5], "cn0_dbhz");
        BigDecimal elevationDeg = parseDecimal(parts[6], "elevation_deg");
        BigDecimal timingErrorNs = parseDecimal(parts[7], "timing_error_ns");

        return new ObservationRecord(
                recordId,
                batchId,
                stationId,
                observationTime,
                satelliteId,
                signalCode,
                pseudorangeM,
                cn0Dbhz,
                elevationDeg,
                timingErrorNs
        );
    }

    public String extractStationHint(String rawLine) {
        if (rawLine == null || rawLine.isBlank()) {
            return null;
        }
        int commaIdx = rawLine.indexOf(',');
        String first = commaIdx >= 0 ? rawLine.substring(0, commaIdx) : rawLine;
        String trimmed = trimToNull(first);
        if (trimmed != null && trimmed.length() > 16) {
            return trimmed.substring(0, 16);
        }
        return trimmed;
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private LocalDateTime parseDateTime(String raw) {
        String trimmed = trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        try {
            return LocalDateTime.parse(trimmed, DateTimeFormatter.ISO_LOCAL_DATE_TIME);
        } catch (DateTimeParseException ignored) {
            try {
                return LocalDateTime.parse(trimmed, SPACE_DATE_TIME);
            } catch (DateTimeParseException ex) {
                throw new RawLineParseException("Invalid observation_time: " + trimmed);
            }
        }
    }

    private BigDecimal parseDecimal(String raw, String fieldName) {
        String trimmed = trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        try {
            return new BigDecimal(trimmed);
        } catch (NumberFormatException ex) {
            throw new RawLineParseException("Invalid decimal for " + fieldName + ": " + trimmed);
        }
    }

    public static class RawLineParseException extends RuntimeException {
        public RawLineParseException(String message) {
            super(message);
        }
    }
}

package com.liyuanqing.dq.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public final class TraceModels {

    private TraceModels() {
    }

    public record RawRecordView(
            String recordId,
            String batchId,
            String sourceProtocol,
            String rawLine,
            LocalDateTime receivedAt
    ) {
    }

    public record ObservationView(
            String recordId,
            String batchId,
            String stationId,
            LocalDateTime observationTime,
            String satelliteId,
            String signalCode,
            BigDecimal pseudorangeM,
            BigDecimal cn0Dbhz,
            BigDecimal elevationDeg,
            BigDecimal timingErrorNs,
            LocalDateTime persistedAt
    ) {
    }

    public record CollectLogView(
            long logId,
            String batchId,
            String recordId,
            String stationId,
            String sourceProtocol,
            String status,
            String errorCode,
            String detail,
            LocalDateTime loggedAt
    ) {
    }

    public record SyncLogView(
            long logId,
            String taskId,
            String batchId,
            String recordId,
            String status,
            String errorCode,
            String detail,
            LocalDateTime loggedAt
    ) {
    }

    public record DiffSummary(
            boolean existsInRaw,
            boolean existsInSource,
            boolean existsInTarget,
            List<String> changedFields
    ) {
    }

    public record RecordTraceResponse(
            String batchId,
            String recordId,
            RawRecordView rawRecord,
            ObservationView sourceRecord,
            ObservationView targetRecord,
            List<CollectLogView> collectLogs,
            List<SyncLogView> syncLogs,
            DiffSummary diffSummary
    ) {
    }
}

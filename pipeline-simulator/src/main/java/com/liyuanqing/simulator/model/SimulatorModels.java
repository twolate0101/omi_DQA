package com.liyuanqing.simulator.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public final class SimulatorModels {

    private SimulatorModels() {
    }

    public record CollectRequest(
            String batchId,
            String sourceProtocol,
            List<String> rawLines
    ) {
    }

    public record CollectRecordResult(
            String recordId,
            String status,
            String errorCode,
            String detail
    ) {
    }

    public record CollectResponse(
            String batchId,
            int total,
            int succeeded,
            int failed,
            List<CollectRecordResult> records
    ) {
    }

    public record SyncResponse(
            String taskId,
            String batchId,
            int totalRead,
            int synced,
            int transformed,
            int filtered,
            int failed
    ) {
    }

    public record ObservationRecord(
            String recordId,
            String batchId,
            String stationId,
            LocalDateTime observationTime,
            String satelliteId,
            String signalCode,
            BigDecimal pseudorangeM,
            BigDecimal cn0Dbhz,
            BigDecimal elevationDeg,
            BigDecimal timingErrorNs
    ) {
    }
}

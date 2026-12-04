package com.liyuanqing.simulator.service;

import com.liyuanqing.simulator.model.FaultConfig;
import com.liyuanqing.simulator.model.SimulatorModels.ObservationRecord;
import com.liyuanqing.simulator.model.SimulatorModels.SyncResponse;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.util.List;
import java.util.UUID;

@Service
public class SyncService {

    private final JdbcTemplate sourceJdbcTemplate;
    private final JdbcTemplate targetJdbcTemplate;
    private final TransactionTemplate targetTransactionTemplate;
    private final FaultConfigService faultConfigService;

    public SyncService(
            @Qualifier("sourceJdbcTemplate") JdbcTemplate sourceJdbcTemplate,
            @Qualifier("targetJdbcTemplate") JdbcTemplate targetJdbcTemplate,
            @Qualifier("targetTransactionTemplate") TransactionTemplate targetTransactionTemplate,
            FaultConfigService faultConfigService
    ) {
        this.sourceJdbcTemplate = sourceJdbcTemplate;
        this.targetJdbcTemplate = targetJdbcTemplate;
        this.targetTransactionTemplate = targetTransactionTemplate;
        this.faultConfigService = faultConfigService;
    }

    public SyncResponse syncBatch(String batchId) {
        String taskId = UUID.randomUUID().toString();
        FaultConfig.SyncFaults faults = faultConfigService.getConfig().sync();

        if (faults.syncDelayMs() > 0) {
            sleepQuietly(faults.syncDelayMs());
        }

        List<ObservationRecord> sourceRecords = readSourceBatch(batchId);
        int synced = 0;
        int transformed = 0;
        int filtered = 0;
        int failed = 0;

        for (ObservationRecord rec : sourceRecords) {
            if (faults.targetConnectionFailure()) {
                writeSyncLog(taskId, batchId, rec.recordId(), "FAILED", "TARGET_CONN_FAILED",
                        "Injected target database connection failure");
                failed++;
                continue;
            }

            if (isFilteredOut(rec, faults)) {
                String reason = "Filtered out by sync rule (station=" + rec.stationId()
                        + ", signal=" + rec.signalCode() + ")";
                writeSyncLog(taskId, batchId, rec.recordId(), "FILTERED", "FILTER_RULE_DROPPED", reason);
                filtered++;
                continue;
            }

            boolean nullifiedTime = faults.nullifyObservationTime() && rec.observationTime() != null;
            ObservationRecord toWrite = nullifiedTime
                    ? new ObservationRecord(
                    rec.recordId(), rec.batchId(), rec.stationId(), null,
                    rec.satelliteId(), rec.signalCode(), rec.pseudorangeM(),
                    rec.cn0Dbhz(), rec.elevationDeg(), rec.timingErrorNs())
                    : rec;

            try {
                targetTransactionTemplate.executeWithoutResult(tx -> upsertObsTarget(toWrite));
            } catch (Exception ex) {
                writeSyncLog(taskId, batchId, rec.recordId(), "FAILED", "TARGET_WRITE_ERROR",
                        truncate("Target write failed: " + ex.getMessage()));
                failed++;
                continue;
            }

            if (nullifiedTime) {
                writeSyncLog(taskId, batchId, rec.recordId(), "TRANSFORMED", "TIME_TRANSFORM_NULLIFIED",
                        "observation_time nullified during sync transformation");
                transformed++;
            } else {
                writeSyncLog(taskId, batchId, rec.recordId(), "SUCCESS", null,
                        "Synced into obs_target");
                synced++;
            }
        }

        return new SyncResponse(taskId, batchId, sourceRecords.size(), synced, transformed, filtered, failed);
    }

    private List<ObservationRecord> readSourceBatch(String batchId) {
        return sourceJdbcTemplate.query(
                """
                SELECT record_id, batch_id, station_id, observation_time, satellite_id,
                       signal_code, pseudorange_m, cn0_dbhz, elevation_deg, timing_error_ns
                FROM obs_source
                WHERE batch_id = ?
                ORDER BY ingested_at ASC, record_id ASC
                """,
                (rs, rowNum) -> {
                    Timestamp ts = rs.getTimestamp("observation_time");
                    return new ObservationRecord(
                            rs.getString("record_id"),
                            rs.getString("batch_id"),
                            rs.getString("station_id"),
                            ts == null ? null : ts.toLocalDateTime(),
                            rs.getString("satellite_id"),
                            rs.getString("signal_code"),
                            rs.getBigDecimal("pseudorange_m"),
                            rs.getBigDecimal("cn0_dbhz"),
                            rs.getBigDecimal("elevation_deg"),
                            rs.getBigDecimal("timing_error_ns")
                    );
                },
                batchId
        );
    }

    private boolean isFilteredOut(ObservationRecord rec, FaultConfig.SyncFaults faults) {
        if (rec.stationId() != null && faults.filterDropStationIds().contains(rec.stationId())) {
            return true;
        }
        return rec.signalCode() != null && faults.filterDropSignalCodes().contains(rec.signalCode());
    }

    private void upsertObsTarget(ObservationRecord rec) {
        targetJdbcTemplate.update(
                """
                INSERT INTO obs_target (
                    record_id, batch_id, station_id, observation_time, satellite_id,
                    signal_code, pseudorange_m, cn0_dbhz, elevation_deg, timing_error_ns
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE
                    batch_id = VALUES(batch_id),
                    station_id = VALUES(station_id),
                    observation_time = VALUES(observation_time),
                    satellite_id = VALUES(satellite_id),
                    signal_code = VALUES(signal_code),
                    pseudorange_m = VALUES(pseudorange_m),
                    cn0_dbhz = VALUES(cn0_dbhz),
                    elevation_deg = VALUES(elevation_deg),
                    timing_error_ns = VALUES(timing_error_ns),
                    synced_at = CURRENT_TIMESTAMP(6)
                """,
                rec.recordId(),
                rec.batchId(),
                rec.stationId(),
                rec.observationTime() == null ? null : Timestamp.valueOf(rec.observationTime()),
                rec.satelliteId(),
                rec.signalCode(),
                rec.pseudorangeM(),
                rec.cn0Dbhz(),
                rec.elevationDeg(),
                rec.timingErrorNs()
        );
    }

    private void writeSyncLog(
            String taskId,
            String batchId,
            String recordId,
            String status,
            String errorCode,
            String detail
    ) {
        targetTransactionTemplate.executeWithoutResult(tx ->
                targetJdbcTemplate.update(
                        """
                        INSERT INTO sync_log (
                            task_id, batch_id, record_id, status, error_code, detail
                        ) VALUES (?, ?, ?, ?, ?, ?)
                        """,
                        taskId, batchId, recordId, status, errorCode, truncate(detail)
                )
        );
    }

    private void sleepQuietly(long delayMs) {
        try {
            Thread.sleep(delayMs);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private String truncate(String text) {
        if (text == null) {
            return "";
        }
        return text.length() <= 500 ? text : text.substring(0, 500);
    }
}

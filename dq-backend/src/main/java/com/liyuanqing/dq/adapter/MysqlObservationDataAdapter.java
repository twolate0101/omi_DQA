package com.liyuanqing.dq.adapter;

import com.liyuanqing.dq.model.TraceModels.CollectLogView;
import com.liyuanqing.dq.model.TraceModels.ObservationView;
import com.liyuanqing.dq.model.TraceModels.RawRecordView;
import com.liyuanqing.dq.model.TraceModels.SyncLogView;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public class MysqlObservationDataAdapter implements ObservationDataAdapter {

    private final JdbcTemplate sourceJdbcTemplate;
    private final JdbcTemplate targetJdbcTemplate;
    private final String sourceJdbcUrl;
    private final String targetJdbcUrl;

    public MysqlObservationDataAdapter(
            @Qualifier("sourceJdbcTemplate") JdbcTemplate sourceJdbcTemplate,
            @Qualifier("targetJdbcTemplate") JdbcTemplate targetJdbcTemplate,
            @Value("${dq.datasource.source.jdbc-url}") String sourceJdbcUrl,
            @Value("${dq.datasource.target.jdbc-url}") String targetJdbcUrl
    ) {
        this.sourceJdbcTemplate = sourceJdbcTemplate;
        this.targetJdbcTemplate = targetJdbcTemplate;
        this.sourceJdbcUrl = normalizeJdbcUrl(sourceJdbcUrl);
        this.targetJdbcUrl = normalizeJdbcUrl(targetJdbcUrl);
    }

    @Override
    public String supportedType() {
        return "MYSQL";
    }

    @Override
    public Optional<RawRecordView> findRawRecord(String batchId, String recordId) {
        List<RawRecordView> rows = sourceJdbcTemplate.query(
                """
                SELECT record_id, batch_id, source_protocol, raw_line, received_at
                FROM raw_record
                WHERE batch_id = ? AND record_id = ?
                """,
                RAW_ROW_MAPPER,
                batchId, recordId
        );
        return rows.stream().findFirst();
    }

    @Override
    public Optional<ObservationView> findSourceRecord(String batchId, String recordId) {
        List<ObservationView> rows = sourceJdbcTemplate.query(
                """
                SELECT record_id, batch_id, station_id, observation_time, satellite_id,
                       signal_code, pseudorange_m, cn0_dbhz, elevation_deg, timing_error_ns,
                       ingested_at AS persisted_at
                FROM obs_source
                WHERE batch_id = ? AND record_id = ?
                """,
                OBS_ROW_MAPPER,
                batchId, recordId
        );
        return rows.stream().findFirst();
    }

    @Override
    public Optional<ObservationView> findTargetRecord(String batchId, String recordId) {
        List<ObservationView> rows = targetJdbcTemplate.query(
                """
                SELECT record_id, batch_id, station_id, observation_time, satellite_id,
                       signal_code, pseudorange_m, cn0_dbhz, elevation_deg, timing_error_ns,
                       synced_at AS persisted_at
                FROM obs_target
                WHERE batch_id = ? AND record_id = ?
                """,
                OBS_ROW_MAPPER,
                batchId, recordId
        );
        return rows.stream().findFirst();
    }

    @Override
    public List<CollectLogView> findCollectLogs(String batchId, String recordId) {
        return sourceJdbcTemplate.query(
                """
                SELECT log_id, batch_id, record_id, station_id, source_protocol,
                       status, error_code, detail, logged_at
                FROM collect_log
                WHERE batch_id = ? AND record_id = ?
                ORDER BY log_id ASC
                """,
                (rs, rowNum) -> new CollectLogView(
                        rs.getLong("log_id"),
                        rs.getString("batch_id"),
                        rs.getString("record_id"),
                        rs.getString("station_id"),
                        rs.getString("source_protocol"),
                        rs.getString("status"),
                        rs.getString("error_code"),
                        rs.getString("detail"),
                        toLocalDateTime(rs.getTimestamp("logged_at"))
                ),
                batchId, recordId
        );
    }

    @Override
    public List<SyncLogView> findSyncLogs(String batchId, String recordId) {
        return targetJdbcTemplate.query(
                """
                SELECT log_id, task_id, batch_id, record_id, status, error_code, detail, logged_at
                FROM sync_log
                WHERE batch_id = ? AND record_id = ?
                ORDER BY log_id ASC
                """,
                SYNC_LOG_ROW_MAPPER,
                batchId, recordId
        );
    }

    @Override
    public List<CollectLogView> findCollectLogsByBatch(String batchId) {
        return sourceJdbcTemplate.query(
                """
                SELECT log_id, batch_id, record_id, station_id, source_protocol,
                       status, error_code, detail, logged_at
                FROM collect_log
                WHERE batch_id = ?
                ORDER BY log_id ASC
                """,
                COLLECT_LOG_ROW_MAPPER,
                batchId
        );
    }

    @Override
    public List<SyncLogView> findSyncLogsByBatch(String batchId) {
        return targetJdbcTemplate.query(
                """
                SELECT log_id, task_id, batch_id, record_id, status, error_code, detail, logged_at
                FROM sync_log
                WHERE batch_id = ?
                ORDER BY log_id ASC
                """,
                SYNC_LOG_ROW_MAPPER,
                batchId
        );
    }

    @Override
    public List<RawRecordView> findRawRecordsByBatch(String batchId) {
        return sourceJdbcTemplate.query(
                """
                SELECT record_id, batch_id, source_protocol, raw_line, received_at
                FROM raw_record
                WHERE batch_id = ?
                ORDER BY received_at ASC, record_id ASC
                """,
                RAW_ROW_MAPPER,
                batchId
        );
    }

    @Override
    public List<ObservationView> findSourceRecordsByBatch(String batchId) {
        return sourceJdbcTemplate.query(
                """
                SELECT record_id, batch_id, station_id, observation_time, satellite_id,
                       signal_code, pseudorange_m, cn0_dbhz, elevation_deg, timing_error_ns,
                       ingested_at AS persisted_at
                FROM obs_source
                WHERE batch_id = ?
                ORDER BY ingested_at ASC, record_id ASC
                """,
                OBS_ROW_MAPPER,
                batchId
        );
    }

    @Override
    public List<ObservationView> findTargetRecordsByBatch(String batchId) {
        return targetJdbcTemplate.query(
                """
                SELECT record_id, batch_id, station_id, observation_time, satellite_id,
                       signal_code, pseudorange_m, cn0_dbhz, elevation_deg, timing_error_ns,
                       synced_at AS persisted_at
                FROM obs_target
                WHERE batch_id = ?
                ORDER BY synced_at ASC, record_id ASC
                """,
                OBS_ROW_MAPPER,
                batchId
        );
    }

    @Override
    public Optional<String> findLatestBatchId() {
        List<String> rows = sourceJdbcTemplate.query(
                """
                SELECT batch_id
                FROM raw_record
                ORDER BY received_at DESC
                LIMIT 1
                """,
                (rs, rowNum) -> rs.getString("batch_id")
        );
        return rows.stream().findFirst();
    }

    @Override
    public PingResult ping(String role, String endpoint) {
        if (role == null || (!"SOURCE".equalsIgnoreCase(role) && !"TARGET".equalsIgnoreCase(role))) {
            return new PingResult(false, "UNSUPPORTED_ROLE",
                    "MYSQL adapter only supports SOURCE or TARGET role, got: " + role);
        }
        String normalizedEndpoint = normalizeJdbcUrl(endpoint);
        String boundUrl = "TARGET".equalsIgnoreCase(role) ? targetJdbcUrl : sourceJdbcUrl;
        if (!boundUrl.equalsIgnoreCase(normalizedEndpoint)) {
            return new PingResult(false, "EXTERNAL_ENDPOINT_UNBOUND",
                    "Configured endpoint '" + normalizedEndpoint + "' is not bound to built-in "
                            + role.toUpperCase() + " pool ('" + boundUrl
                            + "'). External dynamic JDBC pools are not provisioned in current prototype.");
        }
        try {
            JdbcTemplate tpl = "TARGET".equalsIgnoreCase(role) ? targetJdbcTemplate : sourceJdbcTemplate;
            Integer one = tpl.queryForObject("SELECT 1", Integer.class);
            if (one != null && one == 1) {
                return new PingResult(true, "CONNECTED", "Read-only connection verified via SELECT 1");
            }
            return new PingResult(false, "UNREACHABLE", "Unexpected SELECT 1 response: " + one);
        } catch (Exception ex) {
            return new PingResult(false, "UNREACHABLE",
                    "Failed to ping " + role.toUpperCase() + " datasource: "
                            + ex.getClass().getSimpleName() + ": " + ex.getMessage());
        }
    }

    private static String normalizeJdbcUrl(String url) {
        if (url == null) {
            return "";
        }
        String trimmed = url.trim();
        int q = trimmed.indexOf('?');
        return q >= 0 ? trimmed.substring(0, q) : trimmed;
    }

    private static LocalDateTime toLocalDateTime(Timestamp ts) {
        return ts == null ? null : ts.toLocalDateTime();
    }

    private static final RowMapper<CollectLogView> COLLECT_LOG_ROW_MAPPER = (rs, rowNum) -> new CollectLogView(
            rs.getLong("log_id"),
            rs.getString("batch_id"),
            rs.getString("record_id"),
            rs.getString("station_id"),
            rs.getString("source_protocol"),
            rs.getString("status"),
            rs.getString("error_code"),
            rs.getString("detail"),
            toLocalDateTime(rs.getTimestamp("logged_at"))
    );

    private static final RowMapper<SyncLogView> SYNC_LOG_ROW_MAPPER = (rs, rowNum) -> new SyncLogView(
            rs.getLong("log_id"),
            rs.getString("task_id"),
            rs.getString("batch_id"),
            rs.getString("record_id"),
            rs.getString("status"),
            rs.getString("error_code"),
            rs.getString("detail"),
            toLocalDateTime(rs.getTimestamp("logged_at"))
    );

    private static final RowMapper<RawRecordView> RAW_ROW_MAPPER = (rs, rowNum) -> new RawRecordView(
            rs.getString("record_id"),
            rs.getString("batch_id"),
            rs.getString("source_protocol"),
            rs.getString("raw_line"),
            toLocalDateTime(rs.getTimestamp("received_at"))
    );

    private static final RowMapper<ObservationView> OBS_ROW_MAPPER = (rs, rowNum) -> new ObservationView(
            rs.getString("record_id"),
            rs.getString("batch_id"),
            rs.getString("station_id"),
            toLocalDateTime(rs.getTimestamp("observation_time")),
            rs.getString("satellite_id"),
            rs.getString("signal_code"),
            rs.getBigDecimal("pseudorange_m"),
            rs.getBigDecimal("cn0_dbhz"),
            rs.getBigDecimal("elevation_deg"),
            rs.getBigDecimal("timing_error_ns"),
            toLocalDateTime(rs.getTimestamp("persisted_at"))
    );
}

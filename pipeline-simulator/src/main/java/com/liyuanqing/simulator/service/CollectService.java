package com.liyuanqing.simulator.service;

import com.liyuanqing.simulator.model.FaultConfig;
import com.liyuanqing.simulator.model.SimulatorModels.CollectRecordResult;
import com.liyuanqing.simulator.model.SimulatorModels.CollectRequest;
import com.liyuanqing.simulator.model.SimulatorModels.CollectResponse;
import com.liyuanqing.simulator.model.SimulatorModels.ObservationRecord;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class CollectService {

    private static final String DEFAULT_PROTOCOL = "HTTP_BATCH";

    private final JdbcTemplate sourceJdbcTemplate;
    private final TransactionTemplate sourceTransactionTemplate;
    private final RawLineParser rawLineParser;
    private final FaultConfigService faultConfigService;

    public CollectService(
            @Qualifier("sourceJdbcTemplate") JdbcTemplate sourceJdbcTemplate,
            @Qualifier("sourceTransactionTemplate") TransactionTemplate sourceTransactionTemplate,
            RawLineParser rawLineParser,
            FaultConfigService faultConfigService
    ) {
        this.sourceJdbcTemplate = sourceJdbcTemplate;
        this.sourceTransactionTemplate = sourceTransactionTemplate;
        this.rawLineParser = rawLineParser;
        this.faultConfigService = faultConfigService;
    }

    public CollectResponse collect(CollectRequest request) {
        String batchId = (request.batchId() == null || request.batchId().isBlank())
                ? UUID.randomUUID().toString()
                : request.batchId().trim();
        String protocol = (request.sourceProtocol() == null || request.sourceProtocol().isBlank())
                ? DEFAULT_PROTOCOL
                : request.sourceProtocol().trim();
        List<String> lines = request.rawLines() == null ? List.of() : request.rawLines();
        FaultConfig.CollectFaults collectFaults = faultConfigService.getConfig().collect();

        List<CollectRecordResult> results = new ArrayList<>(lines.size());
        int succeeded = 0;
        int failed = 0;

        for (String rawLine : lines) {
            CollectRecordResult result = processSingleLine(batchId, protocol, rawLine, collectFaults);
            results.add(result);
            if ("SUCCESS".equals(result.status())) {
                succeeded++;
            } else {
                failed++;
            }
        }

        return new CollectResponse(batchId, lines.size(), succeeded, failed, results);
    }

    private CollectRecordResult processSingleLine(
            String batchId,
            String protocol,
            String rawLine,
            FaultConfig.CollectFaults faults
    ) {
        String recordId = UUID.randomUUID().toString();
        String safeRawLine = rawLine == null ? "" : rawLine;
        String stationHint = rawLineParser.extractStationHint(safeRawLine);

        // Transaction 1: persist raw_record independently so evidence is never rolled back.
        sourceTransactionTemplate.executeWithoutResult(status ->
                sourceJdbcTemplate.update(
                        "INSERT INTO raw_record (record_id, batch_id, source_protocol, raw_line) VALUES (?, ?, ?, ?)",
                        recordId, batchId, protocol, safeRawLine
                )
        );

        ObservationRecord parsed;
        try {
            if (faults.failParse() && faults.matchesStation(stationHint)) {
                throw new RawLineParser.RawLineParseException("Injected collect parse failure");
            }
            parsed = rawLineParser.parse(recordId, batchId, safeRawLine);
        } catch (RawLineParser.RawLineParseException ex) {
            writeCollectLog(batchId, recordId, stationHint, protocol, "FAILED", "PARSE_ERROR", ex.getMessage());
            return new CollectRecordResult(recordId, "FAILED", "PARSE_ERROR", ex.getMessage());
        }

        if (faults.failSourceWrite() && faults.matchesStation(parsed.stationId())) {
            String detail = "Injected source database write failure";
            writeCollectLog(batchId, recordId, parsed.stationId(), protocol, "FAILED", "SOURCE_WRITE_ERROR", detail);
            return new CollectRecordResult(recordId, "FAILED", "SOURCE_WRITE_ERROR", detail);
        }

        // Transaction 2: write parsed observation into obs_source independently.
        try {
            sourceTransactionTemplate.executeWithoutResult(status -> insertObsSource(parsed));
        } catch (Exception ex) {
            String detail = truncate("Source write failed: " + ex.getMessage());
            writeCollectLog(batchId, recordId, parsed.stationId(), protocol, "FAILED", "SOURCE_WRITE_ERROR", detail);
            return new CollectRecordResult(recordId, "FAILED", "SOURCE_WRITE_ERROR", detail);
        }

        // Transaction 3: write collect_log independently.
        String okDetail = "Parsed and persisted into obs_source";
        writeCollectLog(batchId, recordId, parsed.stationId(), protocol, "SUCCESS", null, okDetail);
        return new CollectRecordResult(recordId, "SUCCESS", null, okDetail);
    }

    private void insertObsSource(ObservationRecord rec) {
        sourceJdbcTemplate.update(
                """
                INSERT INTO obs_source (
                    record_id, batch_id, station_id, observation_time, satellite_id,
                    signal_code, pseudorange_m, cn0_dbhz, elevation_deg, timing_error_ns
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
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

    private void writeCollectLog(
            String batchId,
            String recordId,
            String stationId,
            String protocol,
            String status,
            String errorCode,
            String detail
    ) {
        sourceTransactionTemplate.executeWithoutResult(tx ->
                sourceJdbcTemplate.update(
                        """
                        INSERT INTO collect_log (
                            batch_id, record_id, station_id, source_protocol, status, error_code, detail
                        ) VALUES (?, ?, ?, ?, ?, ?, ?)
                        """,
                        batchId, recordId, stationId, protocol, status, errorCode, truncate(detail)
                )
        );
    }

    private String truncate(String text) {
        if (text == null) {
            return "";
        }
        return text.length() <= 500 ? text : text.substring(0, 500);
    }
}

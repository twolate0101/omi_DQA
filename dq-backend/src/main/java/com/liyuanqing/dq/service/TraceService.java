package com.liyuanqing.dq.service;

import com.liyuanqing.dq.adapter.ObservationDataAdapter;
import com.liyuanqing.dq.model.TraceModels.CollectLogView;
import com.liyuanqing.dq.model.TraceModels.DiffSummary;
import com.liyuanqing.dq.model.TraceModels.ObservationView;
import com.liyuanqing.dq.model.TraceModels.RawRecordView;
import com.liyuanqing.dq.model.TraceModels.RecordTraceResponse;
import com.liyuanqing.dq.model.TraceModels.SyncLogView;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

@Service
public class TraceService {

    private final ObservationDataAdapter adapter;

    public TraceService(ObservationDataAdapter adapter) {
        this.adapter = adapter;
    }

    public RecordTraceResponse traceRecord(String batchId, String recordId) {
        RawRecordView raw = adapter.findRawRecord(batchId, recordId).orElse(null);
        ObservationView source = adapter.findSourceRecord(batchId, recordId).orElse(null);
        ObservationView target = adapter.findTargetRecord(batchId, recordId).orElse(null);
        List<CollectLogView> collectLogs = adapter.findCollectLogs(batchId, recordId);
        List<SyncLogView> syncLogs = adapter.findSyncLogs(batchId, recordId);

        DiffSummary diffSummary = buildDiffSummary(raw, source, target);
        return new RecordTraceResponse(
                batchId,
                recordId,
                raw,
                source,
                target,
                collectLogs,
                syncLogs,
                diffSummary
        );
    }

    private DiffSummary buildDiffSummary(RawRecordView raw, ObservationView source, ObservationView target) {
        List<String> changedFields = new ArrayList<>();
        if (source != null && target != null) {
            if (!Objects.equals(source.stationId(), target.stationId())) {
                changedFields.add("station_id");
            }
            if (!Objects.equals(source.observationTime(), target.observationTime())) {
                changedFields.add("observation_time");
            }
            if (!Objects.equals(source.satelliteId(), target.satelliteId())) {
                changedFields.add("satellite_id");
            }
            if (!Objects.equals(source.signalCode(), target.signalCode())) {
                changedFields.add("signal_code");
            }
            if (!decimalEquals(source.pseudorangeM(), target.pseudorangeM())) {
                changedFields.add("pseudorange_m");
            }
            if (!decimalEquals(source.cn0Dbhz(), target.cn0Dbhz())) {
                changedFields.add("cn0_dbhz");
            }
            if (!decimalEquals(source.elevationDeg(), target.elevationDeg())) {
                changedFields.add("elevation_deg");
            }
            if (!decimalEquals(source.timingErrorNs(), target.timingErrorNs())) {
                changedFields.add("timing_error_ns");
            }
        }
        return new DiffSummary(raw != null, source != null, target != null, List.copyOf(changedFields));
    }

    private boolean decimalEquals(BigDecimal a, BigDecimal b) {
        if (a == null && b == null) {
            return true;
        }
        if (a == null || b == null) {
            return false;
        }
        return a.compareTo(b) == 0;
    }
}

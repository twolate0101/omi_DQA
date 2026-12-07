package com.liyuanqing.dq.adapter;

import com.liyuanqing.dq.model.TraceModels.CollectLogView;
import com.liyuanqing.dq.model.TraceModels.ObservationView;
import com.liyuanqing.dq.model.TraceModels.RawRecordView;
import com.liyuanqing.dq.model.TraceModels.SyncLogView;

import java.util.List;
import java.util.Optional;

public interface ObservationDataAdapter {

    String supportedType();

    Optional<RawRecordView> findRawRecord(String batchId, String recordId);

    Optional<ObservationView> findSourceRecord(String batchId, String recordId);

    Optional<ObservationView> findTargetRecord(String batchId, String recordId);

    List<CollectLogView> findCollectLogs(String batchId, String recordId);

    List<SyncLogView> findSyncLogs(String batchId, String recordId);

    List<CollectLogView> findCollectLogsByBatch(String batchId);

    List<SyncLogView> findSyncLogsByBatch(String batchId);

    List<RawRecordView> findRawRecordsByBatch(String batchId);

    List<ObservationView> findSourceRecordsByBatch(String batchId);

    List<ObservationView> findTargetRecordsByBatch(String batchId);

    Optional<String> findLatestBatchId();

    PingResult ping(String role, String endpoint);

    record PingResult(boolean reachable, String status, String message) {
    }
}

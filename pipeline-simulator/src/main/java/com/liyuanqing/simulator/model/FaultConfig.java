package com.liyuanqing.simulator.model;

import java.util.List;

public record FaultConfig(
        CollectFaults collect,
        SyncFaults sync
) {
    public FaultConfig {
        collect = collect == null ? CollectFaults.defaults() : collect;
        sync = sync == null ? SyncFaults.defaults() : sync;
    }

    public static FaultConfig defaults() {
        return new FaultConfig(CollectFaults.defaults(), SyncFaults.defaults());
    }

    public record CollectFaults(
            boolean failParse,
            boolean failSourceWrite,
            List<String> targetStationIds
    ) {
        public CollectFaults {
            targetStationIds = targetStationIds == null ? List.of() : List.copyOf(targetStationIds);
        }

        public static CollectFaults defaults() {
            return new CollectFaults(false, false, List.of());
        }

        public boolean matchesStation(String stationId) {
            if (targetStationIds.isEmpty()) {
                return true;
            }
            return stationId != null && targetStationIds.contains(stationId);
        }
    }

    public record SyncFaults(
            boolean targetConnectionFailure,
            List<String> filterDropStationIds,
            List<String> filterDropSignalCodes,
            boolean nullifyObservationTime,
            long syncDelayMs
    ) {
        public SyncFaults {
            filterDropStationIds = filterDropStationIds == null ? List.of() : List.copyOf(filterDropStationIds);
            filterDropSignalCodes = filterDropSignalCodes == null ? List.of() : List.copyOf(filterDropSignalCodes);
            syncDelayMs = Math.max(0L, syncDelayMs);
        }

        public static SyncFaults defaults() {
            return new SyncFaults(false, List.of(), List.of(), false, 0L);
        }
    }
}

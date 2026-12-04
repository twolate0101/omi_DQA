package com.liyuanqing.simulator.controller;

import com.liyuanqing.simulator.model.FaultConfig;
import com.liyuanqing.simulator.model.SimulatorModels.CollectRequest;
import com.liyuanqing.simulator.model.SimulatorModels.CollectResponse;
import com.liyuanqing.simulator.model.SimulatorModels.SyncResponse;
import com.liyuanqing.simulator.service.CollectService;
import com.liyuanqing.simulator.service.FaultConfigService;
import com.liyuanqing.simulator.service.SyncService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/sim")
public class SimulatorController {

    private final CollectService collectService;
    private final SyncService syncService;
    private final FaultConfigService faultConfigService;

    public SimulatorController(
            CollectService collectService,
            SyncService syncService,
            FaultConfigService faultConfigService
    ) {
        this.collectService = collectService;
        this.syncService = syncService;
        this.faultConfigService = faultConfigService;
    }

    @PostMapping("/collect")
    public CollectResponse collect(@RequestBody CollectRequest request) {
        return collectService.collect(request);
    }

    @PostMapping("/sync/{batchId}")
    public SyncResponse sync(@PathVariable String batchId) {
        return syncService.syncBatch(batchId);
    }

    @GetMapping("/faults")
    public FaultConfig getFaults() {
        return faultConfigService.getConfig();
    }

    @PutMapping("/faults")
    public FaultConfig updateFaults(@RequestBody(required = false) FaultConfig config) {
        return faultConfigService.updateConfig(config);
    }

    @PostMapping("/faults/reset")
    public FaultConfig resetFaults() {
        return faultConfigService.reset();
    }
}

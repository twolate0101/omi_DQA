package com.liyuanqing.simulator.service;

import com.liyuanqing.simulator.model.FaultConfig;
import org.springframework.stereotype.Service;

import java.util.concurrent.atomic.AtomicReference;

@Service
public class FaultConfigService {

    private final AtomicReference<FaultConfig> configRef = new AtomicReference<>(FaultConfig.defaults());

    public FaultConfig getConfig() {
        return configRef.get();
    }

    public FaultConfig updateConfig(FaultConfig next) {
        FaultConfig normalized = next == null ? FaultConfig.defaults() : next;
        configRef.set(normalized);
        return normalized;
    }

    public FaultConfig reset() {
        FaultConfig defaults = FaultConfig.defaults();
        configRef.set(defaults);
        return defaults;
    }
}

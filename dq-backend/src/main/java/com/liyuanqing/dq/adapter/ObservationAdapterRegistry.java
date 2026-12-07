package com.liyuanqing.dq.adapter;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Component
public class ObservationAdapterRegistry {

    private final Map<String, ObservationDataAdapter> adapters = new LinkedHashMap<>();

    public ObservationAdapterRegistry(List<ObservationDataAdapter> adapterList) {
        for (ObservationDataAdapter adapter : adapterList) {
            adapters.put(adapter.supportedType().toUpperCase(), adapter);
        }
    }

    public Optional<ObservationDataAdapter> findAdapter(String dsType) {
        if (dsType == null || dsType.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(adapters.get(dsType.trim().toUpperCase()));
    }

    public Set<String> registeredTypes() {
        return Set.copyOf(adapters.keySet());
    }
}

package com.liyuanqing.dq.controller;

import com.liyuanqing.dq.adapter.ObservationAdapterRegistry;
import com.liyuanqing.dq.adapter.ObservationDataAdapter;
import com.liyuanqing.dq.model.Step3Models.DatasourceConfig;
import com.liyuanqing.dq.model.Step3Models.DatasourcePingResponse;
import com.liyuanqing.dq.model.Step3Models.DatasourceUpsertRequest;
import com.liyuanqing.dq.repository.DatasourceRepository;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;
import java.util.Set;

@RestController
@RequestMapping("/api/dq/datasources")
public class DatasourceController {

    private static final Set<String> ALLOWED_ROLES = Set.of("SOURCE", "TARGET", "REALTIME_STREAM");
    private static final Set<String> ALLOWED_TYPES = Set.of("MYSQL", "TDENGINE", "INFLUXDB", "KAFKA", "RABBITMQ");

    private final DatasourceRepository datasourceRepository;
    private final ObservationAdapterRegistry adapterRegistry;

    public DatasourceController(
            DatasourceRepository datasourceRepository,
            ObservationAdapterRegistry adapterRegistry
    ) {
        this.datasourceRepository = datasourceRepository;
        this.adapterRegistry = adapterRegistry;
    }

    @GetMapping
    public List<DatasourceConfig> listDatasources() {
        return datasourceRepository.findAll();
    }

    @GetMapping("/{dsCode}")
    public DatasourceConfig getDatasource(@PathVariable String dsCode) {
        return datasourceRepository.findByCode(dsCode)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Datasource not found: " + dsCode));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public DatasourceConfig createDatasource(@RequestBody DatasourceUpsertRequest req) {
        validate(req, true);
        if (datasourceRepository.findByCode(req.dsCode().trim()).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Datasource code already exists: " + req.dsCode());
        }
        return datasourceRepository.create(req);
    }

    @PutMapping("/{dsCode}")
    public DatasourceConfig updateDatasource(
            @PathVariable String dsCode,
            @RequestBody DatasourceUpsertRequest req
    ) {
        validate(req, false);
        return datasourceRepository.update(dsCode, req)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Datasource not found: " + dsCode));
    }

    @DeleteMapping("/{dsCode}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteDatasource(@PathVariable String dsCode) {
        if (!datasourceRepository.delete(dsCode)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Datasource not found: " + dsCode);
        }
    }

    @PostMapping("/{dsCode}/test")
    public DatasourcePingResponse testConnection(@PathVariable String dsCode) {
        DatasourceConfig ds = datasourceRepository.findByCode(dsCode)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Datasource not found: " + dsCode));

        if (!ds.enabled()) {
            return new DatasourcePingResponse(
                    ds.dsCode(),
                    ds.dsType(),
                    ds.dsRole(),
                    false,
                    "DISABLED",
                    "Datasource '" + ds.dsCode() + "' is disabled; enable it before testing connectivity"
            );
        }

        if (!"SOURCE".equalsIgnoreCase(ds.dsRole()) && !"TARGET".equalsIgnoreCase(ds.dsRole())) {
            return new DatasourcePingResponse(
                    ds.dsCode(),
                    ds.dsType(),
                    ds.dsRole(),
                    false,
                    "UNSUPPORTED_ROLE",
                    "Connectivity ping is only supported for SOURCE/TARGET roles, got: " + ds.dsRole()
            );
        }

        Optional<ObservationDataAdapter> adapterOpt = adapterRegistry.findAdapter(ds.dsType());
        if (adapterOpt.isEmpty()) {
            return new DatasourcePingResponse(
                    ds.dsCode(),
                    ds.dsType(),
                    ds.dsRole(),
                    false,
                    "RESERVED_NOT_CONFIGURED",
                    "No ObservationDataAdapter registered for type '" + ds.dsType()
                            + "' (registered: " + adapterRegistry.registeredTypes()
                            + "). Extension point reserved for future TSDB/MQ integration."
            );
        }

        ObservationDataAdapter.PingResult ping = adapterOpt.get().ping(ds.dsRole(), ds.endpoint());
        return new DatasourcePingResponse(
                ds.dsCode(),
                ds.dsType(),
                ds.dsRole(),
                ping.reachable(),
                ping.status(),
                ping.message()
        );
    }

    private void validate(DatasourceUpsertRequest req, boolean requireCode) {
        if (req == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Request body is required");
        }
        if (requireCode && (req.dsCode() == null || req.dsCode().isBlank())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "dsCode is required");
        }
        if (req.dsName() == null || req.dsName().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "dsName is required");
        }
        if (req.dsRole() == null || !ALLOWED_ROLES.contains(req.dsRole().trim().toUpperCase())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Invalid dsRole: '" + req.dsRole() + "'. Allowed: " + ALLOWED_ROLES);
        }
        if (req.dsType() == null || !ALLOWED_TYPES.contains(req.dsType().trim().toUpperCase())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Invalid dsType: '" + req.dsType() + "'. Allowed: " + ALLOWED_TYPES);
        }
        if (req.endpoint() == null || req.endpoint().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "endpoint is required");
        }
    }
}

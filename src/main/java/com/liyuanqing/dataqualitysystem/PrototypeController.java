package com.liyuanqing.dataqualitysystem;

import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/batches")
class PrototypeController {
    enum SyncMode { NORMAL, CLEAR_TIME, CHANGE_VALUE, FAIL_WRITE, FILTER }
    record Sample(String raw, SyncMode syncMode) {}
    private final PrototypeService service;

    PrototypeController(PrototypeService service) {
        this.service = service;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Map<String, Object> run(@RequestBody List<Sample> samples) {
        if (samples.isEmpty() || samples.size() > 100 || samples.stream().anyMatch(
                s -> s == null || s.raw() == null || s.raw().length() > 2000)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "每批接受 1 至 100 行，每行最多 2000 字符");
        }
        return service.run(samples);
    }

    @PostMapping("/demo")
    @ResponseStatus(HttpStatus.CREATED)
    Map<String, Object> demo() {
        String prefix = "ST01|2026-11-27T16:00:00|C01|";
        return service.run(List.of(new Sample(prefix + "123.5", SyncMode.NORMAL),
                new Sample(prefix + "124", SyncMode.CLEAR_TIME),
                new Sample(prefix + "125", SyncMode.FAIL_WRITE),
                new Sample(prefix + "9999.0", SyncMode.NORMAL)));
    }

    @GetMapping("/{id}")
    Map<String, Object> report(@PathVariable String id) {
        return service.report(id);
    }

    @GetMapping("/{id}/records/{record}")
    Map<String, Object> trace(@PathVariable String id, @PathVariable String record) {
        return service.trace(id, record);
    }
}

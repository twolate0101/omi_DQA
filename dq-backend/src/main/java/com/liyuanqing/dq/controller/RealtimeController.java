package com.liyuanqing.dq.controller;

import com.liyuanqing.dq.model.Step3Models.RealtimeCheckRequest;
import com.liyuanqing.dq.model.Step3Models.RealtimeCheckResponse;
import com.liyuanqing.dq.service.RealtimeCheckService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/dq/realtime")
public class RealtimeController {

    private final RealtimeCheckService realtimeCheckService;

    public RealtimeController(RealtimeCheckService realtimeCheckService) {
        this.realtimeCheckService = realtimeCheckService;
    }

    @PostMapping("/check")
    public RealtimeCheckResponse checkSingleRecord(@RequestBody RealtimeCheckRequest request) {
        if (request == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Request body is required");
        }
        return realtimeCheckService.checkRecord(request);
    }
}

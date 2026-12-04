package com.liyuanqing.dq.controller;

import com.liyuanqing.dq.model.DqModels.DqTask;
import com.liyuanqing.dq.model.DqModels.EnabledToggleRequest;
import com.liyuanqing.dq.model.DqModels.ManualTaskRunRequest;
import com.liyuanqing.dq.model.DqModels.RunReportResponse;
import com.liyuanqing.dq.model.DqModels.TaskUpsertRequest;
import com.liyuanqing.dq.repository.DqMetaRepository;
import com.liyuanqing.dq.service.DqExecutionService;
import com.liyuanqing.dq.service.DqSchedulerService;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/api/dq/tasks")
public class TaskController {

    private final DqMetaRepository metaRepository;
    private final DqExecutionService executionService;
    private final DqSchedulerService schedulerService;

    public TaskController(
            DqMetaRepository metaRepository,
            DqExecutionService executionService,
            DqSchedulerService schedulerService
    ) {
        this.metaRepository = metaRepository;
        this.executionService = executionService;
        this.schedulerService = schedulerService;
    }

    @GetMapping
    public List<DqTask> listTasks() {
        return metaRepository.findAllTasks();
    }

    @GetMapping("/{taskId}")
    public DqTask getTask(@PathVariable long taskId) {
        return metaRepository.findTaskById(taskId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found: " + taskId));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public DqTask createTask(@RequestBody TaskUpsertRequest request) {
        validateTaskRequest(request);
        DqTask created = metaRepository.createTask(request);
        schedulerService.syncTaskSchedule(created);
        return created;
    }

    @PutMapping("/{taskId}")
    public DqTask updateTask(@PathVariable long taskId, @RequestBody TaskUpsertRequest request) {
        validateTaskRequest(request);
        DqTask updated = metaRepository.updateTask(taskId, request)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found: " + taskId));
        schedulerService.syncTaskSchedule(updated);
        return updated;
    }

    @PatchMapping("/{taskId}/enabled")
    public DqTask toggleEnabled(@PathVariable long taskId, @RequestBody EnabledToggleRequest request) {
        DqTask updated = metaRepository.setTaskEnabled(taskId, request.enabled())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found: " + taskId));
        schedulerService.syncTaskSchedule(updated);
        return updated;
    }

    @DeleteMapping("/{taskId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteTask(@PathVariable long taskId) {
        schedulerService.cancelTask(taskId);
        if (!metaRepository.deleteTask(taskId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found: " + taskId);
        }
    }

    @PostMapping("/{taskId}/run")
    public RunReportResponse triggerTask(
            @PathVariable long taskId,
            @RequestBody ManualTaskRunRequest request
    ) {
        if (request == null || request.batchId() == null || request.batchId().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "batchId is required");
        }
        return executionService.runTask(taskId, request.batchId().trim(), "MANUAL");
    }

    private void validateTaskRequest(TaskUpsertRequest req) {
        if (req == null || req.taskName() == null || req.taskName().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "taskName is required");
        }
        if (req.cronExpression() != null && !req.cronExpression().isBlank()) {
            if (!CronExpression.isValidExpression(req.cronExpression().trim())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid cronExpression: " + req.cronExpression());
            }
        }
    }
}

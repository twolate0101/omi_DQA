package com.liyuanqing.dq.service;

import com.liyuanqing.dq.adapter.ObservationDataAdapter;
import com.liyuanqing.dq.model.DqModels.DqTask;
import com.liyuanqing.dq.repository.DqMetaRepository;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.scheduling.support.CronTrigger;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;

@Service
public class DqSchedulerService {

    private static final Logger log = LoggerFactory.getLogger(DqSchedulerService.class);

    private final DqMetaRepository metaRepository;
    private final ObservationDataAdapter observationDataAdapter;
    private final DqExecutionService executionService;

    private final ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
    private final Map<Long, ScheduledFuture<?>> scheduledFutures = new ConcurrentHashMap<>();

    public DqSchedulerService(
            DqMetaRepository metaRepository,
            ObservationDataAdapter observationDataAdapter,
            DqExecutionService executionService
    ) {
        this.metaRepository = metaRepository;
        this.observationDataAdapter = observationDataAdapter;
        this.executionService = executionService;
    }

    @PostConstruct
    public void init() {
        scheduler.setPoolSize(2);
        scheduler.setThreadNamePrefix("dq-cron-");
        scheduler.initialize();

        for (DqTask task : metaRepository.findEnabledScheduledTasks()) {
            syncTaskSchedule(task);
        }
    }

    @PreDestroy
    public void shutdown() {
        for (ScheduledFuture<?> future : scheduledFutures.values()) {
            future.cancel(false);
        }
        scheduledFutures.clear();
        scheduler.shutdown();
    }

    public void syncTaskSchedule(DqTask task) {
        cancelTask(task.taskId());
        if (!task.enabled() || task.cronExpression() == null || task.cronExpression().isBlank()) {
            return;
        }
        CronTrigger trigger = new CronTrigger(task.cronExpression().trim());
        ScheduledFuture<?> future = scheduler.schedule(() -> runScheduledTask(task.taskId()), trigger);
        if (future != null) {
            scheduledFutures.put(task.taskId(), future);
            log.info("Scheduled DQ task {} ({}) with cron '{}'", task.taskId(), task.taskName(), task.cronExpression());
        }
    }

    public void cancelTask(long taskId) {
        ScheduledFuture<?> existing = scheduledFutures.remove(taskId);
        if (existing != null) {
            existing.cancel(false);
        }
    }

    private void runScheduledTask(long taskId) {
        try {
            Optional<String> latestBatchId = observationDataAdapter.findLatestBatchId();
            if (latestBatchId.isEmpty()) {
                return;
            }
            executionService.runTask(taskId, latestBatchId.get(), "SCHEDULED");
        } catch (Exception ex) {
            log.warn("Scheduled execution for task {} failed: {}", taskId, ex.getMessage());
        }
    }
}

package com.liyuanqing.dataqualitysystem;

import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class PrototypeService {
    private final JdbcTemplate db;

    PrototypeService(JdbcTemplate db) {
        this.db = db;
    }

    @Transactional
    public Map<String, Object> run(List<PrototypeController.Sample> samples) {
        String batch = UUID.randomUUID().toString();
        db.update("INSERT INTO dq_batch(batch_id,status) VALUES (?, 'RUNNING')", batch);
        for (var sample : samples) {
            String id = UUID.randomUUID().toString();
            db.update("INSERT INTO dq_raw VALUES (?,?,?)", id, batch, sample.raw());
            if (collect(id, sample.raw())) {
                sync(id, sample.syncMode());
            }
        }
        checkBatch(batch);
        db.update("UPDATE dq_batch SET status='COMPLETED' WHERE batch_id=?", batch);
        return report(batch);
    }

    private boolean collect(String id, String raw) {
        String[] fields = raw.split("\\|", -1);
        try {
            if (fields.length != 4 || fields[0].isBlank() || fields[0].length() > 40
                    || fields[2].isBlank() || fields[2].length() > 40) {
                throw new IllegalArgumentException("字段数量或编号不符合约定");
            }
            LocalDateTime time = fields[1].isEmpty() ? null : LocalDateTime.parse(fields[1]);
            if (time != null && (time.getYear() < 1000 || time.getYear() > 9999 || time.getNano() % 1000 != 0)) {
                throw new IllegalArgumentException("观测时间超出 DATETIME(6) 范围");
            }
            if (!fields[3].matches("[+-]?[0-9]{1,14}(\\.[0-9]{1,6})?")) {
                throw new IllegalArgumentException("观测值需要最多 14 位整数和 6 位小数");
            }
            db.update("INSERT INTO dq_source VALUES (?,?,?,?,?)", id, fields[0], time,
                    fields[2], new BigDecimal(fields[3]));
        } catch (DateTimeException ex) {
            log(id, "COLLECT", "FAILED", "观测时间格式错误");
            return false;
        } catch (IllegalArgumentException ex) {
            log(id, "COLLECT", "FAILED", ex.getMessage());
            return false;
        }
        log(id, "COLLECT", "WRITTEN", "原文解析完成，源端已写入");
        return true;
    }

    private void sync(String id, PrototypeController.SyncMode mode) {
        if (mode == PrototypeController.SyncMode.FAIL_WRITE) {
            log(id, "SYNC", "FAILED", "模拟目标端连接失败");
            return;
        }
        if (mode == PrototypeController.SyncMode.FILTER) {
            log(id, "SYNC", "FILTERED", "模拟同步过滤条件命中");
            return;
        }
        boolean change = mode == PrototypeController.SyncMode.CHANGE_VALUE;
        boolean clear = mode == PrototypeController.SyncMode.CLEAR_TIME;
        db.update("""
                INSERT INTO dq_target
                SELECT record_id,station_id,IF(?,NULL,observation_time),satellite_id,
                       IF(?, IF(observation_value=0,1,0), observation_value)
                FROM dq_source WHERE record_id=?
                """, clear, change, id);
        log(id, "SYNC", "WRITTEN", clear ? "模拟字段转换将观测时间置空" : change ? "模拟转换修改观测值" : "按源端字段写入");
    }

    private void log(String id, String stage, String outcome, String detail) {
        db.update("INSERT INTO dq_log(record_id,stage,outcome,detail) VALUES (?,?,?,?)",
                id, stage, outcome, detail);
    }

    private void checkBatch(String batch) {
        db.update("""
                INSERT INTO dq_check
                SELECT s.record_id,'TARGET_PRESENT',t.record_id IS NOT NULL,
                       IF(t.record_id IS NULL,'同批源端存在，目标端缺失','源目标均存在')
                FROM dq_raw r JOIN dq_source s USING(record_id) LEFT JOIN dq_target t USING(record_id)
                WHERE r.batch_id=?
                """, batch);
        db.update("""
                INSERT INTO dq_check
                SELECT t.record_id,'TIME_PRESENT',t.observation_time IS NOT NULL,
                       IF(t.observation_time IS NULL,'目标端观测时间为空','目标端观测时间存在')
                FROM dq_raw r JOIN dq_target t USING(record_id) WHERE r.batch_id=?
                """, batch);
        db.update("""
                INSERT INTO dq_check
                SELECT r.record_id,'RAW_MARKER',s.observation_value <> 9999 OR SUBSTRING_INDEX(r.raw_line,'|',-1)='9999',
                       CONCAT('原文观测值=',SUBSTRING_INDEX(r.raw_line,'|',-1))
                FROM dq_raw r JOIN dq_source s USING(record_id) WHERE r.batch_id=?
                """, batch);
        db.update("""
                INSERT INTO dq_check (record_id,rule_code,passed,evidence)
                SELECT record_id,'FIELDS_MATCH',differences='',differences FROM (
                    SELECT s.record_id, CONCAT_WS(',',
                        IF(CAST(s.station_id AS BINARY) <=> CAST(t.station_id AS BINARY),NULL,'station_id'),
                        IF(s.observation_time <=> t.observation_time,NULL,'observation_time'),
                        IF(CAST(s.satellite_id AS BINARY) <=> CAST(t.satellite_id AS BINARY),NULL,'satellite_id'),
                        IF(s.observation_value <=> t.observation_value,NULL,'observation_value')
                    ) AS differences
                    FROM dq_raw r JOIN dq_source s USING(record_id) JOIN dq_target t USING(record_id)
                    WHERE r.batch_id=?
                ) compared
                """, batch);
    }

    Map<String, Object> report(String batch) {
        var rows = db.queryForList("SELECT * FROM dq_batch WHERE batch_id=?", batch);
        if (rows.isEmpty()) throw missing();
        var result = new LinkedHashMap<>(rows.getFirst());
        var records = db.queryForList("""
                SELECT r.record_id,l.outcome AS collection_status,l.detail AS collection_detail FROM dq_raw r
                JOIN dq_log l USING(record_id) WHERE r.batch_id=? AND l.stage='COLLECT' ORDER BY l.log_id
                """, batch);
        result.put("records", records);
        var failures = records.stream().filter(r -> "FAILED".equals(r.get("collection_status"))).toList();
        long succeeded = records.stream().filter(r -> "WRITTEN".equals(r.get("collection_status"))).count();
        result.put("collection", Map.of("total", records.size(), "succeeded", succeeded,
                "failed", failures.size(), "failures", failures));
        result.put("rules", db.queryForList("""
                SELECT rule_code,COUNT(*) AS checked,SUM(passed=0) AS failed
                FROM dq_check JOIN dq_raw USING(record_id) WHERE batch_id=? GROUP BY rule_code ORDER BY rule_code
                """, batch));
        result.put("findings", db.queryForList("""
                SELECT record_id,rule_code,evidence FROM dq_check JOIN dq_raw USING(record_id)
                WHERE batch_id=? AND passed=0 ORDER BY rule_code,record_id
                """, batch));
        return result;
    }

    Map<String, Object> trace(String batch, String id) {
        var raw = db.queryForList("SELECT * FROM dq_raw WHERE batch_id=? AND record_id=?", batch, id);
        if (raw.isEmpty()) throw missing();
        var source = db.queryForList("SELECT * FROM dq_source WHERE record_id=?", id);
        var target = db.queryForList("SELECT * FROM dq_target WHERE record_id=?", id);
        var logs = db.queryForList("SELECT * FROM dq_log WHERE record_id=? ORDER BY log_id", id);
        var checks = db.queryForList("SELECT rule_code,CAST(passed AS UNSIGNED) AS passed,evidence FROM dq_check WHERE record_id=?", id);
        var differences = new LinkedHashMap<String, Map<String, Object>>();
        var analysis = new java.util.ArrayList<String>();
        for (var check : checks) {
            if (((Number) check.get("passed")).intValue() != 0) continue;
            String reason = switch (check.get("rule_code").toString()) {
                case "TARGET_PRESENT" -> logs.stream().filter(l -> "SYNC".equals(l.get("stage")))
                        .map(l -> "同步日志 #" + l.get("log_id") + " 记录「" + l.get("detail")
                                + "」。建议核对写入状态及过滤条件后决定是否补采或重试。")
                        .findFirst().orElse("缺少同步日志，无法确定遗漏原因。建议核查本批同步任务。");
                case "TIME_PRESENT" -> !source.isEmpty() && source.getFirst().get("observation_time") != null
                        ? "源端时间存在，目标端为空，可能发生在同步环节。建议核对同步日志与字段映射。"
                        : "源端时间也为空，无法仅凭目标值确定原因。建议核对原文时间及解析日志。";
                case "FIELDS_MATCH" -> {
                    if (source.isEmpty() || target.isEmpty()) yield "当前源端或目标端记录缺失，无法复核字段差异。";
                    for (String field : check.get("evidence").toString().split(",")) {
                        var values = new LinkedHashMap<String, Object>();
                        values.put("source", source.getFirst().get(field));
                        values.put("target", target.getFirst().get(field));
                        differences.put(field, values);
                    }
                    yield "源目标字段存在差异，单凭快照无法确定原因。建议核对字段映射和同步日志。";
                }
                case "RAW_MARKER" -> check.get("evidence") + "，数值等于 9999。建议核对发送端标记的序列化格式。";
                default -> "证据不足，无法确定原因。";
            };
            analysis.add(reason);
        }
        return Map.of("raw", raw.getFirst(), "source", source, "target", target,
                "logs", logs, "checks", checks, "field_differences", differences, "analysis", analysis);
    }

    private ResponseStatusException missing() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "批次或记录不存在");
    }
}

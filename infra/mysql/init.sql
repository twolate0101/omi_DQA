SET NAMES utf8mb4;

CREATE DATABASE IF NOT EXISTS dq_source_db CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE DATABASE IF NOT EXISTS dq_target_db CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE DATABASE IF NOT EXISTS dq_meta_db CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;

GRANT ALL PRIVILEGES ON dq_source_db.* TO 'data_quality'@'%';
GRANT ALL PRIVILEGES ON dq_target_db.* TO 'data_quality'@'%';
GRANT ALL PRIVILEGES ON dq_meta_db.* TO 'data_quality'@'%';
FLUSH PRIVILEGES;

USE dq_source_db;

CREATE TABLE IF NOT EXISTS raw_record (
    record_id CHAR(36) PRIMARY KEY,
    batch_id CHAR(36) NOT NULL,
    source_protocol VARCHAR(32) NOT NULL DEFAULT 'HTTP_BATCH',
    raw_line TEXT NOT NULL,
    received_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    INDEX idx_raw_batch (batch_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS obs_source (
    record_id CHAR(36) PRIMARY KEY,
    batch_id CHAR(36) NOT NULL,
    station_id VARCHAR(16) NULL,
    observation_time DATETIME(6) NULL,
    satellite_id VARCHAR(16) NULL,
    signal_code VARCHAR(16) NULL,
    pseudorange_m DECIMAL(16,3) NULL,
    cn0_dbhz DECIMAL(6,2) NULL,
    elevation_deg DECIMAL(5,2) NULL,
    timing_error_ns DECIMAL(10,3) NULL,
    ingested_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    INDEX idx_obs_source_batch (batch_id),
    INDEX idx_obs_source_station_time (station_id, observation_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS collect_log (
    log_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    batch_id CHAR(36) NOT NULL,
    record_id CHAR(36) NULL,
    station_id VARCHAR(16) NULL,
    source_protocol VARCHAR(32) NOT NULL DEFAULT 'HTTP_BATCH',
    status VARCHAR(24) NOT NULL,
    error_code VARCHAR(40) NULL,
    detail VARCHAR(500) NOT NULL,
    logged_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    INDEX idx_collect_log_batch_record (batch_id, record_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

USE dq_target_db;

CREATE TABLE IF NOT EXISTS obs_target (
    record_id CHAR(36) PRIMARY KEY,
    batch_id CHAR(36) NOT NULL,
    station_id VARCHAR(16) NULL,
    observation_time DATETIME(6) NULL,
    satellite_id VARCHAR(16) NULL,
    signal_code VARCHAR(16) NULL,
    pseudorange_m DECIMAL(16,3) NULL,
    cn0_dbhz DECIMAL(6,2) NULL,
    elevation_deg DECIMAL(5,2) NULL,
    timing_error_ns DECIMAL(10,3) NULL,
    synced_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    INDEX idx_obs_target_batch (batch_id),
    INDEX idx_obs_target_station_time (station_id, observation_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS sync_log (
    log_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    task_id CHAR(36) NOT NULL,
    batch_id CHAR(36) NOT NULL,
    record_id CHAR(36) NULL,
    status VARCHAR(24) NOT NULL,
    error_code VARCHAR(40) NULL,
    detail VARCHAR(500) NOT NULL,
    logged_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    INDEX idx_sync_log_batch_record (batch_id, record_id),
    INDEX idx_sync_log_task (task_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

USE dq_meta_db;

CREATE TABLE IF NOT EXISTS dq_rule (
    rule_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    rule_code VARCHAR(64) NOT NULL UNIQUE,
    rule_name VARCHAR(128) NOT NULL,
    rule_type VARCHAR(32) NOT NULL,
    target_layer VARCHAR(32) NOT NULL,
    dimension VARCHAR(32) NOT NULL DEFAULT 'VALIDITY',
    weight DECIMAL(6,2) NOT NULL DEFAULT 1.00,
    params_json JSON NOT NULL,
    severity VARCHAR(16) NOT NULL DEFAULT 'ERROR',
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    description VARCHAR(500) NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    INDEX idx_dq_rule_type_enabled (rule_type, enabled)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS dq_task (
    task_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    task_name VARCHAR(128) NOT NULL UNIQUE,
    description VARCHAR(500) NULL,
    rule_codes_json JSON NOT NULL,
    sample_mode VARCHAR(16) NOT NULL DEFAULT 'FULL',
    sample_value DECIMAL(10,4) NULL,
    cron_expression VARCHAR(64) NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS dq_task_run (
    run_id CHAR(36) PRIMARY KEY,
    task_id BIGINT NULL,
    batch_id CHAR(36) NOT NULL,
    trigger_type VARCHAR(24) NOT NULL,
    sample_mode VARCHAR(16) NOT NULL DEFAULT 'FULL',
    sample_value DECIMAL(10,4) NULL,
    total_records INT NOT NULL DEFAULT 0,
    sampled_records INT NOT NULL DEFAULT 0,
    status VARCHAR(24) NOT NULL,
    total_rules INT NOT NULL DEFAULT 0,
    passed_rules INT NOT NULL DEFAULT 0,
    failed_rules INT NOT NULL DEFAULT 0,
    quality_score DECIMAL(5,2) NOT NULL DEFAULT 100.00,
    dimension_scores_json JSON NULL,
    started_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    finished_at TIMESTAMP(6) NULL,
    INDEX idx_dq_task_run_batch (batch_id),
    INDEX idx_dq_task_run_task (task_id),
    INDEX idx_dq_task_run_started (started_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS dq_rule_result (
    result_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    run_id CHAR(36) NOT NULL,
    rule_code VARCHAR(64) NOT NULL,
    rule_type VARCHAR(32) NOT NULL,
    passed BOOLEAN NOT NULL,
    checked_count INT NOT NULL DEFAULT 0,
    failed_count INT NOT NULL DEFAULT 0,
    metric_value DECIMAL(10,4) NULL,
    summary VARCHAR(500) NOT NULL,
    INDEX idx_dq_rule_result_run (run_id),
    INDEX idx_dq_rule_result_code (rule_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS dq_anomaly_sample (
    sample_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    run_id CHAR(36) NOT NULL,
    rule_code VARCHAR(64) NOT NULL,
    batch_id CHAR(36) NOT NULL,
    record_id CHAR(36) NULL,
    layer VARCHAR(24) NOT NULL,
    field_name VARCHAR(64) NULL,
    actual_value VARCHAR(500) NULL,
    reason VARCHAR(500) NOT NULL,
    INDEX idx_dq_anomaly_run_rule (run_id, rule_code),
    INDEX idx_dq_anomaly_batch_record (batch_id, record_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT IGNORE INTO dq_rule (rule_code, rule_name, rule_type, target_layer, dimension, weight, params_json, severity, enabled, description) VALUES
(
    'NOT_NULL_CORE',
    '核心标识与观测时间非空校验',
    'NOT_NULL',
    'TARGET',
    'COMPLETENESS',
    1.50,
    '{"fields":["station_id","observation_time","satellite_id","signal_code"]}',
    'ERROR',
    TRUE,
    '校验目标端记录的站点、观测时间、卫星号、信号频点不可为空（覆盖 S2 同步置空场景）'
),
(
    'UNIQUE_OBS_KEY',
    '同批次观测业务主键唯一性校验',
    'UNIQUE_KEY',
    'SOURCE',
    'UNIQUENESS',
    1.00,
    '{"keyFields":["station_id","observation_time","satellite_id","signal_code"]}',
    'WARN',
    TRUE,
    '校验同批次内 (station_id, observation_time, satellite_id, signal_code) 不存在重复冲突（覆盖 S5 场景，多接收机冲突需保留核查）'
),
(
    'REGEX_FORMAT',
    '编码正则与原始报文协议格式校验',
    'REGEX_FORMAT',
    'SOURCE',
    'VALIDITY',
    1.50,
    '{"fieldPatterns":{"station_id":"^[A-Z0-9]{4}$","satellite_id":"^C(0[1-9]|[1-5][0-9]|60)$"},"rawForbiddenPatterns":["(^|,)9999\\\\.0(,|$)"]}',
    'ERROR',
    TRUE,
    '校验站名、北斗卫星号格式规范，并检测原始报文中的异常占位符变体如 9999.0（覆盖 S1 场景）'
),
(
    'ENUM_SIGNAL',
    '北斗观测信号频点枚举校验',
    'ENUM_VALUES',
    'SOURCE',
    'VALIDITY',
    1.00,
    '{"field":"signal_code","allowedValues":["B1I","B3I","B1C","B2a"]}',
    'ERROR',
    TRUE,
    '依据 BD 440027.1-2021 校验必采北斗信号频点枚举值'
),
(
    'RANGE_METRICS',
    '北斗观测指标物理与性能值域校验',
    'RANGE_METRICS',
    'SOURCE',
    'VALIDITY',
    1.00,
    '{"ranges":{"pseudorange_m":{"min":19000000,"max":43000000},"cn0_dbhz":{"min":20,"max":60},"elevation_deg":{"min":0,"max":90},"timing_error_ns":{"min":-20,"max":20}}}',
    'WARN',
    TRUE,
    '依据北斗性能规范 3.0 与观测物理范围校验伪距、载噪比、高度角与授时误差（覆盖 S4 场景，物理波动按 WARN 预警）'
),
(
    'SRC_TGT_DIFF',
    '源端与目标端记录及字段一致性校验',
    'SRC_TGT_DIFF',
    'SOURCE_VS_TARGET',
    'CONSISTENCY',
    2.00,
    '{"compareFields":["station_id","observation_time","satellite_id","signal_code","pseudorange_m","cn0_dbhz","elevation_deg","timing_error_ns"]}',
    'ERROR',
    TRUE,
    '跨库内存比对同批次 obs_source 与 obs_target，检出遗漏、多余或字段篡改（覆盖 S2/S3 场景）'
),
(
    'COMPLETENESS_90',
    '单站批次观测数据完整率校验',
    'COMPLETENESS',
    'SOURCE',
    'COMPLETENESS',
    1.00,
    '{"minElevationDeg":10,"windowSeconds":300,"sampleIntervalSeconds":30,"minRate":0.90}',
    'WARN',
    TRUE,
    '依据 GB/T 39396.1-2020 按站统计高度角 >= 10° 的去重有效历元数 / 理论历元数(windowSeconds/sampleIntervalSeconds)，低于 90% 告警（覆盖 S6 场景）'
);

CREATE TABLE IF NOT EXISTS dq_case_library (
    case_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    case_code VARCHAR(64) NOT NULL UNIQUE,
    title VARCHAR(160) NOT NULL,
    rule_codes_json JSON NOT NULL,
    symptom_pattern VARCHAR(500) NOT NULL,
    root_cause_node VARCHAR(40) NOT NULL,
    root_cause_detail VARCHAR(1000) NOT NULL,
    governance_advice VARCHAR(1000) NOT NULL,
    keywords VARCHAR(500) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS dq_trace_record (
    trace_id CHAR(36) PRIMARY KEY,
    run_id CHAR(36) NULL,
    batch_id CHAR(36) NOT NULL,
    record_id CHAR(36) NULL,
    anomaly_summary VARCHAR(500) NOT NULL,
    root_cause_node VARCHAR(40) NOT NULL,
    conclusion VARCHAR(1000) NOT NULL,
    evidence_refs_json JSON NOT NULL,
    matched_case_codes_json JSON NOT NULL,
    governance_advice VARCHAR(1000) NOT NULL,
    created_by VARCHAR(32) NOT NULL DEFAULT 'MANUAL',
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    INDEX idx_dq_trace_batch (batch_id),
    INDEX idx_dq_trace_run (run_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS dq_datasource (
    ds_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    ds_code VARCHAR(64) NOT NULL UNIQUE,
    ds_name VARCHAR(128) NOT NULL,
    ds_role VARCHAR(32) NOT NULL,
    ds_type VARCHAR(32) NOT NULL,
    endpoint VARCHAR(255) NOT NULL,
    config_json JSON NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    description VARCHAR(500) NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT IGNORE INTO dq_case_library (case_code, title, rule_codes_json, symptom_pattern, root_cause_node, root_cause_detail, governance_advice, keywords) VALUES
(
    'CASE_S1',
    '原始报文协议占位符格式变异（9999 变为 9999.0）',
    '["REGEX_FORMAT"]',
    'raw_line 中约定异常/缺测占位符出现 9999.0 变体，触发 REGEX_FORMAT 告警，同步链路未篡改',
    'SOURCE',
    '上游跟踪站接收机固件或采集协议变更，导致原始报文缺测占位符由整数 9999 漂移为浮点 9999.0',
    '保留 raw_record 原始报文证据，核对对应站点接收机与采集端协议解析规则，禁止静默丢弃',
    '协议变异,9999.0,占位符,raw_line,REGEX_FORMAT,格式漂移'
),
(
    'CASE_S2',
    '同步转换环节导致观测时间字段置空',
    '["NOT_NULL_CORE","SRC_TGT_DIFF"]',
    'obs_source.observation_time 正常，但 obs_target.observation_time 为 NULL，sync_log 出现 TRANSFORMED',
    'SYNC',
    '同步任务的时间格式转换或字段映射逻辑异常，导致写入目标端时 observation_time 被置空',
    '排查同步服务时间字段映射与转换配置，修复后利用幂等 upsert 对受影响批次执行重同步补传',
    '置空,observation_time,NULL,TRANSFORMED,NOT_NULL_CORE,SRC_TGT_DIFF,同步转换'
),
(
    'CASE_S3',
    '同步过滤误杀或目标连接失败导致记录遗漏',
    '["SRC_TGT_DIFF"]',
    'obs_source 存在记录而 obs_target 缺失（MISSING_IN_TARGET），sync_log 出现 FILTERED 或 FAILED',
    'SYNC',
    '同步任务配置了错误的站点/频点过滤条件或目标库连接中断，导致部分源端记录未写入目标端',
    '依据 sync_log 检查过滤规则或目标库连接状态，修复后对缺失批次执行补传校验',
    '遗漏,缺失,MISSING_IN_TARGET,FILTERED,TARGET_CONN_FAILED,SRC_TGT_DIFF,同步丢数'
),
(
    'CASE_S4',
    '跟踪站观测指标物理越界（载噪比过低或授时误差超限）',
    '["RANGE_METRICS"]',
    'cn0_dbhz < 20 或 timing_error_ns 超出 [-20, 20]，且 raw_record 与 obs_source 数值一致',
    'SOURCE',
    '监测站受环境遮挡、多路径干扰或授时发播异常影响，产生真实物理越界观测值，并非同步篡改',
    '标记质量预警并留存原始与源端证据，通知站点运维核查天线与接收机状态，不静默删除记录',
    '越界,cn0_dbhz,timing_error_ns,载噪比,授时误差,RANGE_METRICS,信号质量'
),
(
    'CASE_S5',
    '同站同历元同卫星多组重复冲突上报',
    '["UNIQUE_OBS_KEY"]',
    '同批次内 (station_id, observation_time, satellite_id, signal_code) 出现多条记录，且观测误差存在差异',
    'SOURCE',
    '站点部署多台接收机或上游重传导致同一历元产生多份格式合法但指标不同的观测记录',
    '保留双份数据与采集日志证据，提示人工核查站点接收机与发播台配置，禁止自动删除误差较大记录',
    '重复,冲突,多接收机,UNIQUE_OBS_KEY,同源冲突,duplicate'
),
(
    'CASE_S6A',
    '采集链路断流或拉取超时导致批次完整率低于 90%',
    '["COMPLETENESS_90"]',
    '单站去重历元完整率低于 90%，且 collect_log 中存在 FAILED 或 TIMEOUT 记录',
    'COLLECT',
    '模拟 FTP/TCP 采集链路出现连接超时、断连或解析失败，导致本时段部分观测历元未能入源端',
    '排查对应站点的采集任务网络与解析错误日志，恢复链路后触发历史文件补采',
    '完整率,断流,超时,TIMEOUT,FAILED,COMPLETENESS_90,采集失败'
),
(
    'CASE_S6B',
    '卫星过境或扇区盲区导致的正常观测数据量降',
    '["COMPLETENESS_90"]',
    '单站去重历元完整率低于 90%，但 collect_log 全部为 SUCCESS 且无超时/断连异常',
    'NORMAL_FLUCTUATION',
    '北斗跟踪站受卫星过境几何分布、截止高度角或扇区盲区影响，部分时段可见星偏少属正常物理波动',
    '结合历元分布与站点可见星情况确认，避免将正常量降误报为采集链路故障',
    '完整率,量降,盲区,卫星过境,COMPLETENESS_90,正常波动,误报'
);

INSERT IGNORE INTO dq_datasource (ds_code, ds_name, ds_role, ds_type, endpoint, config_json, enabled, description) VALUES
(
    'BEIDOU_MYSQL_SOURCE',
    '北斗贴源与原文库（MySQL 只读）',
    'SOURCE',
    'MYSQL',
    'jdbc:mysql://localhost:3307/dq_source_db',
    '{"readOnly":true,"tables":["raw_record","obs_source","collect_log"]}',
    TRUE,
    '当前默认启用的源端关系库，通过 sourceDataSource 只读连接池访问'
),
(
    'BEIDOU_MYSQL_TARGET',
    '北斗目标观测与同步日志库（MySQL 只读）',
    'TARGET',
    'MYSQL',
    'jdbc:mysql://localhost:3307/dq_target_db',
    '{"readOnly":true,"tables":["obs_target","sync_log"]}',
    TRUE,
    '当前默认启用的目标端关系库，未来可平滑切换为 TDengine/InfluxDB 时序库实现'
);

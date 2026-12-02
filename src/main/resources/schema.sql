CREATE TABLE IF NOT EXISTS dq_batch (
    batch_id CHAR(36) PRIMARY KEY,
    status VARCHAR(24) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
);
CREATE TABLE IF NOT EXISTS dq_raw (
    record_id CHAR(36) PRIMARY KEY,
    batch_id CHAR(36) NOT NULL,
    raw_line TEXT NOT NULL,
    FOREIGN KEY (batch_id) REFERENCES dq_batch(batch_id)
);
CREATE TABLE IF NOT EXISTS dq_source (
    record_id CHAR(36) PRIMARY KEY,
    station_id VARCHAR(40) NOT NULL,
    observation_time DATETIME(6),
    satellite_id VARCHAR(40) NOT NULL,
    observation_value DECIMAL(20,6) NOT NULL,
    FOREIGN KEY (record_id) REFERENCES dq_raw(record_id)
);
CREATE TABLE IF NOT EXISTS dq_target LIKE dq_source;
CREATE TABLE IF NOT EXISTS dq_log (
    log_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    record_id CHAR(36) NOT NULL,
    logged_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    stage VARCHAR(20) NOT NULL,
    outcome VARCHAR(24) NOT NULL,
    detail VARCHAR(255) NOT NULL,
    FOREIGN KEY (record_id) REFERENCES dq_raw(record_id)
);
CREATE TABLE IF NOT EXISTS dq_check (
    record_id CHAR(36) NOT NULL,
    rule_code VARCHAR(40) NOT NULL,
    passed BOOLEAN NOT NULL,
    evidence VARCHAR(255) NOT NULL,
    PRIMARY KEY(record_id, rule_code),
    FOREIGN KEY (record_id) REFERENCES dq_raw(record_id)
);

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

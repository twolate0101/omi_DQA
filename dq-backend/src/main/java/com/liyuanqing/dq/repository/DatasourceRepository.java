package com.liyuanqing.dq.repository;

import com.liyuanqing.dq.config.JsonHelper;
import com.liyuanqing.dq.model.Step3Models.DatasourceConfig;
import com.liyuanqing.dq.model.Step3Models.DatasourceUpsertRequest;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class DatasourceRepository {

    private final JdbcTemplate metaJdbcTemplate;
    private final JsonHelper jsonHelper;

    public DatasourceRepository(
            @Qualifier("metaJdbcTemplate") JdbcTemplate metaJdbcTemplate,
            JsonHelper jsonHelper
    ) {
        this.metaJdbcTemplate = metaJdbcTemplate;
        this.jsonHelper = jsonHelper;
    }

    public List<DatasourceConfig> findAll() {
        return metaJdbcTemplate.query("SELECT * FROM dq_datasource ORDER BY ds_id ASC", rowMapper());
    }

    public Optional<DatasourceConfig> findByCode(String dsCode) {
        List<DatasourceConfig> rows = metaJdbcTemplate.query(
                "SELECT * FROM dq_datasource WHERE ds_code = ?",
                rowMapper(),
                dsCode
        );
        return rows.stream().findFirst();
    }

    public DatasourceConfig create(DatasourceUpsertRequest req) {
        String cfgJson = jsonHelper.toJson(req.config() == null ? Map.of() : req.config());
        boolean enabled = req.enabled() == null || req.enabled();
        metaJdbcTemplate.update(
                """
                INSERT INTO dq_datasource (
                    ds_code, ds_name, ds_role, ds_type, endpoint, config_json, enabled, description
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                req.dsCode().trim(),
                req.dsName().trim(),
                req.dsRole().trim().toUpperCase(),
                req.dsType().trim().toUpperCase(),
                req.endpoint().trim(),
                cfgJson,
                enabled,
                req.description()
        );
        return findByCode(req.dsCode().trim()).orElseThrow();
    }

    public Optional<DatasourceConfig> update(String dsCode, DatasourceUpsertRequest req) {
        String cfgJson = jsonHelper.toJson(req.config() == null ? Map.of() : req.config());
        boolean enabled = req.enabled() == null || req.enabled();
        int updated = metaJdbcTemplate.update(
                """
                UPDATE dq_datasource
                SET ds_name = ?, ds_role = ?, ds_type = ?, endpoint = ?,
                    config_json = ?, enabled = ?, description = ?
                WHERE ds_code = ?
                """,
                req.dsName().trim(),
                req.dsRole().trim().toUpperCase(),
                req.dsType().trim().toUpperCase(),
                req.endpoint().trim(),
                cfgJson,
                enabled,
                req.description(),
                dsCode
        );
        return updated == 0 ? Optional.empty() : findByCode(dsCode);
    }

    public boolean delete(String dsCode) {
        return metaJdbcTemplate.update("DELETE FROM dq_datasource WHERE ds_code = ?", dsCode) > 0;
    }

    private RowMapper<DatasourceConfig> rowMapper() {
        return (rs, rowNum) -> new DatasourceConfig(
                rs.getLong("ds_id"),
                rs.getString("ds_code"),
                rs.getString("ds_name"),
                rs.getString("ds_role"),
                rs.getString("ds_type"),
                rs.getString("endpoint"),
                jsonHelper.readMap(rs.getString("config_json")),
                rs.getBoolean("enabled"),
                rs.getString("description"),
                toLocalDateTime(rs.getTimestamp("created_at")),
                toLocalDateTime(rs.getTimestamp("updated_at"))
        );
    }

    private static LocalDateTime toLocalDateTime(Timestamp ts) {
        return ts == null ? null : ts.toLocalDateTime();
    }
}

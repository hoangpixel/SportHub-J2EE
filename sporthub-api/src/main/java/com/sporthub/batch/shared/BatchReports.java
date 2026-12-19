package com.sporthub.batch.shared;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public final class BatchReports {
    private final JdbcTemplate jdbc;

    public BatchReports(javax.sql.DataSource ds) {
        jdbc = new JdbcTemplate(ds);
    }

    public void record(long execution, int row, String outcome, String code) {
        if (row < 2
                || !Set.of("SUCCESS", "REJECTED", "UNRESOLVED").contains(outcome)
                || !code.matches("[A-Z_]{1,80}"))
            throw new IllegalArgumentException("INVALID_REPORT");
        jdbc.update(
                "INSERT INTO sporthub_batch_row_reports(execution_id,csv_row_number,outcome,code) VALUES(?,?,?,?)",
                execution,
                row,
                outcome,
                code);
    }

    public List<Map<String, Object>> rows(long execution) {
        return jdbc.queryForList(
                "SELECT csv_row_number AS rowNumber,outcome,code FROM sporthub_batch_row_reports WHERE execution_id=? ORDER BY csv_row_number",
                execution);
    }

    public Map<String, Long> counts(long execution) {
        var result = new HashMap<String, Long>();
        for (var row :
                jdbc.queryForList(
                        "SELECT outcome,COUNT(*) AS total FROM sporthub_batch_row_reports WHERE execution_id=? GROUP BY outcome",
                        execution))
            result.put(row.get("outcome").toString(), ((Number) row.get("total")).longValue());
        return result;
    }

    public void unresolvedIfAbsent(long execution, int row) {
        if (row >= 2
                && jdbc.queryForObject(
                                "SELECT COUNT(*) FROM sporthub_batch_row_reports WHERE execution_id=? AND csv_row_number=?",
                                Long.class,
                                execution,
                                row)
                        == 0) record(execution, row, "UNRESOLVED", "ROW_STOPPED_RECONCILE");
    }

    public void expire() {
        jdbc.update(
                "DELETE FROM sporthub_batch_artifacts WHERE expires_at<?",
                java.sql.Timestamp.from(java.time.Instant.now()));
    }
}

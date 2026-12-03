package bntu.dao;

import bntu.dto.ReportRows;
import bntu.model.RequestStatus;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

public final class JdbcReportDao implements ReportDao {
    private final JdbcDatabase database;

    public JdbcReportDao(JdbcDatabase database) {
        this.database = database;
    }

    @Override
    public ReportRows readAll() {
        return database.transaction(connection -> {
            connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            return new ReportRows(byStatus(connection), byCategory(connection), byBuilding(connection));
        });
    }

    private List<ReportRows.StatusRow> byStatus(Connection connection) throws SQLException {
        String sql = """
                SELECT status, COUNT(*) AS total,
                       SUM(CASE WHEN overdue THEN 1 ELSE 0 END) AS overdue
                FROM dispatch_requests
                GROUP BY status
                ORDER BY status
                """;

        List<ReportRows.StatusRow> result = new ArrayList<>();
        try (var statement = connection.prepareStatement(sql);
             var rows = statement.executeQuery()) {
            while (rows.next()) {
                result.add(new ReportRows.StatusRow(RequestStatus.valueOf(rows.getString("status")),
                        rows.getLong("total"), rows.getLong("overdue")));
            }
        }
        return List.copyOf(result);
    }

    private List<ReportRows.CategoryRow> byCategory(Connection connection) throws SQLException {
        String sql = """
                SELECT c.name, COUNT(r.id) AS total,
                       SUM(CASE WHEN r.overdue THEN 1 ELSE 0 END) AS overdue,
                       CAST(AVG(CASE WHEN r.status = ?
                                     THEN DATEDIFF('MINUTE', r.created_at, r.closed_at) / 60.0
                                END) AS DECIMAL(14, 1)) AS avg_hours
                FROM issue_categories c
                LEFT JOIN dispatch_requests r ON r.category_id = c.id
                GROUP BY c.id, c.name
                ORDER BY total DESC, c.name
                """;

        List<ReportRows.CategoryRow> result = new ArrayList<>();
        try (var statement = connection.prepareStatement(sql)) {
            statement.setString(1, RequestStatus.RESOLVED.name());
            try (var rows = statement.executeQuery()) {
                while (rows.next()) {
                    result.add(new ReportRows.CategoryRow(rows.getString("name"), rows.getLong("total"),
                            rows.getLong("overdue"), rows.getBigDecimal("avg_hours")));
                }
            }
        }
        return List.copyOf(result);
    }

    private List<ReportRows.BuildingRow> byBuilding(Connection connection) throws SQLException {
        String sql = """
                SELECT b.street || ', ' || b.house_number AS address, COUNT(r.id) AS total,
                       SUM(CASE WHEN r.closed_at IS NULL THEN 1 ELSE 0 END) AS open_count,
                       SUM(CASE WHEN r.overdue THEN 1 ELSE 0 END) AS overdue
                FROM buildings b
                LEFT JOIN dispatch_requests r ON r.building_id = b.id
                GROUP BY b.id, b.street, b.house_number
                HAVING COUNT(r.id) >= 1
                ORDER BY total DESC, address
                """;

        List<ReportRows.BuildingRow> result = new ArrayList<>();
        try (var statement = connection.prepareStatement(sql);
             var rows = statement.executeQuery()) {
            while (rows.next()) {
                result.add(new ReportRows.BuildingRow(rows.getString("address"), rows.getLong("total"),
                        rows.getLong("open_count"), rows.getLong("overdue")));
            }
        }
        return List.copyOf(result);
    }
}

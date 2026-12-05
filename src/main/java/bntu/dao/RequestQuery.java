package bntu.dao;

import bntu.dto.RequestFilter;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class RequestQuery {
    static final String FROM = """
             FROM dispatch_requests r
             JOIN buildings b ON b.id = r.building_id
             JOIN issue_categories c ON c.id = r.category_id
             JOIN staff_users u ON u.id = r.created_by
            """;

    static final String COLUMNS = """
            SELECT r.id, r.building_id, b.street, b.house_number, r.apartment,
                   r.category_id, c.name AS category, c.response_hours, r.description, r.status,
                   u.display_name AS created_by, r.created_at, r.due_at, r.closed_at, r.overdue, r.version
            """;

    private final List<String> conditions = new ArrayList<>();
    private final List<Object> parameters = new ArrayList<>();
    private final RequestFilter filter;

    RequestQuery(RequestFilter filter) {
        this.filter = filter;
        if (filter.search() != null && !filter.search().isBlank()) {
            String search = "%" + escapeLike(filter.search().toLowerCase(Locale.ROOT)) + "%";
            add("""
                    (LOWER(b.street || ' ' || b.house_number || ' ' || r.apartment) LIKE ? ESCAPE '!'
                     OR LOWER(r.description) LIKE ? ESCAPE '!'
                     OR LOWER(c.name) LIKE ? ESCAPE '!'
                     OR LOWER(b.street || ', ' || b.house_number || ', кв. ' || r.apartment) LIKE ? ESCAPE '!')
                    """, search, search, search, search);
        }
        if (filter.status() != null) {
            add("r.status = ?", filter.status().name());
        }
        if (filter.buildingId() != null) {
            add("r.building_id = ?", filter.buildingId());
        }
        if (filter.categoryId() != null) {
            add("r.category_id = ?", filter.categoryId());
        }
        if (filter.overdueOnly()) {
            add("r.overdue = ?", true);
        }
    }

    PreparedStatement count(Connection connection) throws SQLException {
        return prepare(connection, "SELECT COUNT(*)" + FROM + where(), parameters);
    }

    PreparedStatement page(Connection connection) throws SQLException {
        String sortColumn = switch (filter.sort()) {
            case NEWEST -> "r.created_at DESC, r.id DESC";
            case OLDEST -> "r.created_at, r.id";
            case DUE -> "r.due_at, r.id";
            case ADDRESS -> "b.street, b.house_number, r.apartment, r.id";
        };

        List<Object> pageParameters = new ArrayList<>(parameters);
        pageParameters.add(filter.pageSize());
        pageParameters.add((filter.page() - 1L) * filter.pageSize());
        String sql = COLUMNS + FROM + where() + " ORDER BY " + sortColumn + " LIMIT ? OFFSET ?";
        return prepare(connection, sql, pageParameters);
    }

    private void add(String condition, Object... values) {
        conditions.add(condition.strip());
        parameters.addAll(List.of(values));
    }

    private String where() {
        return conditions.isEmpty() ? "" : " WHERE " + String.join(" AND ", conditions);
    }

    private static PreparedStatement prepare(Connection connection, String sql, List<Object> values)
            throws SQLException {
        PreparedStatement statement = connection.prepareStatement(sql);
        try {
            for (int i = 0; i < values.size(); i++) {
                statement.setObject(i + 1, values.get(i));
            }
            return statement;
        } catch (SQLException e) {
            try {
                statement.close();
            } catch (SQLException closeError) {
                e.addSuppressed(closeError);
            }
            throw e;
        }
    }

    private static String escapeLike(String search) {
        return search.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }
}

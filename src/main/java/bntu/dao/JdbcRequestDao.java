package bntu.dao;

import bntu.dto.RequestFilter;
import bntu.dto.RequestPage;
import bntu.exception.ConflictException;
import bntu.exception.EntityNotFoundException;
import bntu.model.Building;
import bntu.model.DispatchRequest;
import bntu.model.EventType;
import bntu.model.IssueCategory;
import bntu.model.RequestEvent;
import bntu.model.RequestFields;
import bntu.model.RequestStatus;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class JdbcRequestDao implements RequestDao {
    private final JdbcDatabase database;

    public JdbcRequestDao(JdbcDatabase database) {
        this.database = database;
    }

    @Override
    public RequestPage findPage(RequestFilter filter) {
        RequestQuery query = new RequestQuery(filter);
        return database.transaction(connection -> {
            // Число результатов и сама страница читаются из одного снимка данных.
            connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            long total;
            try (var count = query.count(connection);
                 var rows = count.executeQuery()) {
                rows.next();
                total = rows.getLong(1);
            }

            List<DispatchRequest> items = new ArrayList<>();
            try (var statement = query.page(connection);
                 var rows = statement.executeQuery()) {
                while (rows.next()) {
                    items.add(readRequest(rows));
                }
            }
            return new RequestPage(List.copyOf(items), total, filter.page(), filter.pageSize());
        });
    }

    @Override
    public Optional<DispatchRequest> find(long id) {
        return database.read(connection -> {
            try (var statement = connection.prepareStatement(RequestQuery.COLUMNS + RequestQuery.FROM
                    + " WHERE r.id = ?")) {
                statement.setLong(1, id);
                try (var rows = statement.executeQuery()) {
                    return rows.next() ? Optional.of(readRequest(rows)) : Optional.empty();
                }
            }
        });
    }

    @Override
    public List<RequestEvent> events(long id) {
        String sql = """
                SELECT e.event_type, u.display_name, e.from_status, e.to_status, e.happened_at
                FROM request_events e
                LEFT JOIN staff_users u ON u.id = e.author_id
                WHERE e.request_id = ?
                ORDER BY e.happened_at DESC, e.id DESC
                """;

        return database.read(connection -> {
            List<RequestEvent> events = new ArrayList<>();
            try (var statement = connection.prepareStatement(sql)) {
                statement.setLong(1, id);
                try (var rows = statement.executeQuery()) {
                    while (rows.next()) {
                        events.add(new RequestEvent(EventType.valueOf(rows.getString("event_type")),
                                rows.getString("display_name"), status(rows.getString("from_status")),
                                status(rows.getString("to_status")),
                                rows.getObject("happened_at", LocalDateTime.class)));
                    }
                }
            }
            return List.copyOf(events);
        });
    }

    @Override
    public long create(RequestFields fields, long actorId, LocalDateTime now) {
        String sql = """
                INSERT INTO dispatch_requests (building_id, apartment, category_id, description,
                                               due_at, status, created_by, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """;

        return database.transaction(connection -> {
            long id;
            try (var statement = connection.prepareStatement(sql, new String[]{"ID"})) {
                bindFields(statement, fields);
                statement.setString(6, RequestStatus.NEW.name());
                statement.setLong(7, actorId);
                statement.setObject(8, now);
                statement.executeUpdate();
                try (var keys = statement.getGeneratedKeys()) {
                    if (!keys.next()) {
                        throw new SQLException("База данных не вернула номер заявки.");
                    }
                    id = keys.getLong(1);
                }
            }

            insertEvent(connection, id, actorId, EventType.CREATED, null, RequestStatus.NEW, now);
            return id;
        });
    }

    @Override
    public void update(long id, long version, RequestFields fields, boolean overdue,
                       long actorId, LocalDateTime now) {
        String sql = """
                UPDATE dispatch_requests
                SET building_id = ?, apartment = ?, category_id = ?, description = ?, due_at = ?,
                    overdue = ?, version = version + 1
                WHERE id = ?
                """;

        database.transaction(connection -> {
            LockedRequest old = lockRequest(connection, id, version);
            try (var statement = connection.prepareStatement(sql)) {
                bindFields(statement, fields);
                statement.setBoolean(6, overdue);
                statement.setLong(7, id);
                statement.executeUpdate();
            }
            insertEvent(connection, id, actorId, EventType.EDITED, null, null, now);
            if (overdue && !old.overdue()) {
                insertEvent(connection, id, null, EventType.OVERDUE, null, null, now);
            }
            return null;
        });
    }

    @Override
    public void changeStatus(long id, long version, RequestStatus status, LocalDateTime closedAt,
                             boolean deadlinePassed, long actorId, LocalDateTime now) {
        String sql = """
                UPDATE dispatch_requests
                SET status = ?, closed_at = ?, overdue = ?, version = version + 1
                WHERE id = ?
                """;

        database.transaction(connection -> {
            LockedRequest old = lockRequest(connection, id, version);
            try (var statement = connection.prepareStatement(sql)) {
                statement.setString(1, status.name());
                statement.setObject(2, closedAt, Types.TIMESTAMP);
                statement.setBoolean(3, closedAt == null && deadlinePassed);
                statement.setLong(4, id);
                statement.executeUpdate();
            }
            if (deadlinePassed && !old.overdue()) {
                insertEvent(connection, id, null, EventType.OVERDUE, null, null, now);
            }
            insertEvent(connection, id, actorId, EventType.STATUS_CHANGED, old.status(), status, now);
            return null;
        });
    }

    @Override
    public void delete(long id, long version) {
        database.transaction(connection -> {
            lockRequest(connection, id, version);
            try (var statement = connection.prepareStatement("DELETE FROM dispatch_requests WHERE id = ?")) {
                statement.setLong(1, id);
                statement.executeUpdate();
            }
            return null;
        });
    }

    @Override
    public int markOverdue(LocalDateTime now) {
        String expired = """
                SELECT id FROM dispatch_requests
                WHERE closed_at IS NULL AND overdue = FALSE AND due_at < ?
                ORDER BY id
                FOR UPDATE
                """;

        return database.transaction(connection -> {
            List<Long> ids = new ArrayList<>();
            try (var statement = connection.prepareStatement(expired)) {
                statement.setObject(1, now);
                try (var rows = statement.executeQuery()) {
                    while (rows.next()) {
                        ids.add(rows.getLong("id"));
                    }
                }
            }

            if (!ids.isEmpty()) {
                try (var statement = connection.prepareStatement("""
                        UPDATE dispatch_requests SET overdue = TRUE, version = version + 1 WHERE id = ?
                        """)) {
                    for (long id : ids) {
                        statement.setLong(1, id);
                        statement.executeUpdate();
                        insertEvent(connection, id, null, EventType.OVERDUE, null, null, now);
                    }
                }
            }
            return ids.size();
        });
    }

    private static LockedRequest lockRequest(Connection connection, long id, long version) throws SQLException {
        String sql = "SELECT status, overdue, version FROM dispatch_requests WHERE id = ? FOR UPDATE";
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, id);
            try (var rows = statement.executeQuery()) {
                if (!rows.next()) {
                    throw new EntityNotFoundException("Заявка №" + id + " не найдена.");
                }
                if (rows.getLong("version") != version) {
                    throw new ConflictException("Заявка уже изменилась. Откройте её заново.");
                }
                return new LockedRequest(status(rows.getString("status")), rows.getBoolean("overdue"));
            }
        }
    }

    private static void bindFields(PreparedStatement statement, RequestFields fields) throws SQLException {
        statement.setLong(1, fields.buildingId());
        statement.setInt(2, fields.apartment());
        statement.setLong(3, fields.categoryId());
        statement.setString(4, fields.description());
        statement.setObject(5, fields.dueAt());
    }

    private static void insertEvent(Connection connection, long requestId, Long authorId,
                                    EventType event, RequestStatus from, RequestStatus to,
                                    LocalDateTime happenedAt) throws SQLException {
        String sql = """
                INSERT INTO request_events (request_id, author_id, event_type, from_status, to_status, happened_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, requestId);
            statement.setObject(2, authorId, Types.BIGINT);
            statement.setString(3, event.name());
            statement.setString(4, from == null ? null : from.name());
            statement.setString(5, to == null ? null : to.name());
            statement.setObject(6, happenedAt);
            statement.executeUpdate();
        }
    }

    private static DispatchRequest readRequest(ResultSet row) throws SQLException {
        Building building = new Building(row.getLong("building_id"), row.getString("street"),
                row.getString("house_number"));
        IssueCategory category = new IssueCategory(row.getLong("category_id"), row.getString("category"),
                row.getInt("response_hours"));
        return new DispatchRequest(row.getLong("id"), building, row.getInt("apartment"), category,
                row.getString("description"), status(row.getString("status")), row.getString("created_by"),
                row.getObject("created_at", LocalDateTime.class), row.getObject("due_at", LocalDateTime.class),
                row.getObject("closed_at", LocalDateTime.class), row.getBoolean("overdue"), row.getLong("version"));
    }

    private static RequestStatus status(String name) {
        return name == null ? null : RequestStatus.valueOf(name);
    }

    private record LockedRequest(RequestStatus status, boolean overdue) {
    }
}

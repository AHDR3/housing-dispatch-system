package bntu.dao;

import bntu.dto.Catalog;
import bntu.model.Building;
import bntu.model.IssueCategory;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class JdbcCatalogDao implements CatalogDao {
    private final JdbcDatabase database;

    public JdbcCatalogDao(JdbcDatabase database) {
        this.database = database;
    }

    @Override
    public Catalog getCatalog() {
        return database.read(connection -> {
            List<Building> buildings = new ArrayList<>();
            try (var statement = connection.prepareStatement("""
                    SELECT id, street, house_number FROM buildings ORDER BY street, house_number
                    """);
                 var rows = statement.executeQuery()) {
                while (rows.next()) {
                    buildings.add(new Building(rows.getLong("id"), rows.getString("street"),
                            rows.getString("house_number")));
                }
            }

            List<IssueCategory> categories = new ArrayList<>();
            try (var statement = connection.prepareStatement("""
                    SELECT id, name, response_hours FROM issue_categories ORDER BY id
                    """);
                 var rows = statement.executeQuery()) {
                while (rows.next()) {
                    categories.add(category(rows));
                }
            }
            return new Catalog(List.copyOf(buildings), List.copyOf(categories));
        });
    }

    @Override
    public boolean buildingExists(long id) {
        return database.read(connection -> {
            try (var statement = connection.prepareStatement("SELECT id FROM buildings WHERE id = ?")) {
                statement.setLong(1, id);
                try (var rows = statement.executeQuery()) {
                    return rows.next();
                }
            }
        });
    }

    @Override
    public Optional<IssueCategory> findCategory(long id) {
        return database.read(connection -> {
            try (var statement = connection.prepareStatement("""
                    SELECT id, name, response_hours FROM issue_categories WHERE id = ?
                    """)) {
                statement.setLong(1, id);
                try (var rows = statement.executeQuery()) {
                    return rows.next() ? Optional.of(category(rows)) : Optional.empty();
                }
            }
        });
    }

    private static IssueCategory category(ResultSet row) throws SQLException {
        return new IssueCategory(row.getLong("id"), row.getString("name"), row.getInt("response_hours"));
    }
}

package bntu.dao;

import bntu.dto.Actor;
import bntu.model.Role;
import bntu.model.UserAccount;

import java.util.Optional;

public final class JdbcUserDao implements UserDao {
    private final JdbcDatabase database;

    public JdbcUserDao(JdbcDatabase database) {
        this.database = database;
    }

    @Override
    public Optional<UserAccount> findByLogin(String login) {
        String sql = """
                SELECT id, login, display_name, role, password_salt, password_hash
                FROM staff_users WHERE login = ?
                """;

        return database.read(connection -> {
            try (var statement = connection.prepareStatement(sql)) {
                statement.setString(1, login);
                try (var rows = statement.executeQuery()) {
                    if (!rows.next()) {
                        return Optional.empty();
                    }

                    Actor actor = new Actor(rows.getLong("id"), rows.getString("login"),
                            rows.getString("display_name"), Role.valueOf(rows.getString("role")));
                    return Optional.of(new UserAccount(actor, rows.getBytes("password_salt"),
                            rows.getBytes("password_hash")));
                }
            }
        });
    }
}

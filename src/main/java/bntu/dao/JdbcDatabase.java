package bntu.dao;

import bntu.exception.DataAccessException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

public final class JdbcDatabase {
    private final String url;
    private final String user;
    private final String password;

    public JdbcDatabase(Path databasePath, String user, String password) throws IOException {
        Path path = databasePath.toAbsolutePath().normalize();
        if (path.getFileName() == null || path.toString().contains(";")) {
            throw new IllegalArgumentException("db.path должен содержать путь к файлу базы H2 без расширения.");
        }
        Files.createDirectories(path.getParent());

        this.url = "jdbc:h2:file:" + path.toString().replace('\\', '/');
        this.user = user;
        this.password = password;
    }

    <T> T read(SqlWork<T> work) {
        try (Connection connection = DriverManager.getConnection(url, user, password)) {
            return work.execute(connection);
        } catch (SQLException e) {
            throw new DataAccessException("Не удалось выполнить запрос к базе данных.", e);
        }
    }

    <T> T transaction(SqlWork<T> work) {
        return read(connection -> {
            connection.setAutoCommit(false);
            Throwable failure = null;
            try {
                T result = work.execute(connection);
                connection.commit();
                return result;
            } catch (SQLException | RuntimeException | Error e) {
                failure = e;
                try {
                    connection.rollback();
                } catch (SQLException rollbackError) {
                    e.addSuppressed(rollbackError);
                }
                throw e;
            } finally {
                try {
                    connection.setAutoCommit(true);
                } catch (SQLException restoreError) {
                    if (failure == null) {
                        throw restoreError;
                    }
                    failure.addSuppressed(restoreError);
                }
            }
        });
    }

    @FunctionalInterface
    interface SqlWork<T> {
        T execute(Connection connection) throws SQLException;
    }
}

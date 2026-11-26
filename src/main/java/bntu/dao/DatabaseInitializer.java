package bntu.dao;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;

public final class DatabaseInitializer {
    private final JdbcDatabase database;

    public DatabaseInitializer(JdbcDatabase database) {
        this.database = database;
    }

    public void initialize() throws IOException {
        String schema = readScript("/schema.sql");
        String data = readScript("/data.sql");
        database.read(connection -> {
            runScript(connection, schema);
            return null;
        });
        database.transaction(connection -> {
            try (var statement = connection.prepareStatement("SELECT id FROM staff_users FETCH FIRST 1 ROW ONLY");
                 var rows = statement.executeQuery()) {
                if (rows.next()) {
                    return null;
                }
            }
            runScript(connection, data);
            return null;
        });
    }

    private static String readScript(String resource) throws IOException {
        try (var stream = DatabaseInitializer.class.getResourceAsStream(resource)) {
            if (stream == null) {
                throw new IOException("Не найден ресурс " + resource);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static void runScript(Connection connection, String script) throws SQLException {
        // В schema.sql и data.sql точка с запятой используется только в конце команды.
        for (String command : script.split(";")) {
            if (!command.isBlank()) {
                try (var statement = connection.prepareStatement(command)) {
                    statement.execute();
                }
            }
        }
    }
}

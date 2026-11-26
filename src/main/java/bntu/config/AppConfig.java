package bntu.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Properties;

public record AppConfig(int port, int workers, Path databasePath, String databaseUser,
                        String databasePassword, Duration jobInterval, Duration sessionLifetime,
                        Path logDirectory) {

    public static AppConfig load(Path file) throws IOException {
        Properties values = new Properties();
        if (Files.exists(file)) {
            try (var reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                values.load(reader);
            }
        }

        return new AppConfig(
                number(values, "server.port", 8080, 1, 65535),
                number(values, "server.workers", 4, 2, 32),
                path(values, "db.path", "data/dispatch"),
                values.getProperty("db.user", "sa").strip(),
                values.getProperty("db.password", ""),
                Duration.ofSeconds(number(values, "jobs.interval.seconds", 30, 1, 3600)),
                Duration.ofMinutes(number(values, "session.minutes", 120, 1, 1440)),
                path(values, "log.directory", "logs")
        );
    }

    private static int number(Properties values, String key, int fallback, int min, int max) {
        try {
            int value = Integer.parseInt(values.getProperty(key, Integer.toString(fallback)).strip());
            if (value >= min && value <= max) {
                return value;
            }
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Для " + key + " нужно указать целое число.", e);
        }
        throw new IllegalArgumentException("Для " + key + " допустим диапазон " + min + "–" + max + ".");
    }

    private static Path path(Properties values, String key, String fallback) {
        String value = values.getProperty(key, fallback).strip();
        if (value.isEmpty()) {
            throw new IllegalArgumentException("Укажите путь в настройке " + key + ".");
        }
        return Path.of(value);
    }
}

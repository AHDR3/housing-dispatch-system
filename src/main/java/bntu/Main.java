package bntu;

import bntu.config.AppConfig;
import bntu.config.FileLogging;
import bntu.dao.DatabaseInitializer;
import bntu.dao.JdbcCatalogDao;
import bntu.dao.JdbcDatabase;
import bntu.dao.JdbcReportDao;
import bntu.dao.JdbcRequestDao;
import bntu.dao.JdbcUserDao;
import bntu.service.AuthService;
import bntu.service.DispatchReportService;
import bntu.service.DispatchService;
import bntu.service.MaintenanceJobs;
import bntu.web.ApiHandler;
import bntu.web.WebServer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class Main {
    private static final Logger LOG = Logger.getLogger(Main.class.getName());

    private Main() {
    }

    public static void main(String[] args) {
        try {
            start(args);
        } catch (IOException | RuntimeException e) {
            LOG.log(Level.SEVERE, "Не удалось запустить приложение.", e);
            System.exit(1);
        }
    }

    private static void start(String[] args) throws IOException {
        if (args.length > 1) {
            throw new IllegalArgumentException("Можно указать один аргумент: путь к файлу настроек.");
        }
        Path configFile = Path.of(args.length == 0 ? "config.properties" : args[0]);
        if (args.length == 1 && !Files.isRegularFile(configFile)) {
            throw new IOException("Файл настроек не найден: " + configFile);
        }
        AppConfig config = AppConfig.load(configFile);
        FileLogging fileLogging = new FileLogging(config.logDirectory());
        JdbcDatabase database = new JdbcDatabase(config.databasePath(),
                config.databaseUser(), config.databasePassword());
        new DatabaseInitializer(database).initialize();

        Clock clock = Clock.systemDefaultZone();
        var auth = new AuthService(new JdbcUserDao(database), clock, config.sessionLifetime());
        var requests = new DispatchService(new JdbcRequestDao(database), new JdbcCatalogDao(database), clock);
        var reports = new DispatchReportService(new JdbcReportDao(database));
        var api = new ApiHandler(auth, requests, reports, config.sessionLifetime());
        var server = new WebServer(config.port(), config.workers(), api);
        var jobs = new MaintenanceJobs(requests, auth);

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try (fileLogging; jobs; server) {
                LOG.info("Завершение работы диспетчерской.");
            }
        }, "dispatch-shutdown"));
        server.start();
        jobs.start(config.jobInterval());
        LOG.info("Диспетчерская запущена: http://127.0.0.1:" + config.port() + "/");
    }
}

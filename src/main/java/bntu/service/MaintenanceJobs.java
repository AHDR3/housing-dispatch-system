package bntu.service;

import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class MaintenanceJobs implements AutoCloseable {
    private static final Logger LOG = Logger.getLogger(MaintenanceJobs.class.getName());

    private final DispatchService requests;
    private final AuthService auth;
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(
            task -> new Thread(task, "dispatch-maintenance"));

    public MaintenanceJobs(DispatchService requests, AuthService auth) {
        this.requests = requests;
        this.auth = auth;
    }

    public void start(Duration interval) {
        scheduler.scheduleWithFixedDelay(this::run, 0, interval.toSeconds(), TimeUnit.SECONDS);
    }

    private void run() {
        try {
            auth.removeExpiredSessions();
            int overdue = requests.markOverdue();
            if (overdue > 0) {
                LOG.info("Число заявок, отмеченных как просроченные: " + overdue);
            }
        } catch (RuntimeException e) {
            LOG.log(Level.WARNING, "Не удалось выполнить плановую проверку заявок.", e);
        }
    }

    @Override
    public void close() {
        scheduler.shutdown();
        try {
            if (!scheduler.awaitTermination(5, TimeUnit.SECONDS)) {
                scheduler.shutdownNow();
            }
        } catch (InterruptedException e) {
            scheduler.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}

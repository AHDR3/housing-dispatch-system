package bntu.dao;

import bntu.dto.Actor;
import bntu.dto.RequestFilter;
import bntu.exception.ConflictException;
import bntu.exception.DataAccessException;
import bntu.model.EventType;
import bntu.model.ReportType;
import bntu.model.RequestFields;
import bntu.model.RequestStatus;
import bntu.model.Role;
import bntu.service.DispatchReportService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class JdbcRequestDaoTest {
    @TempDir
    Path directory;

    private JdbcDatabase database;
    private JdbcRequestDao requests;

    @BeforeEach
    void startWithEmptyFileDatabase() throws Exception {
        database = new JdbcDatabase(directory.resolve("dispatch"), "sa", "");
        new DatabaseInitializer(database).initialize();
        requests = new JdbcRequestDao(database);
    }

    @Test
    void initializationKeepsDataAndDoesNotDuplicateSeedRows() throws Exception {
        new DatabaseInitializer(database).initialize();

        assertTrue(Files.isRegularFile(directory.resolve("dispatch.mv.db")));
        assertEquals(8, requests.findPage(filter("", 1, 10)).total());
        var users = new JdbcUserDao(database);
        var admin = users.findByLogin("admin").orElseThrow();
        var dispatcher = users.findByLogin("dispatcher").orElseThrow();
        assertEquals(Role.ADMIN, admin.actor().role());
        assertEquals(Role.DISPATCHER, dispatcher.actor().role());
        assertFalse(java.util.Arrays.equals(admin.salt(), dispatcher.salt()));
    }

    @Test
    void appliesSearchAndPaginationInSqlWithLiteralWildcards() {
        LocalDateTime now = currentTime();
        long id = requests.create(fields("Напряжение упало на 20% под нагрузкой.", now), 2, now);

        assertEquals(id, requests.findPage(filter("%", 1, 2)).items().getFirst().id());
        assertEquals(1, requests.findPage(filter("%", 1, 2)).total());
        assertTrue(requests.findPage(filter("_", 1, 2)).items().isEmpty());
        var exactAddress = requests.findPage(filter("УЛ. КАЛИНОВСКОГО, 18, кв. 42", 1, 10));
        assertTrue(exactAddress.items().stream().anyMatch(row -> row.id() == id));
        var secondPage = requests.findPage(filter("", 2, 2));
        assertEquals(9, secondPage.total());
        assertEquals(2, secondPage.items().size());
        assertTrue(secondPage.items().stream().noneMatch(row -> row.id() == id));
    }

    @Test
    void failureWritingStatusEventRollsBackRequestUpdate() {
        LocalDateTime now = currentTime();
        long id = requests.create(fields("Искрит розетка на кухне.", now), 2, now);

        assertThrows(DataAccessException.class,
                () -> requests.changeStatus(id, 0, RequestStatus.IN_PROGRESS, null, false, 999, now));

        var stored = requests.find(id).orElseThrow();
        assertEquals(RequestStatus.NEW, stored.status());
        assertEquals(0, stored.version());
        assertEquals(List.of(EventType.CREATED), requests.events(id).stream().map(event -> event.type()).toList());

        requests.changeStatus(id, 0, RequestStatus.IN_PROGRESS, null, false, 2, now);
        assertEquals(1, requests.find(id).orElseThrow().version());
        assertEquals(EventType.STATUS_CHANGED, requests.events(id).getFirst().type());
    }

    @Test
    void oneOfTwoConcurrentWritersWithSameVersionSucceeds() throws Exception {
        LocalDateTime now = currentTime();
        long id = requests.create(fields("Искрит розетка на кухне.", now), 2, now);
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> tryStatusChange(id, now, ready, start));
            var second = executor.submit(() -> tryStatusChange(id, now, ready, start));
            boolean bothReady = ready.await(5, TimeUnit.SECONDS);
            start.countDown();
            assertTrue(bothReady);
            assertNotEquals(first.get(8, TimeUnit.SECONDS), second.get(8, TimeUnit.SECONDS));
        }

        assertEquals(1, requests.find(id).orElseThrow().version());
        assertEquals(2, requests.events(id).size());
    }

    @Test
    void marksOverdueOnlyAfterDeadlineAndOnlyOnce() {
        LocalDateTime registration = currentTime().minusYears(1);
        long id = requests.create(fields("Искрит розетка на кухне.", registration), 2, registration);

        assertEquals(0, requests.markOverdue(registration.plusHours(12)));
        assertEquals(1, requests.markOverdue(registration.plusHours(13)));
        assertEquals(0, requests.markOverdue(registration.plusHours(14)));

        assertTrue(requests.find(id).orElseThrow().overdue());
        assertEquals(EventType.OVERDUE, requests.events(id).getFirst().type());
        assertEquals(2, requests.events(id).size());
    }

    @Test
    void aggregatesThreeReportsAndExportsUtf8BomAndSemicolons() {
        var reporter = new DispatchReportService(new JdbcReportDao(database));
        var actor = new Actor(2, "dispatcher", "Диспетчер", Role.DISPATCHER);

        var report = reporter.load(actor);
        assertEquals(2, report.metrics().newCount());
        assertEquals(3, report.metrics().activeCount());
        assertEquals(1, report.metrics().overdueCount());
        assertEquals(4, report.rows().buildings().size());
        var electric = report.rows().categories().stream()
                .filter(row -> row.category().equals("Электрика")).findFirst().orElseThrow();
        assertEquals(3, electric.total());
        assertEquals(new BigDecimal("5.0"), electric.averageHours());

        String csv = reporter.csv(actor, ReportType.CATEGORY);
        assertTrue(csv.startsWith("\uFEFF\"Тип проблемы\";\"Заявок\""));
        assertTrue(csv.contains("\"Электрика\";\"3\";\"1\";\"5,0\""));
    }

    private boolean tryStatusChange(long id, LocalDateTime now, CountDownLatch ready, CountDownLatch start)
            throws InterruptedException {
        ready.countDown();
        start.await();
        try {
            requests.changeStatus(id, 0, RequestStatus.IN_PROGRESS, null, false, 2, now);
            return true;
        } catch (ConflictException e) {
            return false;
        }
    }

    private static LocalDateTime currentTime() {
        return LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS);
    }

    private static RequestFilter filter(String search, int page, int size) {
        return new RequestFilter(search, null, null, null, false, RequestFilter.Sort.NEWEST, page, size);
    }

    private static RequestFields fields(String description, LocalDateTime now) {
        return new RequestFields(1, 42, 1, description, now.plusHours(12));
    }
}

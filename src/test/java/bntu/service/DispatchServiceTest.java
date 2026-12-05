package bntu.service;

import bntu.dao.CatalogDao;
import bntu.dao.RequestDao;
import bntu.dto.Actor;
import bntu.dto.Catalog;
import bntu.dto.RequestEdit;
import bntu.dto.RequestFilter;
import bntu.dto.RequestInput;
import bntu.dto.RequestPage;
import bntu.dto.StatusChange;
import bntu.exception.AccessDeniedException;
import bntu.exception.ConflictException;
import bntu.exception.EntityNotFoundException;
import bntu.exception.ValidationException;
import bntu.model.Building;
import bntu.model.DispatchRequest;
import bntu.model.IssueCategory;
import bntu.model.RequestEvent;
import bntu.model.RequestFields;
import bntu.model.RequestStatus;
import bntu.model.Role;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class DispatchServiceTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-01-15T10:00:00Z"), ZoneOffset.UTC);
    private static final Building BUILDING = new Building(1, "ул. Восточная", "12А");
    private static final IssueCategory ELECTRIC = new IssueCategory(1, "Электрика", 12);
    private static final IssueCategory HEATING = new IssueCategory(2, "Отопление", 36);
    private static final Actor DISPATCHER = new Actor(2, "dispatcher", "Диспетчер", Role.DISPATCHER);
    private static final Actor ADMIN = new Actor(1, "admin", "Администратор", Role.ADMIN);

    private final InMemoryRequestDao requests = new InMemoryRequestDao();
    private final CatalogDao catalog = new InMemoryCatalogDao();
    private final DispatchService service = new DispatchService(requests, catalog, CLOCK);

    @Test
    void calculatesDeadlineFromCategoryWhenCreatingRequest() {
        var result = service.create(DISPATCHER, new RequestInput(1L, 42, 1L, "  Искрит розетка на кухне.  "));

        assertEquals(RequestStatus.NEW, result.request().status());
        assertEquals("Искрит розетка на кухне.", result.request().description());
        assertEquals(LocalDateTime.now(CLOCK).plusHours(12), result.request().dueAt());
        assertEquals(List.of(RequestStatus.IN_PROGRESS, RequestStatus.CANCELLED), result.nextStatuses());
        assertTrue(result.editable());
    }

    @Test
    void rejectsUnknownBuilding() {
        assertThrows(ValidationException.class,
                () -> service.create(DISPATCHER, new RequestInput(999L, 42, 1L, "Не работает розетка.")));
        assertTrue(requests.entries.isEmpty());
    }

    @Test
    void rejectsApartmentOutsideAllowedRange() {
        assertThrows(ValidationException.class,
                () -> service.create(DISPATCHER, new RequestInput(1L, 0, 1L, "Не работает розетка.")));
    }

    @Test
    void rejectsShortDescriptionAfterTrimming() {
        assertThrows(ValidationException.class,
                () -> service.create(DISPATCHER, new RequestInput(1L, 42, 1L, "   Нет света  ")));
    }

    @Test
    void rejectsUnknownIssueCategory() {
        assertThrows(ValidationException.class,
                () -> service.create(DISPATCHER, new RequestInput(1L, 42, 999L, "Не работает розетка.")));
    }

    @Test
    void editRecalculatesDeadlineFromOriginalRegistrationTime() {
        DispatchRequest original = createRequest();
        Clock later = Clock.offset(CLOCK, Duration.ofHours(2));
        var laterService = new DispatchService(requests, catalog, later);

        var updated = laterService.edit(DISPATCHER, original.id(), new RequestEdit(original.version(),
                new RequestInput(1L, 42, HEATING.id(), "Батарея перестала греть."))).request();

        assertEquals(original.createdAt(), updated.createdAt());
        assertEquals(original.createdAt().plusHours(36), updated.dueAt());
        assertEquals(original.version() + 1, updated.version());
    }

    @Test
    void rejectsEditingRequestAlreadyInProgress() {
        DispatchRequest original = createRequest();
        var inProgress = service.changeStatus(DISPATCHER, original.id(),
                new StatusChange(original.version(), RequestStatus.IN_PROGRESS));

        assertFalse(inProgress.editable());
        assertThrows(ConflictException.class, () -> service.edit(DISPATCHER, original.id(),
                new RequestEdit(inProgress.request().version(), validInput())));
    }

    @Test
    void newRequestCannotSkipStraightToResolved() {
        DispatchRequest request = createRequest();

        assertThrows(ConflictException.class, () -> service.changeStatus(DISPATCHER, request.id(),
                new StatusChange(request.version(), RequestStatus.RESOLVED)));
        assertEquals(RequestStatus.NEW, requests.find(request.id()).orElseThrow().status());
    }

    @Test
    void resolvingRequestSetsClosingTimeAndDisallowsFurtherTransitions() {
        DispatchRequest request = createRequest();
        DispatchRequest inProgress = service.changeStatus(DISPATCHER, request.id(),
                new StatusChange(request.version(), RequestStatus.IN_PROGRESS)).request();

        var done = service.changeStatus(DISPATCHER, request.id(),
                new StatusChange(inProgress.version(), RequestStatus.RESOLVED));

        assertEquals(LocalDateTime.now(CLOCK), done.request().closedAt());
        assertFalse(done.request().overdue());
        assertTrue(done.nextStatuses().isEmpty());
        assertThrows(ConflictException.class, () -> service.changeStatus(DISPATCHER, request.id(),
                new StatusChange(done.request().version(), RequestStatus.IN_PROGRESS)));
    }

    @Test
    void rejectsStaleVersionBeforeOverwritingNewerData() {
        DispatchRequest original = createRequest();
        service.edit(DISPATCHER, original.id(),
                new RequestEdit(original.version(), new RequestInput(1L, 77, 1L, "Новый номер квартиры.")));

        assertThrows(ConflictException.class, () -> service.edit(DISPATCHER, original.id(),
                new RequestEdit(original.version(), validInput())));
        assertEquals(77, requests.find(original.id()).orElseThrow().apartment());
    }

    @Test
    void dispatcherCannotDeleteEvenCancelledRequest() {
        DispatchRequest cancelled = cancel(createRequest());
        assertThrows(AccessDeniedException.class,
                () -> service.delete(DISPATCHER, cancelled.id(), cancelled.version()));
        assertTrue(requests.find(cancelled.id()).isPresent());
    }

    @Test
    void administratorMustCancelBeforeDeleting() {
        DispatchRequest request = createRequest();
        assertThrows(ConflictException.class, () -> service.delete(ADMIN, request.id(), request.version()));
    }

    @Test
    void administratorCanDeleteCancelledRequest() {
        DispatchRequest cancelled = cancel(createRequest());

        service.delete(ADMIN, cancelled.id(), cancelled.version());

        assertThrows(EntityNotFoundException.class, () -> service.get(ADMIN, cancelled.id()));
    }

    @Test
    void trimsSearchAndDelegatesCriteriaAndPagingToDao() {
        service.list(DISPATCHER, new RequestFilter("  Свет  ", RequestStatus.NEW, 1L, 2L,
                true, RequestFilter.Sort.DUE, 2, 5));

        assertEquals(new RequestFilter("Свет", RequestStatus.NEW, 1L, 2L, true,
                RequestFilter.Sort.DUE, 2, 5), requests.lastFilter);
    }

    @Test
    void rejectsOversizePageWithoutCallingDao() {
        var filter = new RequestFilter("", null, null, null, false, RequestFilter.Sort.NEWEST, 1, 51);

        assertThrows(ValidationException.class, () -> service.list(DISPATCHER, filter));
        assertNull(requests.lastFilter);
    }

    private DispatchRequest createRequest() {
        return service.create(DISPATCHER, validInput()).request();
    }

    private DispatchRequest cancel(DispatchRequest request) {
        return service.changeStatus(DISPATCHER, request.id(),
                new StatusChange(request.version(), RequestStatus.CANCELLED)).request();
    }

    private static RequestInput validInput() {
        return new RequestInput(1L, 42, 1L, "Искрит розетка на кухне.");
    }

    private static final class InMemoryCatalogDao implements CatalogDao {
        @Override
        public Catalog getCatalog() {
            return new Catalog(List.of(BUILDING), List.of(ELECTRIC, HEATING));
        }

        @Override
        public boolean buildingExists(long id) {
            return id == BUILDING.id();
        }

        @Override
        public Optional<IssueCategory> findCategory(long id) {
            return getCatalog().categories().stream().filter(category -> category.id() == id).findFirst();
        }
    }

    private static final class InMemoryRequestDao implements RequestDao {
        private final Map<Long, DispatchRequest> entries = new LinkedHashMap<>();
        private long nextId = 1;
        private RequestFilter lastFilter;

        @Override
        public RequestPage findPage(RequestFilter filter) {
            lastFilter = filter;
            return new RequestPage(List.copyOf(entries.values()), entries.size(), filter.page(), filter.pageSize());
        }

        @Override
        public Optional<DispatchRequest> find(long id) {
            return Optional.ofNullable(entries.get(id));
        }

        @Override
        public List<RequestEvent> events(long id) {
            return List.of();
        }

        @Override
        public long create(RequestFields fields, long actorId, LocalDateTime now) {
            long id = nextId++;
            entries.put(id, new DispatchRequest(id, BUILDING, fields.apartment(), category(fields.categoryId()),
                    fields.description(), RequestStatus.NEW, DISPATCHER.displayName(), now, fields.dueAt(),
                    null, false, 0));
            return id;
        }

        @Override
        public void update(long id, long version, RequestFields fields, boolean overdue,
                           long actorId, LocalDateTime now) {
            DispatchRequest old = entries.get(id);
            entries.put(id, new DispatchRequest(id, old.building(), fields.apartment(), category(fields.categoryId()),
                    fields.description(), old.status(), old.createdBy(), old.createdAt(), fields.dueAt(),
                    old.closedAt(), overdue, version + 1));
        }

        @Override
        public void changeStatus(long id, long version, RequestStatus status, LocalDateTime closedAt,
                                 boolean deadlinePassed, long actorId, LocalDateTime now) {
            DispatchRequest old = entries.get(id);
            entries.put(id, new DispatchRequest(id, old.building(), old.apartment(), old.category(),
                    old.description(), status, old.createdBy(), old.createdAt(), old.dueAt(), closedAt,
                    status.isOpen() && deadlinePassed, version + 1));
        }

        @Override
        public void delete(long id, long version) {
            entries.remove(id);
        }

        @Override
        public int markOverdue(LocalDateTime now) {
            throw new UnsupportedOperationException("Проверяется с JDBC DAO.");
        }

        private IssueCategory category(long id) {
            return new InMemoryCatalogDao().findCategory(id).orElseThrow();
        }
    }
}

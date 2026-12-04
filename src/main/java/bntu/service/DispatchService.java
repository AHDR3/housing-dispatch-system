package bntu.service;

import bntu.dao.CatalogDao;
import bntu.dao.RequestDao;
import bntu.dto.Actor;
import bntu.dto.Catalog;
import bntu.dto.RequestDetails;
import bntu.dto.RequestEdit;
import bntu.dto.RequestFilter;
import bntu.dto.RequestInput;
import bntu.dto.RequestPage;
import bntu.dto.StatusChange;
import bntu.exception.AccessDeniedException;
import bntu.exception.AuthenticationException;
import bntu.exception.ConflictException;
import bntu.exception.EntityNotFoundException;
import bntu.exception.ValidationException;
import bntu.model.DispatchRequest;
import bntu.model.RequestFields;
import bntu.model.RequestStatus;
import bntu.model.Role;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import java.util.logging.Logger;
import java.util.regex.Pattern;

public final class DispatchService implements RequestService {
    private static final Logger LOG = Logger.getLogger(DispatchService.class.getName());
    private static final Pattern CONTROL_CHARACTERS = Pattern.compile("[\\p{Cc}&&[^\\r\\n\\t]]");

    private final RequestDao requests;
    private final CatalogDao catalog;
    private final Clock clock;
    private final ReentrantLock changes = new ReentrantLock();

    public DispatchService(RequestDao requests, CatalogDao catalog, Clock clock) {
        this.requests = requests;
        this.catalog = catalog;
        this.clock = clock;
    }

    @Override
    public Catalog catalog(Actor actor) {
        requireActor(actor);
        return catalog.getCatalog();
    }

    @Override
    public RequestPage list(Actor actor, RequestFilter filter) {
        requireActor(actor);
        if (filter == null || filter.page() < 1 || filter.pageSize() < 1
                || filter.pageSize() > 50 || filter.sort() == null) {
            throw new ValidationException("Проверьте номер страницы, её размер и порядок сортировки.");
        }
        if ((filter.buildingId() != null && filter.buildingId() <= 0)
                || (filter.categoryId() != null && filter.categoryId() <= 0)) {
            throw new ValidationException("Неверное значение фильтра дома или категории.");
        }
        String search = filter.search() == null ? "" : filter.search().strip();
        if (search.length() > 100 || CONTROL_CHARACTERS.matcher(search).find()) {
            throw new ValidationException("Поисковый запрос должен содержать не более 100 символов.");
        }
        return requests.findPage(new RequestFilter(search, filter.status(), filter.buildingId(),
                filter.categoryId(), filter.overdueOnly(), filter.sort(), filter.page(), filter.pageSize()));
    }

    @Override
    public RequestDetails get(Actor actor, long id) {
        requireActor(actor);
        return locked(() -> details(actor, requireRequest(id)));
    }

    @Override
    public RequestDetails create(Actor actor, RequestInput input) {
        requireActor(actor);
        return locked(() -> {
            LocalDateTime now = now();
            RequestFields fields = validate(input, now);
            long id = requests.create(fields, actor.id(), now);
            LOG.info(() -> "Зарегистрирована заявка №" + id + " (" + actor.login() + ").");
            return details(actor, requireRequest(id));
        });
    }

    @Override
    public RequestDetails edit(Actor actor, long id, RequestEdit edit) {
        requireActor(actor);
        if (edit == null) {
            throw new ValidationException("Укажите новые данные заявки.");
        }
        return locked(() -> {
            DispatchRequest current = requireVersion(id, edit.version());
            if (!editable(current)) {
                throw new ConflictException("Редактировать можно только новые заявки.");
            }
            LocalDateTime now = now();
            RequestFields fields = validate(edit.fields(), current.createdAt());
            requests.update(id, current.version(), fields, now.isAfter(fields.dueAt()), actor.id(), now);
            LOG.info(() -> "Изменены данные заявки №" + id + " (" + actor.login() + ").");
            return details(actor, requireRequest(id));
        });
    }

    @Override
    public RequestDetails changeStatus(Actor actor, long id, StatusChange change) {
        requireActor(actor);
        if (change == null || change.status() == null) {
            throw new ValidationException("Выберите новый статус заявки.");
        }
        return locked(() -> {
            DispatchRequest current = requireVersion(id, change.version());
            if (!current.status().nextStatuses().contains(change.status())) {
                throw new ConflictException("Из статуса «" + current.status().label()
                        + "» нельзя перейти в «" + change.status().label() + "».");
            }

            LocalDateTime now = now();
            LocalDateTime closedAt = change.status().isOpen() ? null : now;
            requests.changeStatus(id, current.version(), change.status(), closedAt,
                    now.isAfter(current.dueAt()), actor.id(), now);
            LOG.info(() -> "Заявка №" + id + " переведена в статус " + change.status()
                    + " (" + actor.login() + ").");
            return details(actor, requireRequest(id));
        });
    }

    @Override
    public void delete(Actor actor, long id, Long version) {
        requireActor(actor);
        if (actor.role() != Role.ADMIN) {
            throw new AccessDeniedException("Удалять заявки может только администратор.");
        }
        locked(() -> {
            DispatchRequest current = requireVersion(id, version);
            if (!deletable(actor, current)) {
                throw new ConflictException("Перед удалением заявку нужно отменить.");
            }
            requests.delete(id, current.version());
            LOG.info(() -> "Удалена заявка №" + id + " (" + actor.login() + ").");
            return null;
        });
    }

    public int markOverdue() {
        return locked(() -> requests.markOverdue(now()));
    }

    private RequestFields validate(RequestInput input, LocalDateTime registeredAt) {
        if (input == null || input.buildingId() == null || input.buildingId() <= 0) {
            throw new ValidationException("Выберите дом.");
        }
        if (input.apartment() == null || input.apartment() < 1 || input.apartment() > 9999) {
            throw new ValidationException("Номер квартиры должен быть от 1 до 9999.");
        }
        if (input.categoryId() == null || input.categoryId() <= 0) {
            throw new ValidationException("Выберите тип проблемы.");
        }
        String description = input.description() == null ? "" : input.description().strip();
        if (description.length() < 10 || description.length() > 1000
                || CONTROL_CHARACTERS.matcher(description).find()) {
            throw new ValidationException("Опишите проблему в 10–1000 символах.");
        }
        if (!catalog.buildingExists(input.buildingId())) {
            throw new ValidationException("Выбранного дома нет в справочнике.");
        }
        var category = catalog.findCategory(input.categoryId())
                .orElseThrow(() -> new ValidationException("Выбранного типа проблемы нет в справочнике."));

        return new RequestFields(input.buildingId(), input.apartment(), category.id(), description,
                registeredAt.plusHours(category.responseHours()));
    }

    private DispatchRequest requireVersion(long id, Long version) {
        if (version == null || version < 0) {
            throw new ValidationException("Не указана версия заявки.");
        }
        DispatchRequest request = requireRequest(id);
        if (request.version() != version) {
            throw new ConflictException("Заявка уже изменилась. Откройте её заново.");
        }
        return request;
    }

    private DispatchRequest requireRequest(long id) {
        if (id <= 0) {
            throw new ValidationException("Номер заявки должен быть положительным.");
        }
        return requests.find(id)
                .orElseThrow(() -> new EntityNotFoundException("Заявка №" + id + " не найдена."));
    }

    private RequestDetails details(Actor actor, DispatchRequest request) {
        return new RequestDetails(request, requests.events(request.id()), request.status().nextStatuses(),
                editable(request), deletable(actor, request));
    }

    private static boolean editable(DispatchRequest request) {
        return request.status() == RequestStatus.NEW;
    }

    private static boolean deletable(Actor actor, DispatchRequest request) {
        return actor.role() == Role.ADMIN && request.status() == RequestStatus.CANCELLED;
    }

    private static void requireActor(Actor actor) {
        if (actor == null) {
            throw new AuthenticationException("Войдите в систему.");
        }
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    }

    private <T> T locked(Supplier<T> operation) {
        changes.lock();
        try {
            return operation.get();
        } finally {
            changes.unlock();
        }
    }
}

package bntu.dao;

import bntu.dto.RequestFilter;
import bntu.dto.RequestPage;
import bntu.model.DispatchRequest;
import bntu.model.RequestEvent;
import bntu.model.RequestFields;
import bntu.model.RequestStatus;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface RequestDao {

    RequestPage findPage(RequestFilter filter);

    Optional<DispatchRequest> find(long id);

    List<RequestEvent> events(long id);

    long create(RequestFields fields, long actorId, LocalDateTime now);

    void update(long id, long version, RequestFields fields, boolean overdue,
                long actorId, LocalDateTime now);

    void changeStatus(long id, long version, RequestStatus status, LocalDateTime closedAt,
                      boolean deadlinePassed, long actorId, LocalDateTime now);

    void delete(long id, long version);

    int markOverdue(LocalDateTime now);
}

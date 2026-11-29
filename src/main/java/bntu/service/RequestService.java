package bntu.service;

import bntu.dto.Actor;
import bntu.dto.Catalog;
import bntu.dto.RequestDetails;
import bntu.dto.RequestEdit;
import bntu.dto.RequestFilter;
import bntu.dto.RequestInput;
import bntu.dto.RequestPage;
import bntu.dto.StatusChange;

public interface RequestService {

    Catalog catalog(Actor actor);

    RequestPage list(Actor actor, RequestFilter filter);

    RequestDetails get(Actor actor, long id);

    RequestDetails create(Actor actor, RequestInput input);

    RequestDetails edit(Actor actor, long id, RequestEdit edit);

    RequestDetails changeStatus(Actor actor, long id, StatusChange change);

    void delete(Actor actor, long id, Long version);
}

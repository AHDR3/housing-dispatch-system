package bntu.dto;

import bntu.model.DispatchRequest;
import bntu.model.RequestEvent;
import bntu.model.RequestStatus;

import java.util.List;

public record RequestDetails(DispatchRequest request, List<RequestEvent> events,
                             List<RequestStatus> nextStatuses, boolean editable, boolean deletable) {
}

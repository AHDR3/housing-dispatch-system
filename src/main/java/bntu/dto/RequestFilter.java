package bntu.dto;

import bntu.model.RequestStatus;

public record RequestFilter(String search, RequestStatus status, Long buildingId, Long categoryId,
                            boolean overdueOnly, Sort sort, int page, int pageSize) {

    public enum Sort {
        NEWEST,
        OLDEST,
        DUE,
        ADDRESS
    }
}

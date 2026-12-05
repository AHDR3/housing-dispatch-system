package bntu.model;

import java.util.List;

public enum RequestStatus {
    NEW("Новая"),
    IN_PROGRESS("В работе"),
    RESOLVED("Выполнена"),
    CANCELLED("Отменена");

    private final String label;

    RequestStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public List<RequestStatus> nextStatuses() {
        return switch (this) {
            case NEW -> List.of(IN_PROGRESS, CANCELLED);
            case IN_PROGRESS -> List.of(RESOLVED, CANCELLED);
            case RESOLVED, CANCELLED -> List.of();
        };
    }

    public boolean isOpen() {
        return this == NEW || this == IN_PROGRESS;
    }
}

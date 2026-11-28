package bntu.model;

import java.time.LocalDateTime;

public record RequestEvent(EventType type, String author, RequestStatus fromStatus,
                           RequestStatus toStatus, LocalDateTime happenedAt) {
}

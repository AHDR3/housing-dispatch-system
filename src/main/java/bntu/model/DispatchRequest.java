package bntu.model;

import java.time.LocalDateTime;

public record DispatchRequest(long id, Building building, int apartment, IssueCategory category,
                              String description, RequestStatus status, String createdBy,
                              LocalDateTime createdAt, LocalDateTime dueAt, LocalDateTime closedAt,
                              boolean overdue, long version) {
}

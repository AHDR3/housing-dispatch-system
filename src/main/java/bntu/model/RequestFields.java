package bntu.model;

import java.time.LocalDateTime;

public record RequestFields(long buildingId, int apartment, long categoryId, String description,
                            LocalDateTime dueAt) {
}

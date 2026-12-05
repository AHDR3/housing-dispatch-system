package bntu.dto;

public record RequestInput(Long buildingId, Integer apartment, Long categoryId, String description) {
}
